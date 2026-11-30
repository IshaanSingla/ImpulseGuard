package io.github.ishaansingla.impulseguard.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ishaansingla.impulseguard.data.ForegroundResult
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.notifications.notificationIdFor
import io.github.ishaansingla.impulseguard.testing.FakeNotifier
import io.github.ishaansingla.impulseguard.testing.TestEnv
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.FOOD
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.LAUNCHER
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaymentCheckInCoordinatorTest {
    private lateinit var env: TestEnv
    private lateinit var notifier: FakeNotifier
    private lateinit var coordinator: PaymentCheckInCoordinator

    private val own = "io.github.ishaansingla.impulseguard"
    private val gpay = "com.google.android.apps.nbu.paisa.user"
    private val bankSms = "com.google.android.apps.messaging"

    private fun note(text: String, from: String = gpay, postTime: Long = env.fakeClock.now(), ongoing: Boolean = false, summary: Boolean = false) =
        IncomingNotification(from, postTime, text, ongoing, summary)

    @Before fun setUp(): Unit = runBlocking {
        env = TestEnv()
        env.addApp(FOOD, AppCategory.FOOD_DELIVERY)
        env.repo.setSmarterTracking(true)
        notifier = FakeNotifier()
        coordinator = PaymentCheckInCoordinator(env.repo, notifier, own, env.clock)
    }

    @After fun tearDown() = env.close()

    private suspend fun openFood(): Long = (env.repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked).sessionId

    @Test fun paymentDuringSessionPromptsOnce() = runBlocking {
        val s = openFood()
        assertEquals(CheckInOutcome.PROMPTED, coordinator.onNotification(note("Paid ₹450 to Zomato")))
        val prompt = notifier.paymentPrompts.single()
        assertEquals(s, prompt.sessionId)
        assertEquals(FOOD, prompt.appId)
        assertEquals("Food", prompt.appName)
        assertEquals(450, prompt.amount)
        assertEquals(notificationIdFor(prompt.dedupeKey), prompt.notificationId)
    }

    @Test fun sameRefRePostedIsNotPromptedAgain() = runBlocking {
        openFood()
        coordinator.onNotification(note("Paid ₹450 to Zomato"))
        env.fakeClock.advance(2_000)
        assertEquals(CheckInOutcome.DUPLICATE, coordinator.onNotification(note("Paid ₹450 to Zomato")))
        assertEquals(1, notifier.paymentPrompts.size)
    }

    @Test fun upiAndBankSmsForOnePaymentGiveOnePrompt() = runBlocking {
        openFood()
        coordinator.onNotification(note("₹450 paid to Zomato", from = gpay))
        val sms = coordinator.onNotification(note("Rs.450.00 debited from a/c XX12 for UPI. Avl bal Rs 9,550", from = bankSms))
        assertEquals(CheckInOutcome.DUPLICATE, sms)
        assertEquals(1, notifier.paymentPrompts.size)
    }

    @Test fun simultaneousReportsFromSeveralAppsStillPromptOnce() = runBlocking {
        openFood()
        val outcomes = (1..10).map { i ->
            async(Dispatchers.Default) { coordinator.onNotification(note("Paid ₹450 to Zomato", from = "src$i")) }
        }.awaitAll()
        assertEquals(1, outcomes.count { it == CheckInOutcome.PROMPTED })
        assertEquals(1, notifier.paymentPrompts.size)
    }

    @Test fun differentAmountIsADifferentPayment() = runBlocking {
        openFood()
        coordinator.onNotification(note("Paid ₹450 to Zomato"))
        assertEquals(CheckInOutcome.PROMPTED, coordinator.onNotification(note("Paid ₹120 to Zomato tip")))
    }

    @Test fun alreadyLoggedManuallyIsNotPrompted() = runBlocking {
        openFood()
        env.repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertEquals(CheckInOutcome.DUPLICATE, coordinator.onNotification(note("Paid ₹450 to Zomato")))
        assertTrue(notifier.paymentPrompts.isEmpty())
    }

    @Test fun paymentAfterTheWindowIsIgnored() = runBlocking {
        openFood()
        env.repo.onForegroundAppChanged(LAUNCHER)
        env.fakeClock.advance(61_000)
        assertEquals(CheckInOutcome.NO_SESSION, coordinator.onNotification(note("Paid ₹450")))
    }

    @Test fun noWatchedSessionMeansNoPrompt() = runBlocking {
        assertEquals(CheckInOutcome.NO_SESSION, coordinator.onNotification(note("Paid ₹450 to landlord")))
    }

    @Test fun offUnlessTheUserOptedIn() = runBlocking {
        env.repo.setSmarterTracking(false)
        openFood()
        assertEquals(CheckInOutcome.TRACKING_OFF, coordinator.onNotification(note("Paid ₹450 to Zomato")))
        assertTrue(notifier.paymentPrompts.isEmpty())
    }

    @Test fun silentWhilePaused() = runBlocking {
        openFood()
        env.repo.pauseForToday()
        assertEquals(CheckInOutcome.PAUSED, coordinator.onNotification(note("Paid ₹450 to Zomato")))
    }

    @Test fun ignoresItsOwnNotifications() = runBlocking {
        openFood()
        assertEquals(CheckInOutcome.IGNORED, coordinator.onNotification(note("₹450 at Food — planned or impulse? paid", from = own)))
    }

    @Test fun ignoresInProgressAndGroupSummaries() = runBlocking {
        openFood()
        assertEquals(CheckInOutcome.IGNORED, coordinator.onNotification(note("Paid ₹450", ongoing = true)))
        assertEquals(CheckInOutcome.IGNORED, coordinator.onNotification(note("Paid ₹450", summary = true)))
    }

    @Test fun nonPaymentTextIsIgnored() = runBlocking {
        openFood()
        assertEquals(CheckInOutcome.NOT_A_PAYMENT, coordinator.onNotification(note("Rahul sent you ₹500")))
        assertEquals(CheckInOutcome.NOT_A_PAYMENT, coordinator.onNotification(note("Your OTP is 123456 for ₹450 payment")))
    }

    @Test fun endToEndPromptThenTapThenDoubleTap() = runBlocking {
        val s = openFood()
        coordinator.onNotification(note("Paid ₹450 to Zomato"))
        val prompt = notifier.paymentPrompts.single()

        val id = env.repo.logNotificationPurchase(prompt.sessionId, prompt.appId, prompt.amount, planned = false, dedupeKey = prompt.dedupeKey)
        assertNotNull(id)
        assertNull(env.repo.logNotificationPurchase(prompt.sessionId, prompt.appId, prompt.amount, planned = false, dedupeKey = prompt.dedupeKey))

        val row = env.db.purchaseLogDao().getById(id!!)!!
        assertEquals(s, row.sessionId)
        assertEquals(PurchaseTag.IMPULSE, row.tag)
        // and a later report of the same payment is recognised as already logged
        assertEquals(CheckInOutcome.DUPLICATE, coordinator.onNotification(note("Rs 450 debited", from = bankSms)))
    }

    @Test fun promptIdsAreStableAndDistinctPerPayment() {
        val a = notificationIdFor("pay:1:450:1000")
        assertEquals(a, notificationIdFor("pay:1:450:1000"))
        assertTrue(a != notificationIdFor("pay:2:450:1000"))
        assertTrue("never collides with the foreground-service id", a >= 10_000)
        assertTrue(notificationIdFor("") >= 10_000)
    }
}
