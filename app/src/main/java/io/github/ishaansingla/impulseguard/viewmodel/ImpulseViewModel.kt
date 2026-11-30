package io.github.ishaansingla.impulseguard.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.ishaansingla.impulseguard.ImpulseGuardApplication
import io.github.ishaansingla.impulseguard.data.settings.UserSettings
import io.github.ishaansingla.impulseguard.domain.AmountInput
import io.github.ishaansingla.impulseguard.domain.parseAmountInput
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.DayCount
import io.github.ishaansingla.impulseguard.model.PermissionItem
import io.github.ishaansingla.impulseguard.model.PurchaseLogEntry
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.Stage
import io.github.ishaansingla.impulseguard.model.Tab
import io.github.ishaansingla.impulseguard.model.WatchedApp
import io.github.ishaansingla.impulseguard.model.formatRupees
import io.github.ishaansingla.impulseguard.model.trailingStreak
import io.github.ishaansingla.impulseguard.permissions.PermissionsHelper
import io.github.ishaansingla.impulseguard.service.AppMonitorService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

data class LogSheetState(
    val appId: String?,
    val amountText: String = "",
    val tag: PurchaseTag = PurchaseTag.IMPULSE,
    val error: String? = null,
    val submitting: Boolean = false,
)

/**
 * UI state is derived only from repository flows — there are no optimistic local
 * copies that a stale emission could overwrite. Writes go to the repository and
 * come back through the same flows.
 */
class ImpulseViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = (application as ImpulseGuardApplication).repository

    var stage by mutableStateOf(Stage.LOADING)
        private set
    var onboardStep by mutableIntStateOf(0)
        private set
    var tab by mutableStateOf(Tab.HOME)

    var settings by mutableStateOf(UserSettings())
        private set
    var watchedApps by mutableStateOf<List<WatchedApp>>(emptyList())
        private set
    var installedPackages by mutableStateOf<Set<String>>(emptySet())
        private set
    var opensToday by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var purchaseLog by mutableStateOf<List<PurchaseLogEntry>>(emptyList())
        private set
    var last10 by mutableStateOf<List<Boolean?>>(List(10) { null })
        private set
    var opensThisMonth by mutableIntStateOf(0)
        private set
    var spentThisMonth by mutableIntStateOf(0)
        private set
    var savedThisMonth by mutableIntStateOf(0)
        private set
    var last7Days by mutableStateOf<List<DayCount>>(emptyList())
        private set
    var permissions by mutableStateOf(buildPermissionItems(application, emptyMap()))
        private set

    var reinforceMsg by mutableStateOf<String?>(null)
        private set
    var logSheet by mutableStateOf<LogSheetState?>(null)
        private set
    /** The logged purchase the user tapped to retag or delete, if any. */
    var editingPurchase by mutableStateOf<PurchaseLogEntry?>(null)
        private set
    private var messageJob: Job? = null

    // Ticks once a minute so "paused for today" lifts at midnight without a write, and
    // "x min ago" labels stay current. Also refreshed on every resume: the ticker's
    // delay stops during deep sleep, so it alone can be days behind.
    var now by mutableLongStateOf(System.currentTimeMillis())
        private set

    val streakCurrentRun: Int get() = trailingStreak(last10)
    val isPaused: Boolean get() = settings.isPaused(now)

    /** Required grants that are missing — without them tracking silently does nothing. */
    val setupIssues: List<PermissionItem>
        get() = permissions.filter { it.required && !it.granted }

    init {
        launchSafely { repo.seedDefaultAppsOnce() }
        collect(repo.watchedApps) {
            watchedApps = it
            refreshInstalled()
        }
        collect(repo.opensTodayByApp()) { opensToday = it }
        collect(repo.recentPurchases) { purchaseLog = it }
        collect(repo.streakOutcomes) { last10 = it }
        collect(repo.opensThisMonth()) { opensThisMonth = it }
        collect(repo.spentThisMonth()) { spentThisMonth = it }
        collect(repo.savedThisMonth()) { savedThisMonth = it }
        collect(repo.opensLast7Days()) { last7Days = it }
        collect(repo.settings) {
            settings = it
            if (stage == Stage.LOADING) stage = if (it.onboardingComplete) Stage.APP else Stage.ONBOARDING
        }
        viewModelScope.launch {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000)
            }
        }
    }

    // ---- Permissions & onboarding ----------------------------------------------------------

    /** Grants happen in system Settings; called whenever the app returns to the foreground. */
    fun refreshPermissions() {
        now = System.currentTimeMillis()
        repo.onClockMaybeChanged()
        val whyOpen = permissions.associate { it.id to it.whyOpen }
        permissions = buildPermissionItems(getApplication(), whyOpen)
        refreshInstalled()
        if (stage == Stage.APP && PermissionsHelper.hasUsageAccess(getApplication())) {
            // Can throw if the system refuses a foreground-service start; monitoring
            // simply retries on the next resume.
            runCatching { AppMonitorService.start(getApplication()) }
                .onFailure { Log.w(TAG, "monitoring service not started", it) }
        }
    }

    fun advanceOnboarding() {
        if (onboardStep < ONBOARDING_LAST_STEP) onboardStep += 1
    }

    fun completeOnboarding() {
        stage = Stage.APP
        launchSafely { repo.setOnboardingComplete(true) }
        refreshPermissions()
    }

    fun onboardSkip() {
        if (onboardStep < ONBOARDING_LAST_STEP) onboardStep += 1 else completeOnboarding()
    }

    fun togglePermissionWhy(id: String) {
        permissions = permissions.map { if (it.id == id) it.copy(whyOpen = !it.whyOpen) else it }
    }

    // ---- Messages --------------------------------------------------------------------------

    /** Shows a short confirmation banner that clears itself, so stale messages never pile up. */
    private fun showMessage(text: String) {
        messageJob?.cancel()
        reinforceMsg = text
        messageJob = viewModelScope.launch {
            delay(MESSAGE_MILLIS)
            reinforceMsg = null
        }
    }

    fun dismissMessage() {
        messageJob?.cancel()
        reinforceMsg = null
    }

    // ---- Editing logged purchases ------------------------------------------------------------

    fun openPurchase(entry: PurchaseLogEntry) {
        editingPurchase = entry
    }

    fun closePurchase() {
        editingPurchase = null
    }

    fun retagPurchase(id: Long, tag: PurchaseTag) = launchSafely {
        editingPurchase = null
        repo.retagPurchase(id, tag)
    }

    fun deletePurchase(id: Long) = launchSafely {
        editingPurchase = null
        if (repo.deletePurchase(id)) showMessage("Purchase deleted.")
    }

    // ---- Manual purchase logging -----------------------------------------------------------

    fun openLogSheet(appId: String? = null) = launchSafely {
        // Default to the app you were most likely just buying in, not whatever sorts first.
        val recent = repo.lastOpenedAppId()?.takeIf { id -> watchedApps.any { it.id == id } }
        val default = appId ?: recent ?: watchedApps.firstOrNull { it.enabled }?.id ?: watchedApps.firstOrNull()?.id
        logSheet = LogSheetState(appId = default)
    }

    fun closeLogSheet() {
        if (logSheet?.submitting != true) logSheet = null
    }

    fun updateLogSheet(transform: (LogSheetState) -> LogSheetState) {
        logSheet = logSheet?.let { transform(it).copy(error = null) }
    }

    fun submitLog() {
        val sheet = logSheet ?: return
        if (sheet.submitting) return // a second tap while the first write is in flight
        val appId = sheet.appId ?: return run { logSheet = sheet.copy(error = "Pick which app it was for.") }
        val amount = when (val input = parseAmountInput(sheet.amountText)) {
            is AmountInput.Valid -> input.rupees
            AmountInput.Empty -> return run { logSheet = sheet.copy(error = "Enter an amount.") }
            AmountInput.TooLarge -> return run { logSheet = sheet.copy(error = "That's more than ₹10,00,000 — check the amount.") }
            AmountInput.Invalid -> return run { logSheet = sheet.copy(error = "Enter a whole number of rupees.") }
        }
        logSheet = sheet.copy(submitting = true)
        launchSafely(onError = { logSheet = sheet.copy(submitting = false, error = "Couldn't save — try again.") }) {
            repo.logManualPurchase(appId, amount, sheet.tag)
            logSheet = null
            tab = Tab.HOME
            showMessage(
                if (sheet.tag == PurchaseTag.PLANNED) {
                    "Logged ₹${formatRupees(amount)} as planned."
                } else {
                    "Logged ₹${formatRupees(amount)}. Noticing is the whole point."
                },
            )
        }
    }

    // ---- Watched apps ----------------------------------------------------------------------

    fun toggleAppEnabled(appId: String) = launchSafely { repo.toggleAppEnabled(appId) }

    fun addWatchedApp(packageName: String, name: String, category: AppCategory) = launchSafely {
        if (!repo.addWatchedApp(packageName, name, category)) showMessage("$name is already being watched.")
    }

    fun removeWatchedApp(appId: String) = launchSafely { repo.removeWatchedApp(appId) }

    fun setWeeklyLimit(appId: String, value: Int) = launchSafely { repo.setWeeklyLimit(appId, value) }

    // ---- Settings (sliders commit on release, not per pixel) -------------------------------

    fun setEscalationThreshold(value: Int) = launchSafely { repo.setEscalationThreshold(value) }
    fun setSmarterTracking(enabled: Boolean) = launchSafely { repo.setSmarterTracking(enabled) }

    fun togglePause() = launchSafely {
        if (isPaused) repo.resumeMonitoring() else repo.pauseForToday()
        now = System.currentTimeMillis()
    }

    // ---- Internals -------------------------------------------------------------------------

    private fun refreshInstalled() {
        val pm = getApplication<Application>().packageManager
        installedPackages = watchedApps.map { it.id }.filter { pm.getLaunchIntentForPackage(it) != null }.toSet()
    }

    private fun <T> collect(flow: Flow<T>, onEach: (T) -> Unit) = launchSafely { flow.collect { onEach(it) } }

    /** No write from the UI may crash the app; failures surface as a message instead. */
    private fun launchSafely(onError: () -> Unit = {}, block: suspend () -> Unit): Job =
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "operation failed", e)
                showMessage("Something went wrong — please try again.")
                onError()
            }
        }

    private companion object {
        const val TAG = "ImpulseViewModel"
        const val ONBOARDING_LAST_STEP = 3
        const val MESSAGE_MILLIS = 5_000L
    }
}

