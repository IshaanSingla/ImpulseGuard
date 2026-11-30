package io.github.ishaansingla.impulseguard.data

import androidx.room.withTransaction
import io.github.ishaansingla.impulseguard.data.local.AppDatabase
import io.github.ishaansingla.impulseguard.data.local.PurchaseLogEntity
import io.github.ishaansingla.impulseguard.data.local.SessionEntity
import io.github.ishaansingla.impulseguard.data.local.WatchedAppEntity
import io.github.ishaansingla.impulseguard.data.settings.SettingsDataStore
import io.github.ishaansingla.impulseguard.data.settings.UserSettings
import io.github.ishaansingla.impulseguard.domain.Clock
import io.github.ishaansingla.impulseguard.domain.PaymentParser
import io.github.ishaansingla.impulseguard.domain.SystemClock
import io.github.ishaansingla.impulseguard.domain.TimeWindows
import io.github.ishaansingla.impulseguard.domain.timeOfDayPattern
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.ColorRole
import io.github.ishaansingla.impulseguard.model.DayCount
import io.github.ishaansingla.impulseguard.model.DefaultWatchedApps
import io.github.ishaansingla.impulseguard.model.LastPurchase
import io.github.ishaansingla.impulseguard.model.OverlayDecision
import io.github.ishaansingla.impulseguard.model.PurchaseLogEntry
import io.github.ishaansingla.impulseguard.model.PurchaseSource
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.WatchedApp
import io.github.ishaansingla.impulseguard.model.formatRupees
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** What happened when the foreground app changed. */
sealed interface ForegroundResult {
    /** Monitoring is paused for today; any open session was still closed. */
    data object Paused : ForegroundResult

    /** The new foreground app isn't a watched, enabled app. */
    data object NotWatched : ForegroundResult

    /** Still in the same session (e.g. a repeat detection of the same app). */
    data class SameSession(val sessionId: Long) : ForegroundResult

    /** Came back to an app within the grace period — treated as the same visit, never re-paused. */
    data class Resumed(val sessionId: Long) : ForegroundResult

    /** A new session, below every threshold. */
    data class Tracked(val sessionId: Long) : ForegroundResult

    /** A new session that crossed a threshold — show the pause screen. */
    data class ShowOverlay(val decision: OverlayDecision) : ForegroundResult
}

/** Hook for side effects that live outside the data layer (e.g. scheduling the regret check-in). */
fun interface PurchaseListener {
    fun onImpulseLogged(purchaseId: Long, timestamp: Long)
}

