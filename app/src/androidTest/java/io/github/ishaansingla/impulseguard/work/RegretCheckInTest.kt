package io.github.ishaansingla.impulseguard.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.ishaansingla.impulseguard.domain.Clock
import io.github.ishaansingla.impulseguard.domain.TimeWindows
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.notifications.notificationIdFor
import io.github.ishaansingla.impulseguard.testing.FakeNotifier
import io.github.ishaansingla.impulseguard.testing.TestEnv
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.FOOD
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RegretCheckInTest {
    private lateinit var env: TestEnv
    private val notifier = FakeNotifier()

    @Before fun setUp(): Unit = runBlocking {
        env = TestEnv()
        env.addApp(FOOD, AppCategory.FOOD_DELIVERY)
    }

    @After fun tearDown() = env.close()

    @Test fun asksAboutAnImpulseBuy() = runBlocking {
        val id = env.repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        assertEquals(RegretCheckIn.Outcome.PROMPTED, RegretCheckIn.run(env.repo, notifier, id))
        val prompt = notifier.regretPrompts.single()
        assertEquals(id, prompt.purchaseId)
        assertEquals(450, prompt.amount)
        assertEquals("Food", prompt.appName)
        assertEquals(notificationIdFor("regret:$id"), prompt.notificationId)
    }

    @Test fun doesNotAskTwiceOnceAnswered() = runBlocking {
        val id = env.repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        env.repo.retagPurchase(id, PurchaseTag.REGRET)
        assertEquals(RegretCheckIn.Outcome.ALREADY_RETAGGED, RegretCheckIn.run(env.repo, notifier, id))
        assertTrue(notifier.regretPrompts.isEmpty())
    }

    @Test fun neverAsksAboutPlannedBuys() = runBlocking {
        val id = env.repo.logManualPurchase(FOOD, 450, PurchaseTag.PLANNED)
        assertEquals(RegretCheckIn.Outcome.ALREADY_RETAGGED, RegretCheckIn.run(env.repo, notifier, id))
    }

    @Test fun purchaseDeletedWithItsAppIsSkipped() = runBlocking {
        val id = env.repo.logManualPurchase(FOOD, 450, PurchaseTag.IMPULSE)
        env.repo.removeWatchedApp(FOOD)
        assertEquals(RegretCheckIn.Outcome.MISSING, RegretCheckIn.run(env.repo, notifier, id))
    }

    @Test fun workerRejectsMissingInput() {
        val worker = TestListenableWorkerBuilder<RegretCheckInWorker>(ApplicationProvider.getApplicationContext()).build()
        val result = runBlocking { worker.doWork() }
        assertEquals(ListenableWorker.Result.failure(), result)
    }

    // ---- Scheduling through WorkManager -------------------------------------------------------

    private fun testWorkManager(context: Context): WorkManager {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        return WorkManager.getInstance(context)
    }

    @Test fun schedulesOneDelayedCheckInPerPurchase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = testWorkManager(context)
        val now = env.at(2026, 10, 14, 14, 0)
        val scheduler = WorkManagerRegretScheduler(context, TimeWindows { env.zone }, Clock { now })

        scheduler.onImpulseLogged(purchaseId = 77, timestamp = now)
        scheduler.onImpulseLogged(purchaseId = 77, timestamp = now) // redelivery

        val infos = wm.getWorkInfosForUniqueWork(RegretCheckInWorker.uniqueName(77)).get()
        assertEquals(1, infos.size)
        assertEquals("waits until tomorrow", WorkInfo.State.ENQUEUED, infos.single().state)
        assertEquals(24 * 3_600_000L, infos.single().initialDelayMillis)
    }

    @Test fun lateNightPurchaseIsCheckedAtNinePmNextDay() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = testWorkManager(context)
        val now = env.at(2026, 10, 14, 23, 30)
        val scheduler = WorkManagerRegretScheduler(context, TimeWindows { env.zone }, Clock { now })
        scheduler.onImpulseLogged(purchaseId = 78, timestamp = now)
        val info = wm.getWorkInfosForUniqueWork(RegretCheckInWorker.uniqueName(78)).get().single()
        assertEquals(env.at(2026, 10, 15, 21, 0) - now, info.initialDelayMillis)
    }
}
