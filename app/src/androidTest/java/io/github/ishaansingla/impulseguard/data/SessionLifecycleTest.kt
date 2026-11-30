package io.github.ishaansingla.impulseguard.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.testing.TestEnv
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.FOOD
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.LAUNCHER
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.SHOP
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionLifecycleTest {
    private lateinit var env: TestEnv
    private val repo get() = env.repo
    private val sessions get() = env.db.sessionDao()

    @Before fun setUp(): Unit = runBlocking {
        env = TestEnv()
        env.addApp(FOOD, AppCategory.FOOD_DELIVERY)
        env.addApp(SHOP, AppCategory.SHOPPING)
    }

    @After fun tearDown() = env.close()

    @Test fun unwatchedAppOpensNoSession() = runBlocking {
        assertEquals(ForegroundResult.NotWatched, repo.onForegroundAppChanged("com.whatsapp"))
        assertEquals(0, sessions.countSince(FOOD, 0) + sessions.countOpen())
    }

    @Test fun nullForegroundIsNotWatched() = runBlocking {
        assertEquals(ForegroundResult.NotWatched, repo.onForegroundAppChanged(null))
    }

    @Test fun watchedAppOpensASession() = runBlocking {
        val result = repo.onForegroundAppChanged(FOOD)
        assertTrue(result is ForegroundResult.Tracked)
        val s = sessions.getById((result as ForegroundResult.Tracked).sessionId)!!
        assertEquals(FOOD, s.appId)
        assertEquals(env.fakeClock.now(), s.startTime)
        assertNull(s.endTime)
        assertFalse(s.overlayShown)
    }

    @Test fun repeatDetectionOfSameAppKeepsOneSession() = runBlocking {
        val first = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        env.fakeClock.advance(10 * 60_000)
        assertEquals(ForegroundResult.SameSession(first.sessionId), repo.onForegroundAppChanged(FOOD))
        assertEquals(1, sessions.countSince(FOOD, 0))
        assertEquals(1, sessions.countOpen())
    }

    @Test fun switchingAppsClosesThePreviousSessionAtSwitchTime() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        env.fakeClock.advance(90_000)
        val switchTime = env.fakeClock.now()
        repo.onForegroundAppChanged(SHOP)
        assertEquals(switchTime, sessions.getById(food.sessionId)!!.endTime)
        assertEquals(1, sessions.countOpen())
    }

    @Test fun leavingToAnUnwatchedAppClosesTheSession() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        repo.onForegroundAppChanged(LAUNCHER)
        assertTrue(sessions.getById(food.sessionId)!!.endTime != null)
        assertEquals(0, sessions.countOpen())
    }

    @Test fun disabledAppIsNotTracked() = runBlocking {
        repo.toggleAppEnabled(FOOD)
        assertEquals(ForegroundResult.NotWatched, repo.onForegroundAppChanged(FOOD))
        assertEquals(0, sessions.countOpen())
    }

    // ---- Resume grace period: the UPI round-trip ------------------------------------------

    @Test fun returningWithinGraceResumesTheSameSession() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        repo.onForegroundAppChanged("com.google.android.apps.nbu.paisa.user") // GPay
        env.fakeClock.advance(ImpulseRepository.RESUME_GRACE_MS)
        assertEquals(ForegroundResult.Resumed(food.sessionId), repo.onForegroundAppChanged(FOOD))
        assertNull("resumed session must be open again", sessions.getById(food.sessionId)!!.endTime)
        assertEquals("a resume is not a new open", 1, sessions.countSince(FOOD, 0))
    }

    @Test fun returningAfterGraceIsANewOpen() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        repo.onForegroundAppChanged(LAUNCHER)
        env.fakeClock.advance(ImpulseRepository.RESUME_GRACE_MS + 1)
        val again = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        assertNotEquals(food.sessionId, again.sessionId)
        assertEquals(2, sessions.countSince(FOOD, 0))
    }

    @Test fun resumeNeverReshowsThePauseScreen() = runBlocking {
        repo.setEscalationThreshold(1) // every new open pauses
        val first = repo.onForegroundAppChanged(FOOD)
        assertTrue(first is ForegroundResult.ShowOverlay)
        repo.onForegroundAppChanged("com.phonepe.app")
        env.fakeClock.advance(20_000)
        assertTrue(repo.onForegroundAppChanged(FOOD) is ForegroundResult.Resumed)
    }

    @Test fun graceIsPerAppNotGlobal() = runBlocking {
        repo.onForegroundAppChanged(FOOD)
        env.fakeClock.advance(30_000)
        // Shop has never been opened, so it can't be "resumed".
        assertTrue(repo.onForegroundAppChanged(SHOP) is ForegroundResult.Tracked)
    }

    // ---- Pause for today ------------------------------------------------------------------

    @Test fun pauseStopsTrackingButStillClosesTheOpenSession() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        repo.pauseForToday()
        assertEquals(ForegroundResult.Paused, repo.onForegroundAppChanged(SHOP))
        assertTrue(sessions.getById(food.sessionId)!!.endTime != null)
        assertEquals(0, sessions.countOpen())
    }

    @Test fun pauseLastsUntilLocalMidnightThenLiftsByItself() = runBlocking {
        repo.pauseForToday()
        assertEquals(env.at(2026, 10, 15), env.settings.current().pausedUntil)

        env.fakeClock.set(env.at(2026, 10, 14, 23, 59, 59))
        assertEquals(ForegroundResult.Paused, repo.onForegroundAppChanged(FOOD))

        env.fakeClock.set(env.at(2026, 10, 15, 0, 0, 0))
        assertTrue(repo.onForegroundAppChanged(FOOD) is ForegroundResult.Tracked)
    }

    @Test fun resumeMonitoringLiftsPauseImmediately() = runBlocking {
        repo.pauseForToday()
        repo.resumeMonitoring()
        assertTrue(repo.onForegroundAppChanged(FOOD) is ForegroundResult.Tracked)
    }

    // ---- Screen off / orphans ---------------------------------------------------------------

    @Test fun closeOpenSessionsEndsThemNow() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        env.fakeClock.advance(5 * 60_000)
        repo.closeOpenSessions()
        assertEquals(env.fakeClock.now(), sessions.getById(food.sessionId)!!.endTime)
    }

    @Test fun closeOpenSessionsWithNothingOpenIsANoOp() = runBlocking {
        repo.closeOpenSessions()
        assertEquals(0, sessions.countOpen())
    }

    @Test fun orphanedSessionIsClosedAtItsStartNotNow() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        val start = env.fakeClock.now()
        env.fakeClock.advance(3 * 3_600_000) // process died, phone sat for 3 hours
        assertEquals(1, repo.recoverOrphanedSessions())
        assertEquals(start, sessions.getById(food.sessionId)!!.endTime)
    }

    @Test fun recoveredOrphanCannotAttractAnUnrelatedPayment() = runBlocking {
        repo.onForegroundAppChanged(FOOD)
        env.fakeClock.advance(3 * 3_600_000)
        repo.recoverOrphanedSessions()
        // The old behaviour closed it "now", so a rent payment a moment later was blamed on Zomato.
        assertNull(repo.findSessionForPayment())
    }

    @Test fun recoveredOrphanIsNeitherAWinNorALoss() = runBlocking {
        repo.onForegroundAppChanged(FOOD)
        env.fakeClock.advance(60_000)
        repo.recoverOrphanedSessions()
        // We don't know if a purchase followed, so it mustn't inflate streak or "₹ saved".
        assertEquals(List<Boolean?>(10) { null }, repo.streakOutcomes.first())
        assertEquals(0, repo.savedThisMonth().first())
    }

    @Test fun recoveryWithNoOrphansReportsZero() = runBlocking {
        assertEquals(0, repo.recoverOrphanedSessions())
    }

    @Test fun closingASessionTwiceKeepsTheFirstEndTime() = runBlocking {
        val food = repo.onForegroundAppChanged(FOOD) as ForegroundResult.Tracked
        val firstEnd = env.fakeClock.now()
        assertEquals(1, sessions.closeSession(food.sessionId, firstEnd))
        assertEquals(0, sessions.closeSession(food.sessionId, firstEnd + 99_999))
        assertEquals(firstEnd, sessions.getById(food.sessionId)!!.endTime)
    }
}