/**
 * The single source of truth for both the UI and the background services. Every
 * read-modify-write runs inside a Room transaction, so concurrent callers (the
 * monitoring service, the notification listener, the UI) can't interleave.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImpulseRepository(
    private val db: AppDatabase,
    private val settingsStore: SettingsDataStore,
    private val clock: Clock = SystemClock,
    private val windows: TimeWindows = TimeWindows(),
    private val purchaseListener: PurchaseListener = PurchaseListener { _, _ -> },
) {
    private val apps = db.watchedAppDao()
    private val sessions = db.sessionDao()
    private val purchases = db.purchaseLogDao()

    // Bumped whenever wall-clock time may have jumped relative to coroutine delays
    // (deep sleep, manual time change, time-zone change); restarts every period ticker.
    private val clockEpoch = MutableStateFlow(0L)

    /**
     * Coroutine `delay` runs on the monotonic uptime clock, which stops while the CPU
     * deep-sleeps. With the monitoring service keeping the process alive for days, a
     * one-hour delay could take days of real time and leave "today" pointing at an old
     * date. Call this on resume / screen on / time-change broadcasts.
     */
    fun onClockMaybeChanged() {
        clockEpoch.value = clockEpoch.value + 1
    }

    // ---- Observed state ------------------------------------------------------------------

    val settings: Flow<UserSettings> = settingsStore.settings

    val watchedApps: Flow<List<WatchedApp>> = apps.observeAll().map { list -> list.map { it.toDomain() } }

    val recentPurchases: Flow<List<PurchaseLogEntry>> =
        combine(purchases.observeRecent(RECENT_PURCHASES), watchedApps) { log, appList ->
            val byId = appList.associateBy { it.id }
            log.map { it.toDomain(byId[it.appId]) }
        }

    /** Last 10 closed sessions, oldest first; true = no purchase followed. Padded with null. */
    val streakOutcomes: Flow<List<Boolean?>> =
        sessions.observeRecentOutcomes(STREAK_LENGTH).map { outcomes ->
            val real = outcomes.sortedBy { it.startTime }.map { it.won }
            List(STREAK_LENGTH - real.size) { null } + real
        }

    fun opensThisMonth(): Flow<Int> = perMonth { since -> sessions.observeCountSince(since) }

    fun spentThisMonth(): Flow<Int> = perMonth { since -> purchases.observeSpentSince(since) }

    /** Money "saved" = paused sessions you walked away from × your average impulse buy. */
    fun savedThisMonth(): Flow<Int> = perMonth { since ->
        combine(sessions.observeWonCountSince(since), purchases.observeAverageImpulseAmount()) { won, avg ->
            won * (avg?.roundToInt() ?: DEFAULT_AVG_IMPULSE)
        }
    }

    fun opensTodayByApp(): Flow<Map<String, Int>> = perDay { since ->
        sessions.observeOpensSinceByApp(since).map { rows -> rows.associate { it.appId to it.cnt } }
    }

    /** Opens per day for the last 7 days, oldest first, including empty days. */
    fun opensLast7Days(): Flow<List<DayCount>> = perDay { todayStart ->
        val since = windows.startOfDayDaysAgo(todayStart, 6)
        sessions.observeStartTimesSince(since).map { times ->
            val counts = times.groupingBy { windows.startOfDay(it) }.eachCount()
            (6L downTo 0L).map { daysAgo ->
                val day = windows.startOfDayDaysAgo(todayStart, daysAgo)
                DayCount(day, counts[day] ?: 0)
            }
        }
    }

    // ---- Watched apps -------------------------------------------------------------------

    /** Seeds the default catalogue once per install — removing every app must not bring them back. */
    suspend fun seedDefaultAppsOnce() {
        if (settingsStore.current().defaultsSeeded) return
        db.withTransaction {
            DefaultWatchedApps.CATALOG.forEach { apps.insertIfAbsent(it.toEntity()) }
        }
        settingsStore.markDefaultsSeeded()
    }

    /** Returns false if [packageName] is already watched (its limit and history are kept). */
    suspend fun addWatchedApp(packageName: String, name: String, category: AppCategory): Boolean {
        require(packageName.isNotBlank()) { "packageName is blank" }
        val label = name.trim().ifEmpty { packageName }
        val entity = WatchedAppEntity(
            packageName = packageName,
            name = label,
            category = category,
            initial = label.first().uppercase(),
            colorRole = if (category == AppCategory.FOOD_DELIVERY) ColorRole.ACCENT else ColorRole.ACCENT2,
            weeklyLimit = DEFAULT_APP_LIMIT,
            enabled = true,
        )
        return apps.insertIfAbsent(entity) != -1L
    }

    /** Deletes the app and, via foreign-key cascades, its sessions and purchases. */
    suspend fun removeWatchedApp(packageName: String) {
        apps.delete(packageName)
    }

    suspend fun toggleAppEnabled(packageName: String) {
        apps.toggleEnabled(packageName)
    }

    suspend fun setWeeklyLimit(packageName: String, value: Int) {
        apps.setWeeklyLimit(packageName, value.coerceIn(UserSettings.LIMIT_RANGE))
    }

    suspend fun getWatchedApp(appId: String): WatchedApp? = apps.getByPackage(appId)?.toDomain()

    /** The watched app opened most recently — the likeliest place a purchase just happened. */
    suspend fun lastOpenedAppId(): String? = sessions.lastOpenedAppId()

    // ---- Settings -----------------------------------------------------------------------

    suspend fun setEscalationThreshold(value: Int) = settingsStore.setEscalationThreshold(value)
    suspend fun setSmarterTracking(value: Boolean) = settingsStore.setSmarterTracking(value)
    suspend fun setOnboardingComplete(value: Boolean) = settingsStore.setOnboardingComplete(value)

    /** "Pause all monitoring today" — expires on its own at the next local midnight. */
    suspend fun pauseForToday() = settingsStore.setPausedUntil(windows.startOfNextDay(clock.now()))
    suspend fun resumeMonitoring() = settingsStore.setPausedUntil(0)

    // ---- Sessions -----------------------------------------------------------------------

    /**
     * Called every time the detected foreground app changes. Closes whatever session
     * was open, then opens (or resumes) one if [packageName] is watched and enabled,
     * and decides whether this open crosses a threshold.
     */
    suspend fun onForegroundAppChanged(packageName: String?): ForegroundResult {
        val settings = settingsStore.current()
        return db.withTransaction {
            val now = clock.now()
            val open = sessions.getAnyOpenSession()
            if (open != null) {
                if (open.appId == packageName) return@withTransaction ForegroundResult.SameSession(open.id)
                sessions.closeSession(open.id, now)
            }
            if (packageName == null) return@withTransaction ForegroundResult.NotWatched
            if (settings.isPaused(now)) return@withTransaction ForegroundResult.Paused

            val app = apps.getByPackage(packageName)
            if (app == null || !app.enabled) return@withTransaction ForegroundResult.NotWatched

            // Coming straight back (e.g. Zomato → UPI app → Zomato after paying) is the
            // same visit: resume it rather than counting a new open and re-pausing.
            val last = sessions.getLastClosedSessionForApp(packageName)
            val lastEnd = last?.endTime
            if (last != null && lastEnd != null && now - lastEnd <= RESUME_GRACE_MS) {
                sessions.reopenSession(last.id)
                return@withTransaction ForegroundResult.Resumed(last.id)
            }

            val sessionId = sessions.insert(SessionEntity(appId = packageName, startTime = now))
            val opensToday = sessions.countSince(packageName, windows.startOfDay(now))
            val warning = limitWarning(app, now)
            if (opensToday < settings.escalationThreshold && warning == null) {
                return@withTransaction ForegroundResult.Tracked(sessionId)
            }
            sessions.markOverlayShown(sessionId)
            ForegroundResult.ShowOverlay(buildDecision(app, sessionId, opensToday, warning, now, settings.escalationThreshold))
        }
    }

    /** The pause screen for [appId] as it would look right now, with no writes. */
    suspend fun previewOverlay(appId: String): OverlayDecision? {
        val settings = settingsStore.current()
        return db.withTransaction {
            val now = clock.now()
            val app = apps.getByPackage(appId) ?: return@withTransaction null
            val opensToday = sessions.countSince(appId, windows.startOfDay(now))
            buildDecision(app, null, opensToday, limitWarning(app, now), now, settings.escalationThreshold)
        }
    }

    /** Screen off / permission lost: the user is no longer in the app. */
    suspend fun closeOpenSessions() {
        db.withTransaction {
            val now = clock.now()
            sessions.getOpenSessions().forEach { sessions.closeSession(it.id, now) }
        }
    }

    /**
     * Sessions still open when monitoring (re)starts were orphaned by a process death
     * or reboot — we don't know when they really ended. Closing them "now" would make
     * them look like they just finished and wrongly attract the next payment
     * notification, so they're closed at their own start time instead.
     */
    suspend fun recoverOrphanedSessions(): Int = db.withTransaction {
        val orphans = sessions.getOpenSessions()
        // Flagged so they still count as opens but never as "no-purchase wins":
        // we don't know whether the user bought something before the process died.
        orphans.forEach { sessions.closeRecovered(it.id, it.startTime) }
        orphans.size
    }

    // ---- Purchases ----------------------------------------------------------------------

    /**
     * Manual "log a purchase". Linked to the app's current session, or its last one
     * if that ended within [MANUAL_ATTRIBUTION_MS] — the spec's "no purchase within
     * 10 minutes" window that decides whether a session counts as a win.
     */
    suspend fun logManualPurchase(appId: String, amount: Int, tag: PurchaseTag): Long {
        require(amount in 1..PaymentParser.MAX_AMOUNT) { "amount out of range: $amount" }
        val (id, timestamp) = db.withTransaction {
            val now = clock.now()
            requireNotNull(apps.getByPackage(appId)) { "unknown app: $appId" }
            val open = sessions.getAnyOpenSession()?.takeIf { it.appId == appId }
            val session = open ?: sessions.getLastClosedSessionForApp(appId)
                ?.takeIf { s -> s.endTime != null && now - s.endTime <= MANUAL_ATTRIBUTION_MS }
            val entry = PurchaseLogEntity(
                appId = appId,
                sessionId = session?.id,
                amount = amount,
                tag = tag,
                timestamp = now,
                source = PurchaseSource.MANUAL,
            )
            purchases.insert(entry) to now
        }
        // After commit, so whatever the listener schedules can always see the row.
        if (tag == PurchaseTag.IMPULSE) purchaseListener.onImpulseLogged(id, timestamp)
        return id
    }

    /** The session a just-arrived payment notification belongs to: the open one, else one that just ended. */
    suspend fun findSessionForPayment(): SessionEntity? = db.withTransaction {
        sessions.getAnyOpenSession() ?: sessions.getMostRecentlyClosedSession()
            ?.takeIf { s -> s.endTime != null && clock.now() - s.endTime <= PAYMENT_WINDOW_MS }
    }

    /** True if this session already has a purchase of this amount — the same payment, reported twice. */
    suspend fun hasRecentSimilarPurchase(sessionId: Long, amount: Int): Boolean =
        purchases.existsSimilar(sessionId, amount, clock.now() - MANUAL_ATTRIBUTION_MS)

    /**
     * From the "planned or impulse?" notification. Idempotent on [dedupeKey], so a
     * double tap or a redelivered broadcast logs once. Returns the new id, or null if
     * it was a duplicate or the app/amount is no longer valid.
     */
    suspend fun logNotificationPurchase(
        sessionId: Long,
        appId: String,
        amount: Int,
        planned: Boolean,
        dedupeKey: String,
    ): Long? {
        if (amount !in 1..PaymentParser.MAX_AMOUNT) return null
        val tag = if (planned) PurchaseTag.PLANNED else PurchaseTag.IMPULSE
        val result = db.withTransaction {
            apps.getByPackage(appId) ?: return@withTransaction null
            val now = clock.now()
            // The session may have been deleted with its app since the prompt was shown.
            val linked = sessions.getById(sessionId)?.id
            val id = purchases.insert(
                PurchaseLogEntity(
                    appId = appId,
                    sessionId = linked,
                    amount = amount,
                    tag = tag,
                    timestamp = now,
                    source = PurchaseSource.NOTIFICATION,
                    dedupeKey = dedupeKey,
                ),
            )
            if (id == -1L) null else id to now
        } ?: return null
        if (tag == PurchaseTag.IMPULSE) purchaseListener.onImpulseLogged(result.first, result.second)
        return result.first
    }

    suspend fun getPurchase(id: Long): PurchaseLogEntry? {
        val entity = purchases.getById(id) ?: return null
        return entity.toDomain(apps.getByPackage(entity.appId)?.toDomain())
    }

    suspend fun retagPurchase(id: Long, tag: PurchaseTag): Boolean = purchases.updateTag(id, tag) > 0

    /** A wrongly logged purchase would skew every total forever — let the user remove it. */
    suspend fun deletePurchase(id: Long): Boolean = purchases.delete(id) > 0

    // ---- Internals ----------------------------------------------------------------------

    private suspend fun buildDecision(
        app: WatchedAppEntity,
        sessionId: Long?,
        opensToday: Int,
        warning: String?,
        now: Long,
        threshold: Int,
    ): OverlayDecision {
        val monthStart = windows.startOfMonth(now)
        val lastImpulse = purchases.getLastImpulseForApp(app.packageName)?.let {
            LastPurchase(it.amount, windows.calendarDaysBetween(it.timestamp, now), it.tag)
        }
        val hours = sessions.startTimesForAppSince(app.packageName, monthStart).map(windows::hourOfDay)
        return OverlayDecision(
            appId = app.packageName,
            appName = app.name,
            initial = app.initial,
            colorRole = app.colorRole,
            sessionId = sessionId,
            opensToday = opensToday,
            opensThisMonth = sessions.countSince(app.packageName, monthStart),
            spentThisMonth = purchases.sumSinceForApp(app.packageName, monthStart),
            lastImpulse = lastImpulse,
            pattern = timeOfDayPattern(hours),
            limitWarning = warning,
            pauseSeconds = pauseSecondsFor(opensToday, threshold, warning != null),
        )
    }

    /** Escalate on every open once this week's spend in the app reaches its weekly limit. */
    private suspend fun limitWarning(app: WatchedAppEntity, now: Long): String? {
        val weekStart = windows.startOfWeek(now)
        val spent = purchases.sumSinceForApp(app.packageName, weekStart)
        if (spent >= app.weeklyLimit) {
            return "You're past your ₹${formatRupees(app.weeklyLimit)} weekly limit for ${app.name} — " +
                "₹${formatRupees(spent)} so far this week."
        }
        return null
    }

    /**
     * Re-runs [query] whenever the calendar period rolls over, so "today" is never stale.
     * The ticker restarts on [onClockMaybeChanged] because its delay can't be trusted
     * across deep sleep.
     */
    private fun <T> perPeriod(startOf: (Long) -> Long, nextStart: (Long) -> Long, query: (Long) -> Flow<T>): Flow<T> =
        clockEpoch.flatMapLatest {
            flow {
                while (true) {
                    val now = clock.now()
                    emit(startOf(now))
                    // Capped so a time-zone or clock change is picked up within the hour.
                    delay((nextStart(now) - now).coerceIn(MIN_TICK_MS, MAX_TICK_MS))
                }
            }
        }.distinctUntilChanged().flatMapLatest(query)

    private fun <T> perDay(query: (Long) -> Flow<T>) = perPeriod(windows::startOfDay, windows::startOfNextDay, query)
    private fun <T> perMonth(query: (Long) -> Flow<T>) = perPeriod(windows::startOfMonth, windows::startOfNextMonth, query)

    companion object {
        const val STREAK_LENGTH = 10
        const val RECENT_PURCHASES = 20
        const val DEFAULT_AVG_IMPULSE = 450
        const val DEFAULT_APP_LIMIT = 2000
        const val RESUME_GRACE_MS = 60_000L
        const val PAYMENT_WINDOW_MS = 60_000L
        const val MANUAL_ATTRIBUTION_MS = 10 * 60_000L
        const val MIN_PAUSE_SECONDS = 5
        const val MAX_PAUSE_SECONDS = 30
        private const val MIN_TICK_MS = 1_000L
        private const val MAX_TICK_MS = 60 * 60_000L
    }
}

