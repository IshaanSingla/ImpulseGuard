package io.github.ishaansingla.impulseguard.data

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.testing.AutoAdvancingClock
import io.github.ishaansingla.impulseguard.model.DefaultWatchedApps
import io.github.ishaansingla.impulseguard.testing.TestEnv
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.FOOD
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.LAUNCHER
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.OTHER
import io.github.ishaansingla.impulseguard.testing.TestEnv.Companion.SHOP
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The monitoring service, the notification listener and the UI all write
 * concurrently. These tests hammer the repository from many threads at once and
 * check the invariants the old non-transactional code could break.
 */
@RunWith(AndroidJUnit4::class)
class ConcurrencyTest {
    private lateinit var env: TestEnv
    private val repo get() = env.repo
    private val sessions get() = env.db.sessionDao()

    @Before fun setUp(): Unit = runBlocking {
        // Each clock read is 61s later, so concurrent calls are distinct opens, not resumes.
        env = TestEnv(clock = AutoAdvancingClock(start = 1_790_000_000_000, step = 61_000))
        env.addApp(FOOD, AppCategory.FOOD_DELIVERY)
        env.addApp(SHOP, AppCategory.SHOPPING)
        env.addApp(OTHER, AppCategory.OTHER)
    }

    @After fun tearDown() = env.close()

    private fun scalar(sql: String): Long =
        env.db.openHelper.readableDatabase.query(SimpleSQLiteQuery(sql)).use { c -> c.moveToFirst(); c.getLong(0) }

    @Test fun neverMoreThanOneOpenSessionUnderConcurrentSwitches() = runBlocking {
        val targets = listOf(FOOD, SHOP, OTHER, LAUNCHER, null)
        (0 until 400).map { i ->
            async(Dispatchers.Default) { repo.onForegroundAppChanged(targets[i % targets.size]) }
        }.awaitAll()

        assertTrue("at most one app can be in the foreground", sessions.countOpen() <= 1)
        assertEquals("every closed session ends at or after it starts", 0L, scalar("SELECT COUNT(*) FROM sessions WHERE endTime < startTime"))
        assertTrue("work actually happened", scalar("SELECT COUNT(*) FROM sessions") > 50)
    }

    @Test fun mixedWritersKeepEveryInvariant() = runBlocking {
        val failures = AtomicInteger()
        val jobs = buildList {
            repeat(150) { i -> add(launch(Dispatchers.Default) { repo.onForegroundAppChanged(listOf(FOOD, SHOP, LAUNCHER)[i % 3]) }) }
            repeat(60) { i -> add(launch(Dispatchers.Default) { repo.logManualPurchase(if (i % 2 == 0) FOOD else SHOP, 100 + i, PurchaseTag.IMPULSE) }) }
            repeat(60) { i -> add(launch(Dispatchers.Default) { repo.logNotificationPurchase(i.toLong(), OTHER, 50, i % 2 == 0, "n$i") }) }
            repeat(20) { add(launch(Dispatchers.Default) { repo.closeOpenSessions() }) }
            repeat(10) { add(launch(Dispatchers.Default) { repo.recoverOrphanedSessions() }) }
            repeat(30) { add(launch(Dispatchers.Default) { runCatching { repo.findSessionForPayment() }.onFailure { failures.incrementAndGet() } }) }
            repeat(20) { add(launch(Dispatchers.Default) { repo.previewOverlay(FOOD) }) }
        }
        jobs.forEach { it.join() }

        assertEquals(0, failures.get())
        assertTrue(sessions.countOpen() <= 1)
        assertEquals(0L, scalar("SELECT COUNT(*) FROM sessions WHERE endTime < startTime"))
        assertEquals("every manual and notification log landed", 120L, scalar("SELECT COUNT(*) FROM purchase_log"))
        assertEquals("no dangling session references", 0L,
            scalar("SELECT COUNT(*) FROM purchase_log WHERE sessionId IS NOT NULL AND sessionId NOT IN (SELECT id FROM sessions)"))
    }

    @Test fun simultaneousTapsOnOnePromptLogExactlyOnce() = runBlocking {
        val results = (1..25).map {
            async(Dispatchers.Default) { repo.logNotificationPurchase(1, FOOD, 450, planned = false, dedupeKey = "same-payment") }
        }.awaitAll()
        assertEquals(1, results.count { it != null })
        assertEquals(1L, scalar("SELECT COUNT(*) FROM purchase_log"))
        assertEquals("check-in scheduled once", 1, env.listener.calls.size)
    }

    @Test fun concurrentTogglesNeverLoseAnUpdate() = runBlocking {
        // 40 toggles = back to the start. A read-then-write toggle would drop some.
        (1..40).map { async(Dispatchers.Default) { repo.toggleAppEnabled(FOOD) } }.awaitAll()
        assertTrue(repo.getWatchedApp(FOOD)!!.enabled)
        (1..41).map { async(Dispatchers.Default) { repo.toggleAppEnabled(FOOD) } }.awaitAll()
        assertTrue(!repo.getWatchedApp(FOOD)!!.enabled)
    }

    @Test fun concurrentSeedingNeverDuplicates() = runBlocking {
        val fresh = TestEnv()
        try {
            (1..12).map { async(Dispatchers.Default) { fresh.repo.seedDefaultAppsOnce() } }.awaitAll()
            assertEquals(DefaultWatchedApps.CATALOG.size, fresh.repo.watchedApps.first().size)
        } finally {
            fresh.close()
        }
    }

    @Test fun concurrentAddsOfTheSameAppCreateOneRow() = runBlocking {
        val added = (1..20).map {
            async(Dispatchers.Default) { repo.addWatchedApp("com.flipkart.android", "Flipkart", AppCategory.SHOPPING) }
        }.awaitAll()
        assertEquals(1, added.count { it })
        assertEquals(1L, scalar("SELECT COUNT(*) FROM watched_apps WHERE packageName = 'com.flipkart.android'"))
    }

    @Test fun removingAnAppWhileItIsBeingUsedLeavesNoOrphans() = runBlocking {
        val jobs = buildList {
            repeat(100) { i -> add(launch(Dispatchers.Default) { repo.onForegroundAppChanged(if (i % 2 == 0) FOOD else LAUNCHER) }) }
            repeat(40) { add(launch(Dispatchers.Default) { runCatching { repo.logManualPurchase(FOOD, 10, PurchaseTag.IMPULSE) } }) }
            add(launch(Dispatchers.Default) { repo.removeWatchedApp(FOOD) })
        }
        jobs.forEach { it.join() }
        repo.removeWatchedApp(FOOD) // whatever raced in after the first removal
        assertEquals(0L, scalar("SELECT COUNT(*) FROM sessions WHERE appId = '$FOOD'"))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM purchase_log WHERE appId = '$FOOD'"))
        val violations = env.db.openHelper.readableDatabase.query(SimpleSQLiteQuery("PRAGMA foreign_key_check")).use { it.count }
        assertEquals("foreign keys hold", 0, violations)
    }
}
