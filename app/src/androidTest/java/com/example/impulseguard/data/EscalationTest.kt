package com.example.impulseguard.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.impulseguard.model.AppCategory
import com.example.impulseguard.model.PurchaseTag
import com.example.impulseguard.testing.TestEnv
import com.example.impulseguard.testing.TestEnv.Companion.FOOD
import com.example.impulseguard.testing.TestEnv.Companion.FOOD2
import com.example.impulseguard.testing.TestEnv.Companion.OTHER
import com.example.impulseguard.testing.TestEnv.Companion.SHOP
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** When does the pause screen appear — the spec's "escalate gradually" rules. */
@RunWith(AndroidJUnit4::class)
class EscalationTest {
    private lateinit var env: TestEnv
    private val repo get() = env.repo

    @Before fun setUp(): Unit = runBlocking {
        env = TestEnv()
        env.addApp(FOOD, AppCategory.FOOD_DELIVERY)
        env.addApp(FOOD2, AppCategory.FOOD_DELIVERY)
        env.addApp(SHOP, AppCategory.SHOPPING)
        env.addApp(OTHER, AppCategory.OTHER)
    }

    @After fun tearDown() = env.close()

    private fun ForegroundResult.decision() = (this as ForegroundResult.ShowOverlay).decision

    @Test fun firstOpensPassThroughUntilTheThreshold() = runBlocking {
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.Tracked)
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.Tracked)
        val third = env.freshOpen(FOOD)
        assertTrue("3rd open must pause at the default threshold", third is ForegroundResult.ShowOverlay)
        assertEquals(3, third.decision().opensToday)
        assertEquals(3, third.decision().opensThisMonth)
    }

    @Test fun everyOpenPastTheThresholdPauses() = runBlocking {
        repeat(3) { env.freshOpen(FOOD) }
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.ShowOverlay)
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.ShowOverlay)
    }

    @Test fun thresholdIsPerApp() = runBlocking {
        repeat(2) { env.freshOpen(FOOD) }
        assertTrue("another app's opens don't count", env.freshOpen(SHOP) is ForegroundResult.Tracked)
    }

    @Test fun userConfiguredThresholdIsRespected() = runBlocking {
        repo.setEscalationThreshold(1)
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.ShowOverlay)

        repo.setEscalationThreshold(6)
        repeat(4) { assertTrue(env.freshOpen(SHOP) is ForegroundResult.Tracked) }
    }

    @Test fun overlayShownIsRecordedOnTheSession() = runBlocking {
        repo.setEscalationThreshold(1)
        val d = env.freshOpen(FOOD).decision()
        assertTrue(env.db.sessionDao().getById(d.sessionId!!)!!.overlayShown)
    }

    @Test fun yesterdaysOpensDontCountTowardToday() = runBlocking {
        env.fakeClock.set(env.at(2026, 10, 14, 23, 40))
        env.freshOpen(FOOD)
        env.freshOpen(FOOD) // 23:44
        env.fakeClock.set(env.at(2026, 10, 15, 0, 5))
        val result = env.freshOpen(FOOD)
        assertTrue("3rd open overall but 1st today", result is ForegroundResult.Tracked)
    }

    // ---- Weekly spend limits -----------------------------------------------------------------

    @Test fun categoryLimitPausesTheVeryFirstOpen() = runBlocking {
        repo.logManualPurchase(FOOD, 2100, PurchaseTag.PLANNED) // food limit defaults to ₹2,000
        val d = env.freshOpen(FOOD2).decision()
        assertNotNull(d.limitWarning)
        assertTrue(d.limitWarning!!, d.limitWarning!!.contains("₹2,000 weekly food delivery limit"))
        assertTrue(d.limitWarning!!, d.limitWarning!!.contains("₹2,100 so far"))
    }

    @Test fun categoryLimitOnlyCountsThatCategory() = runBlocking {
        repo.logManualPurchase(SHOP, 2500, PurchaseTag.IMPULSE) // under the ₹3,000 shopping limit
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.Tracked)
    }

    @Test fun limitAtExactlyTheThresholdCounts() = runBlocking {
        repo.logManualPurchase(FOOD, 2000, PurchaseTag.IMPULSE)
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.ShowOverlay)
    }

    @Test fun lastWeeksSpendDoesNotCount() = runBlocking {
        env.fakeClock.set(env.at(2026, 10, 11, 23, 0)) // Sunday
        repo.logManualPurchase(FOOD, 5000, PurchaseTag.IMPULSE)
        env.fakeClock.set(env.at(2026, 10, 12, 9, 0)) // Monday — new week
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.Tracked)
    }

    @Test fun perAppLimitAppliesToOtherCategory() = runBlocking {
        repo.setWeeklyLimit(OTHER, 500)
        repo.logManualPurchase(OTHER, 600, PurchaseTag.IMPULSE)
        val d = env.freshOpen(OTHER).decision()
        assertTrue(d.limitWarning!!, d.limitWarning!!.contains("₹500 weekly limit for Other"))
    }

    @Test fun perAppLimitAppliesEvenUnderTheCategoryLimit() = runBlocking {
        repo.setWeeklyLimit(FOOD, 300)
        repo.logManualPurchase(FOOD, 400, PurchaseTag.PLANNED) // under the ₹2,000 category limit
        val d = env.freshOpen(FOOD).decision()
        assertTrue(d.limitWarning!!, d.limitWarning!!.contains("weekly limit for Food"))
    }

    @Test fun raisingBothLimitsStopsTheEscalation() = runBlocking {
        repo.logManualPurchase(FOOD, 2100, PurchaseTag.IMPULSE)
        repo.setFoodLimit(5000)
        repo.setWeeklyLimit(FOOD, 5000)
        assertTrue(env.freshOpen(FOOD) is ForegroundResult.Tracked)
    }

    @Test fun theStricterOfCategoryAndAppLimitWins() = runBlocking {
        // Raising only the category limit doesn't help if the app's own limit is still crossed.
        repo.logManualPurchase(FOOD, 2100, PurchaseTag.IMPULSE)
        repo.setFoodLimit(5000)
        val d = (env.freshOpen(FOOD) as ForegroundResult.ShowOverlay).decision
        assertTrue(d.limitWarning!!, d.limitWarning!!.contains("weekly limit for Food"))
    }

    @Test fun belowThresholdAndUnderLimitsHasNoWarning() = runBlocking {
        repo.setEscalationThreshold(1)
        assertNull(env.freshOpen(FOOD).decision().limitWarning)
    }

    // ---- What the pause screen says ----------------------------------------------------------

    @Test fun decisionCarriesTheAppsRealIdentity() = runBlocking {
        repo.setEscalationThreshold(1)
        val d = env.freshOpen(SHOP).decision()
        assertEquals(SHOP, d.appId)
        assertEquals("Shop", d.appName)
        assertEquals("S", d.initial)
    }

    @Test fun monthlySpendInDecision() = runBlocking {
        repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        repo.logManualPurchase(FOOD, 300, PurchaseTag.PLANNED)
        repo.logManualPurchase(SHOP, 999, PurchaseTag.IMPULSE)
        repo.setEscalationThreshold(1)
        assertEquals(750, env.freshOpen(FOOD).decision().spentThisMonth)
    }

    @Test fun lastImpulseIgnoresPlannedPurchases() = runBlocking {
        env.fakeClock.set(env.at(2026, 10, 13, 21, 0))
        repo.logManualPurchase(FOOD, 300, PurchaseTag.IMPULSE)
        env.fakeClock.set(env.at(2026, 10, 14, 9, 0))
        repo.logManualPurchase(FOOD, 800, PurchaseTag.PLANNED) // more recent, but planned
        val last = repo.previewOverlay(FOOD)!!.lastImpulse!!
        assertEquals(300, last.amount)
        assertEquals(PurchaseTag.IMPULSE, last.tag)
        assertEquals("yesterday by calendar day, though only 12h ago", 1, last.daysAgo)
    }

    @Test fun regretTaggedBuysCountAsLastImpulse() = runBlocking {
        val id = repo.logManualPurchase(FOOD, 650, PurchaseTag.IMPULSE)
        repo.retagPurchase(id, PurchaseTag.REGRET)
        assertEquals(PurchaseTag.REGRET, repo.previewOverlay(FOOD)!!.lastImpulse!!.tag)
    }

    @Test fun noImpulseHistoryMeansNoLastImpulseLine() = runBlocking {
        repo.logManualPurchase(FOOD, 800, PurchaseTag.PLANNED)
        assertNull(repo.previewOverlay(FOOD)!!.lastImpulse)
    }

    @Test fun lateNightHabitIsSurfaced() = runBlocking {
        for (day in 1..4) {
            env.fakeClock.set(env.at(2026, 10, day, 23, 15))
            env.freshOpen(FOOD)
        }
        env.fakeClock.set(env.at(2026, 10, 14, 23, 30))
        assertEquals("mostly after 10pm", repo.previewOverlay(FOOD)!!.pattern)
    }

    @Test fun lastMonthsOpensDontShapeThePattern() = runBlocking {
        for (day in 25..28) {
            env.fakeClock.set(env.at(2026, 9, day, 23, 15))
            env.freshOpen(FOOD)
        }
        env.fakeClock.set(env.at(2026, 10, 14, 10, 0))
        assertNull(repo.previewOverlay(FOOD)!!.pattern)
    }

    // ---- Preview -------------------------------------------------------------------------------

    @Test fun previewWritesNothing() = runBlocking {
        env.freshOpen(FOOD)
        val before = env.db.sessionDao().countSince(FOOD, 0)
        val d = repo.previewOverlay(FOOD)!!
        assertNull(d.sessionId)
        assertEquals(1, d.opensToday)
        assertEquals(before, env.db.sessionDao().countSince(FOOD, 0))
    }

    @Test fun previewOfUnknownAppIsNull() = runBlocking {
        assertNull(repo.previewOverlay("does.not.exist"))
    }
}