/**
 * How long the pause screen holds before offering "let me through". Escalates the
 * more you reopen the same app today: 5 s at your threshold, +5 s per extra open,
 * +10 s when you're already past a weekly limit, never more than 30 s. Leaving is
 * always available immediately — only *continuing* waits.
 */
fun pauseSecondsFor(opensToday: Int, threshold: Int, pastLimit: Boolean): Int {
    val extraOpens = (opensToday - threshold).coerceAtLeast(0)
    val base = ImpulseRepository.MIN_PAUSE_SECONDS + extraOpens * 5 + if (pastLimit) 10 else 0
    return base.coerceIn(ImpulseRepository.MIN_PAUSE_SECONDS, ImpulseRepository.MAX_PAUSE_SECONDS)
}

private fun WatchedAppEntity.toDomain() = WatchedApp(
    id = packageName,
    name = name,
    category = category,
    initial = initial,
    colorRole = colorRole,
    weeklyLimit = weeklyLimit,
    enabled = enabled,
)

private fun WatchedApp.toEntity() = WatchedAppEntity(
    packageName = id,
    name = name,
    category = category,
    initial = initial,
    colorRole = colorRole,
    weeklyLimit = weeklyLimit,
    enabled = enabled,
)

private fun PurchaseLogEntity.toDomain(app: WatchedApp?) = PurchaseLogEntry(
    id = id,
    appId = appId,
    appName = app?.name ?: appId,
    initial = app?.initial ?: "?",
    amount = amount,
    tag = tag,
    timestamp = timestamp,
)