private fun buildPermissionItems(context: Context, whyOpenById: Map<String, Boolean>): List<PermissionItem> = listOf(
    PermissionItem(
        id = "usage",
        name = "App usage access",
        required = true,
        granted = PermissionsHelper.hasUsageAccess(context),
        whyOpen = whyOpenById["usage"] ?: false,
        why = "Lets ImpulseGuard notice when you open a watched app — nothing else is read.",
    ),
    PermissionItem(
        id = "overlay",
        name = "Display over other apps",
        required = true,
        granted = PermissionsHelper.hasOverlayPermission(context),
        whyOpen = whyOpenById["overlay"] ?: false,
        why = "Needed to show the pause screen on top of the app you just opened. Always dismissible in one tap.",
    ),
    PermissionItem(
        id = "notif",
        name = "Notification access (optional)",
        granted = PermissionsHelper.hasNotificationListenerAccess(context),
        whyOpen = whyOpenById["notif"] ?: false,
        why = "Reads payment-confirmation notifications only, on-device, to auto-log purchases instead of asking you every time.",
    ),
    PermissionItem(
        id = "battery",
        name = "Unrestricted battery",
        required = true,
        granted = PermissionsHelper.isIgnoringBatteryOptimizations(context),
        whyOpen = whyOpenById["battery"] ?: false,
        why = "Battery saver and phone-maker cleaners kill background watchers. Without this, tracking can silently stop and your numbers go wrong.",
    ),
)
