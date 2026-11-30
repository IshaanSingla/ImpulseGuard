package io.github.ishaansingla.impulseguard.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.PurchaseSource
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.testing.TestEnv
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.FOOD
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.LAUNCHER
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.SHOP
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PurchaseTest {
    private lateinit var env: TestEnv
    private val repo get() = env.repo
    private val purchases get() = env.db.purchaseLogDao()

    @Before fun setUp(): Unit = runBlocking {
        env = TestEnv()
        env.addApp(FOOD, AppCategory.FOOD_DELIVERY)
        env.addApp(SHOP, AppCategory.SHOPPING)
    }

    @After fun tearDown() = env.close()

    private fun sessionOf(r: ForegroundResult) = (r as ForegroundResult.Tracked).sessionId

    // ---- Manual logging: attribution -------------------------------------------------------

    @Test fun deletingAPurchaseRemovesItFromTotalsAndStreak() = runBlocking {
        repo.onForegroundAppChanged(FOOD)
        val id = repo.logManualPurchase(FOOD, 700, PurchaseTag.IMPULSE)
        repo.onForegroundAppChanged(LAUNCHER)
        assertEquals(700, repo.spentThisMonth().first())
        assertEquals(false, repo.streakOutcomes.first().last())

        assertTrue(repo.deletePurchase(id))
        assertEquals(0, repo.spentThisMonth().first())
        assertEquals(true, repo.streakOutcomes.first().last())
        assertNull(repo.getPurchase(id))
        // Deleting twice is harmless.
        assertEquals(false, repo.deletePurchase(id))
    }

    @Test fun retaggingAPurchaseKeepsItsAmount() = runBlocking {
        val id = repo.logManualPurchase(FOOD, 300, PurchaseTag.IMPULSE)
        assertTrue(repo.retagPurchase(id, PurchaseTag.PLANNED))
        val p = repo.getPurchase(id)!!
        assertEquals(PurchaseTag.PLANNED, p.tag)
        assertEquals(300, p.amount)
    }

    @Test fun manualLogAttachesToTheOpenSessionOfThatApp() = runBlocking {
        val s = sessionOf(repo.onForegroundAppChanged(FOOD))
        val id = repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        val row = purchases.getById(id)!!
        assertEquals(s, row.sessionId)
        assertEquals(PurchaseSource.MANUAL, row.source)
        assertEquals(env.fakeClock.now(), row.timestamp)
    }

    @Test fun manualLogFallsBackToTheAppsSessionThatJustEnded() = runBlocking {
        val food = sessionOf(repo.onForegroundAppChanged(FOOD))
        env.fakeClock.advance(2 * 60_000)
        repo.onForegroundAppChanged(SHOP) // food closes, shop is now open
        env.fakeClock.advance(ImpulseRepository.MANUAL_ATTRIBUTION_MS)
        val id = repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertEquals("linked to food, not the open shop session", food, purchases.getById(id)!!.sessionId)
    }

    @Test fun manualLogLongAfterTheSessionIsUnattributed() = runBlocking {
        repo.onForegroundAppChanged(FOOD)
        repo.onForegroundAppChanged(LAUNCHER)
        env.fakeClock.advance(ImpulseRepository.MANUAL_ATTRIBUTION_MS + 1)
        val id = repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertNull(purchases.getById(id)!!.sessionId)
    }

    @Test fun manualLogWithNoSessionsAtAllIsUnattributed() = runBlocking {
        assertNull(purchases.getById(repo.logManualPurchase(SHOP, 99, PurchaseTag.PLANNED))!!.sessionId)
    }

    // ---- Manual logging: validation ----------------------------------------------------------

    @Test fun zeroAmountIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.logManualPurchase(FOOD, 0, PurchaseTag.IMPULSE) } }
    }

    @Test fun negativeAmountIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.logManualPurchase(FOOD, -5, PurchaseTag.IMPULSE) } }
    }

    @Test fun amountOverCapIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.logManualPurchase(FOOD, 1_000_001, PurchaseTag.IMPULSE) }
        }
    }

    @Test fun unknownAppIsRejectedAndNothingIsWritten() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.logManualPurchase("ghost.app", 100, PurchaseTag.IMPULSE) }
        }
        assertTrue(repo.recentPurchases.first().isEmpty())
    }

    // ---- Regret check-in scheduling hook -----------------------------------------------------

    @Test fun impulseBuysScheduleTheRegretCheckIn() = runBlocking {
        val id = repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertEquals(listOf(id to env.fakeClock.now()), env.listener.calls.toList())
    }

    @Test fun plannedBuysDoNot() = runBlocking {
        repo.logManualPurchase(FOOD, 450, PurchaseTag.PLANNED)
        assertTrue(env.listener.calls.isEmpty())
    }

    // ---- Notification-sourced logging ------------------------------------------------------

    @Test fun notificationPurchaseIsLoggedOnce() = runBlocking {
        val s = sessionOf(repo.onForegroundAppChanged(FOOD))
        val first = repo.logNotificationPurchase(s, FOOD, 450, planned = false, dedupeKey = "k1")
        val second = repo.logNotificationPurchase(s, FOOD, 450, planned = false, dedupeKey = "k1")
        assertNotNull(first)
        assertNull("double tap / redelivered broadcast must not log twice", second)
        assertEquals(1, repo.recentPurchases.first().size)
        val row = purchases.getById(first!!)!!
        assertEquals(PurchaseSource.NOTIFICATION, row.source)
        assertEquals(PurchaseTag.IMPULSE, row.tag)
        assertEquals(s, row.sessionId)
        assertEquals(1, env.listener.calls.size)
    }

    @Test fun plannedChoiceIsStoredAsPlanned() = runBlocking {
        val s = sessionOf(repo.onForegroundAppChanged(FOOD))
        val id = repo.logNotificationPurchase(s, FOOD, 450, planned = true, dedupeKey = "k")!!
        assertEquals(PurchaseTag.PLANNED, purchases.getById(id)!!.tag)
        assertTrue(env.listener.calls.isEmpty())
    }

    @Test fun differentKeysAreDifferentPurchases() = runBlocking {
        val s = sessionOf(repo.onForegroundAppChanged(FOOD))
        assertNotNull(repo.logNotificationPurchase(s, FOOD, 450, false, "a"))
        assertNotNull(repo.logNotificationPurchase(s, FOOD, 450, false, "b"))
        assertEquals(2, repo.recentPurchases.first().size)
    }

    @Test fun manualEntriesAreNeverDeduplicated() = runBlocking {
        repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertEquals(2, repo.recentPurchases.first().size) // null dedupe keys never collide
    }

    @Test fun tapAfterTheAppWasRemovedIsDropped() = runBlocking {
        val s = sessionOf(repo.onForegroundAppChanged(FOOD))
        repo.removeWatchedApp(FOOD)
        assertNull(repo.logNotificationPurchase(s, FOOD, 450, false, "k"))
    }

    @Test fun staleSessionIdIsLoggedUnattributed() = runBlocking {
        val id = repo.logNotificationPurchase(sessionId = 9_999, appId = FOOD, amount = 450, planned = false, dedupeKey = "k")
        assertNull(purchases.getById(id!!)!!.sessionId)
    }

    @Test fun invalidAmountFromAnIntentIsDropped() = runBlocking {
        assertNull(repo.logNotificationPurchase(1, FOOD, 0, false, "k0"))
        assertNull(repo.logNotificationPurchase(1, FOOD, 2_000_000, false, "k1"))
        assertTrue(repo.recentPurchases.first().isEmpty())
    }

    // ---- Payment attribution window ----------------------------------------------------------

    @Test fun paymentDuringASessionBelongsToIt() = runBlocking {
        // e.g. Amazon card payment: the user never leaves the app
        val s = sessionOf(repo.onForegroundAppChanged(SHOP))
        assertEquals(s, repo.findSessionForPayment()!!.id)
    }

    @Test fun paymentJustAfterLeavingBelongsToThatSession() = runBlocking {
        val s = sessionOf(repo.onForegroundAppChanged(FOOD))
        repo.onForegroundAppChanged("com.google.android.apps.nbu.paisa.user")
        env.fakeClock.advance(ImpulseRepository.PAYMENT_WINDOW_MS)
        assertEquals(s, repo.findSessionForPayment()!!.id)
    }

    @Test fun paymentAfterTheWindowBelongsToNothing() = runBlocking {
        repo.onForegroundAppChanged(FOOD)
        repo.onForegroundAppChanged(LAUNCHER)
        env.fakeClock.advance(ImpulseRepository.PAYMENT_WINDOW_MS + 1)
        assertNull(repo.findSessionForPayment())
    }

    @Test fun openSessionWinsOverARecentlyClosedOne() = runBlocking {
        repo.onForegroundAppChanged(FOOD)
        env.fakeClock.advance(10_000)
        val shop = sessionOf(repo.onForegroundAppChanged(SHOP))
        assertEquals(shop, repo.findSessionForPayment()!!.id)
    }

    @Test fun similarPurchaseDetection() = runBlocking {
        val s = sessionOf(repo.onForegroundAppChanged(FOOD))
        repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertTrue(repo.hasRecentSimilarPurchase(s, 450))
        assertTrue(!repo.hasRecentSimilarPurchase(s, 451))
        env.fakeClock.advance(ImpulseRepository.MANUAL_ATTRIBUTION_MS + 1)
        assertTrue("old enough to be a separate payment", !repo.hasRecentSimilarPurchase(s, 450))
    }

    // ---- Retagging ---------------------------------------------------------------------------

    @Test fun retag() = runBlocking {
        val id = repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertTrue(repo.retagPurchase(id, PurchaseTag.REGRET))
        assertEquals(PurchaseTag.REGRET, repo.getPurchase(id)!!.tag)
    }

    @Test fun retagOfMissingPurchaseReportsFalse() = runBlocking {
        assertTrue(!repo.retagPurchase(12345, PurchaseTag.REGRET))
    }

    @Test fun getPurchaseResolvesTheAppName() = runBlocking {
        val id = repo.logManualPurchase(SHOP, 1200, PurchaseTag.IMPULSE)
        val p = repo.getPurchase(id)!!
        assertEquals("Shop", p.appName)
        assertEquals(1200, p.amount)
    }
}
