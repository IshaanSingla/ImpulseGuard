package io.github.ishaansingla.impulseguard.testing

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ishaansingla.impulseguard.data.ForegroundResult
import io.github.ishaansingla.impulseguard.data.ImpulseRepository
import io.github.ishaansingla.impulseguard.data.PurchaseListener
import io.github.ishaansingla.impulseguard.data.local.AppDatabase
import io.github.ishaansingla.impulseguard.data.settings.SettingsDataStore
import io.github.ishaansingla.impulseguard.domain.Clock
import io.github.ishaansingla.impulseguard.domain.TimeWindows
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.notifications.CheckInNotifier
import io.github.ishaansingla.impulseguard.notifications.PaymentPrompt
import io.github.ishaansingla.impulseguard.notifications.RegretPrompt
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** A clock tests move by hand. Thread-safe so concurrency tests can share it. */
class FakeClock(start: Long) : Clock {
    private val t = AtomicLong(start)
    override fun now(): Long = t.get()
    fun set(value: Long) = t.set(value)
    fun advance(ms: Long) {
        t.addAndGet(ms)
    }
}

/** Every call moves time forward, so concurrent callers each see a "later" moment. */
class AutoAdvancingClock(start: Long, private val step: Long) : Clock {
    private val t = AtomicLong(start)
    override fun now(): Long = t.getAndAdd(step)
}

class RecordingListener : PurchaseListener {
    val calls = CopyOnWriteArrayList<Pair<Long, Long>>()
    override fun onImpulseLogged(purchaseId: Long, timestamp: Long) {
        calls += purchaseId to timestamp
    }
}

class FakeNotifier : CheckInNotifier {
    val paymentPrompts = CopyOnWriteArrayList<PaymentPrompt>()
    val regretPrompts = CopyOnWriteArrayList<RegretPrompt>()
    val cancelled = CopyOnWriteArrayList<Int>()
    override fun showPaymentPrompt(prompt: PaymentPrompt) {
        paymentPrompts += prompt
    }
    override fun showRegretPrompt(prompt: RegretPrompt) {
        regretPrompts += prompt
    }
    override fun cancel(notificationId: Int) {
        cancelled += notificationId
    }
}

/**
 * A fully wired repository over an in-memory Room database and a throwaway
 * DataStore file, with time pinned to a fixed zone (IST, no DST).
 */
class TestEnv(clock: Clock? = null) {
    val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    val context: Context = ApplicationProvider.getApplicationContext()

    /** Wednesday 14 Oct 2026, 10:00 IST. */
    val fakeClock = FakeClock(at(2026, 10, 14, 10, 0))
    val clock: Clock = clock ?: fakeClock

    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file = File(context.cacheDir, "test-${UUID.randomUUID()}.preferences_pb")
    val settings = SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
    val windows = TimeWindows { zone }
    val listener = RecordingListener()
    val repo = ImpulseRepository(db, settings, this.clock, windows, listener)

    fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0, s: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toInstant().toEpochMilli()

    suspend fun addApp(pkg: String, category: AppCategory = AppCategory.OTHER, weeklyLimit: Int? = null) {
        repo.addWatchedApp(pkg, pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }, category)
        if (weeklyLimit != null) repo.setWeeklyLimit(pkg, weeklyLimit)
    }

    /** Leave whatever's open, wait past the resume grace period, then open [pkg]. */
    suspend fun freshOpen(pkg: String): ForegroundResult {
        repo.onForegroundAppChanged(LAUNCHER)
        fakeClock.advance(2 * 60_000)
        return repo.onForegroundAppChanged(pkg)
    }

    fun close() {
        db.close()
        scope.cancel()
        file.delete()
    }

    companion object {
        const val FOOD = "test.food.Food"
        const val FOOD2 = "test.food.Foodie"
        const val SHOP = "test.shop.Shop"
        const val OTHER = "test.other.Other"
        const val LAUNCHER = "com.android.launcher3"
    }
}
