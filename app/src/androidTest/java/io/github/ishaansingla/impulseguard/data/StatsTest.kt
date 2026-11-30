package io.github.ishaansingla.impulseguard.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.DefaultWatchedApps
import io.github.ishaansingla.impulseguard.testing.TestEnv
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.FOOD
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.LAUNCHER
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.SHOP
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatsTest {
    private lateinit var env: TestEnv
    private val repo get() = env.repo

    @Before fun setUp(): Unit = runBlocking {
        env = TestEnv()
        env.addApp(FOOD, AppCategory.FOOD_DELIVERY)
        env.addApp(SHOP, AppCategory.SHOPPING)
    }

    @After fun tearDown() = env.close()

    /** Open then leave [pkg], returning the (now closed) session id. */
    private suspend fun visit(pkg: String): Long {
        val r = env.freshOpen(pkg)
        val id = when (r) {
            is ForegroundResult.Tracked -> r.sessionId
            is ForegroundResult.ShowOverlay -> r.decision.sessionId!!
            else -> error("unexpected $r")
        }
        env.repo.onForegroundAppChanged(LAUNCHER)
        return id
    }

    // ---- Streak --------------------------------------------------------------------------------

    @Test fun noHistoryIsAllPadding() = runBlocking {
        assertEquals(List(10) { null }, repo.streakOutcomes.first())
    }

    @Test fun outcomesAreOldestFirstAndPaddedOnTheLeft() = runBlocking {
        repeat(3) { visit(FOOD) }
        assertEquals(List<Boolean?>(7) { null } + listOf(true, true, true), repo.streakOutcomes.first())
    }

    @Test fun aPurchaseFlipsThatSessionToALoss() = runBlocking {
        visit(FOOD)
        val middle = visit(SHOP)
        visit(FOOD)
        repo.logNotificationPurchase(middle, SHOP, 999, planned = false, dedupeKey = "x")
        assertEquals(listOf(true, false, true), repo.streakOutcomes.first().takeLast(3))
    }

    @Test fun plannedPurchasesAlsoEndTheStreak() = runBlocking {
        // A session "won" only if no purchase followed — the spec counts any purchase.
        val s = visit(FOOD)
        repo.logNotificationPurchase(s, FOOD, 100, planned = true, dedupeKey = "p")
        assertEquals(false, repo.streakOutcomes.first().last())
    }

    @Test fun anOpenSessionIsNotYetAnOutcome() = runBlocking {
        visit(FOOD)
        env.freshOpen(SHOP) // still open
        assertEquals(1, repo.streakOutcomes.first().count { it != null })
    }

    @Test fun onlyTheLastTenCount() = runBlocking {
        val first = visit(FOOD)
        repo.logNotificationPurchase(first, FOOD, 100, false, "old-loss")
        repeat(10) { visit(SHOP) }
        val outcomes = repo.streakOutcomes.first()
        assertEquals(10, outcomes.size)
        assertTrue("the old loss has rolled off", outcomes.all { it == true })
    }

    @Test fun streakUpdatesReactivelyWhenAPurchaseIsLogged() = runBlocking {
        val s = visit(FOOD)
        assertEquals(true, repo.streakOutcomes.first().last())
        repo.logNotificationPurchase(s, FOOD, 450, false, "late")
        val updated = withTimeout(5_000) { repo.streakOutcomes.first { it.last() == false } }
        assertEquals(false, updated.last())
    }

    // ---- Month totals ----------------------------------------------------------------------------

    @Test fun opensAndSpendThisMonthExcludeLastMonth() = runBlocking {
        env.fakeClock.set(env.at(2026, 9, 30, 20, 0))
        visit(FOOD)
        repo.logManualPurchase(FOOD, 1000, PurchaseTag.IMPULSE)
        env.fakeClock.set(env.at(2026, 10, 1, 9, 0))
        visit(FOOD)
        visit(SHOP)
        repo.logManualPurchase(SHOP, 250, PurchaseTag.PLANNED)
        assertEquals(2, repo.opensThisMonth().first())
        assertEquals(250, repo.spentThisMonth().first())
    }

    @Test fun savedOnlyCountsOpensThatWerePaused() = runBlocking {
        visit(FOOD) // below the default threshold of 3 — no pause, no credit
        assertEquals(0, repo.savedThisMonth().first())
        repo.setEscalationThreshold(1)
        visit(FOOD)
        assertEquals(ImpulseRepository.DEFAULT_AVG_IMPULSE, repo.savedThisMonth().first())
    }

    @Test fun savedUsesTheDefaultAverageWhenThereAreNoImpulseBuys() = runBlocking {
        repo.setEscalationThreshold(1)
        visit(FOOD)
        visit(SHOP)
        assertEquals(2 * ImpulseRepository.DEFAULT_AVG_IMPULSE, repo.savedThisMonth().first())
    }

    @Test fun savedUsesYourOwnAverageImpulseBuy() = runBlocking {
        repo.setEscalationThreshold(1)
        visit(FOOD)
        visit(FOOD)
        val lost = visit(SHOP)
        repo.logNotificationPurchase(lost, SHOP, 1000, planned = false, dedupeKey = "i1")
        repo.logManualPurchase(SHOP, 600, PurchaseTag.PLANNED) // planned buys don't move the average
        // 2 no-purchase sessions × ₹1,000 average impulse
        assertEquals(2000, repo.savedThisMonth().first())
    }

    @Test fun savedCountsTheWholeMonthNotJustTheLastTen() = runBlocking {
        repo.setEscalationThreshold(1)
        repeat(12) { visit(FOOD) }
        assertEquals(12 * ImpulseRepository.DEFAULT_AVG_IMPULSE, repo.savedThisMonth().first())
    }

    // ---- Today / 7-day trend -----------------------------------------------------------------

    @Test fun opensTodayByApp() = runBlocking {
        visit(FOOD)
        visit(FOOD)
        visit(SHOP)
        assertEquals(mapOf(FOOD to 2, SHOP to 1), repo.opensTodayByApp().first())
    }

    @Test fun sevenDayTrendIncludesEmptyDaysAndDropsOlderOnes() = runBlocking {
        env.fakeClock.set(env.at(2026, 10, 6, 12, 0)) // 8 days ago — outside the window
        visit(FOOD)
        env.fakeClock.set(env.at(2026, 10, 11, 12, 0)) // 3 days ago
        visit(FOOD)
        env.fakeClock.set(env.at(2026, 10, 14, 9, 0)) // today
        visit(FOOD)
        visit(SHOP)

        val days = repo.opensLast7Days().first()
        assertEquals(7, days.size)
        assertEquals(env.at(2026, 10, 8), days.first().dayStart)
        assertEquals(env.at(2026, 10, 14), days.last().dayStart)
        assertEquals(listOf(0, 0, 0, 1, 0, 0, 2), days.map { it.count })
    }

    @Test fun recentPurchasesAreNewestFirstWithAppNames() = runBlocking {
        repo.logManualPurchase(FOOD, 100, PurchaseTag.IMPULSE)
        env.fakeClock.advance(60_000)
        repo.logManualPurchase(SHOP, 200, PurchaseTag.PLANNED)
        val list = repo.recentPurchases.first()
        assertEquals(listOf("Shop", "Food"), list.map { it.appName })
        assertEquals(listOf(200, 100), list.map { it.amount })
    }

    @Test fun purchasesWithTheSameTimestampHaveAStableOrder() = runBlocking {
        val a = repo.logManualPurchase(FOOD, 1, PurchaseTag.IMPULSE)
        val b = repo.logManualPurchase(FOOD, 2, PurchaseTag.IMPULSE)
        assertEquals(listOf(b, a), repo.recentPurchases.first().map { it.id })
    }

    // ---- Watched-app management --------------------------------------------------------------

    @Test fun defaultsAreSeededOnce() = runBlocking {
        val fresh = TestEnv()
        try {
            fresh.repo.seedDefaultAppsOnce()
            assertEquals(DefaultWatchedApps.CATALOG.size, fresh.repo.watchedApps.first().size)
            fresh.repo.seedDefaultAppsOnce()
            assertEquals(DefaultWatchedApps.CATALOG.size, fresh.repo.watchedApps.first().size)
        } finally {
            fresh.close()
        }
    }

    @Test fun removingEveryAppDoesNotBringTheDefaultsBack() = runBlocking {
        val fresh = TestEnv()
        try {
            fresh.repo.seedDefaultAppsOnce()
            fresh.repo.watchedApps.first().forEach { fresh.repo.removeWatchedApp(it.id) }
            fresh.repo.seedDefaultAppsOnce() // next launch
            assertTrue(fresh.repo.watchedApps.first().isEmpty())
        } finally {
            fresh.close()
        }
    }

    @Test fun seededDefaultsMatchTheDesign() = runBlocking {
        val fresh = TestEnv()
        try {
            fresh.repo.seedDefaultAppsOnce()
            val apps = fresh.repo.watchedApps.first().associateBy { it.name }
            assertEquals(AppCategory.FOOD_DELIVERY, apps.getValue("Zomato").category)
            assertEquals(AppCategory.SHOPPING, apps.getValue("Amazon").category)
            assertFalse("Myntra starts disabled", apps.getValue("Myntra").enabled)
            assertEquals(1500, apps.getValue("Swiggy").weeklyLimit)
        } finally {
            fresh.close()
        }
    }

    @Test fun reAddingAWatchedAppKeepsItsSettings() = runBlocking {
        repo.setWeeklyLimit(FOOD, 900)
        assertFalse(repo.addWatchedApp(FOOD, "Food", AppCategory.OTHER))
        val app = repo.getWatchedApp(FOOD)!!
        assertEquals(900, app.weeklyLimit)
        assertEquals(AppCategory.FOOD_DELIVERY, app.category)
    }

    @Test fun addedAppGetsSensibleDefaults() = runBlocking {
        assertTrue(repo.addWatchedApp("com.flipkart.android", "  flipkart ", AppCategory.SHOPPING))
        val app = repo.getWatchedApp("com.flipkart.android")!!
        assertEquals("flipkart", app.name)
        assertEquals("F", app.initial)
        assertTrue(app.enabled)
        assertEquals(ImpulseRepository.DEFAULT_APP_LIMIT, app.weeklyLimit)
    }

    @Test fun blankNameFallsBackToThePackage() = runBlocking {
        repo.addWatchedApp("com.x.y", "   ", AppCategory.OTHER)
        assertEquals("com.x.y", repo.getWatchedApp("com.x.y")!!.name)
    }

    @Test fun blankPackageIsRejected() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.addWatchedApp(" ", "x", AppCategory.OTHER) }
        }
    }

    @Test fun weeklyLimitIsClamped() = runBlocking {
        repo.setWeeklyLimit(FOOD, 5)
        assertEquals(100, repo.getWatchedApp(FOOD)!!.weeklyLimit)
    }

    @Test fun removingAnAppDeletesItsHistory() = runBlocking {
        val s = visit(FOOD)
        repo.logNotificationPurchase(s, FOOD, 450, false, "k")
        visit(SHOP)
        repo.removeWatchedApp(FOOD)
        assertEquals(listOf("Shop"), repo.watchedApps.first().map { it.name })
        assertTrue(repo.recentPurchases.first().isEmpty())
        assertEquals(1, repo.opensThisMonth().first())
    }

    @Test fun toggleTwiceRestores() = runBlocking {
        repo.toggleAppEnabled(FOOD)
        assertFalse(repo.getWatchedApp(FOOD)!!.enabled)
        repo.toggleAppEnabled(FOOD)
        assertTrue(repo.getWatchedApp(FOOD)!!.enabled)
    }
}
