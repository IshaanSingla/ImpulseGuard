package com.example.impulseguard.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.example.impulseguard.ImpulseGuardApplication
import com.example.impulseguard.MainActivity
import com.example.impulseguard.R
import com.example.impulseguard.data.ForegroundResult
import com.example.impulseguard.domain.ForegroundEvent
import com.example.impulseguard.domain.latestForeground
import com.example.impulseguard.domain.usageLookbackMillis
import com.example.impulseguard.model.trailingStreak
import com.example.impulseguard.permissions.PermissionsHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Foreground service that polls [UsageStatsManager] every [POLL_INTERVAL_MS] — only
 * while the screen is on — to notice when a watched app comes to the front. All
 * decisions live in the repository; this class only detects and displays.
 */
class AppMonitorService : LifecycleService() {

    private val app by lazy { application as ImpulseGuardApplication }
    private val repository by lazy { app.repository }

    // Polls and screen-off handling both touch the fields below and the open session;
    // the lock keeps a poll that's mid-flight from reopening what screen-off just closed.
    private val stateLock = Mutex()
    private var currentForeground: String? = null
    private var lastPollAt: Long? = null
    private var pollingJob: Job? = null
    private var screenReceiver: ScreenStateReceiver? = null

    override fun onCreate() {
        super.onCreate()
        promoteToForeground()

        screenReceiver = ScreenStateReceiver(onScreenOn = ::startPolling, onScreenOff = ::onScreenOff).also {
            ContextCompat.registerReceiver(
                this,
                it,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }

        lifecycleScope.launch(Dispatchers.Default) {
            // Before the first poll, so recovery can't close a session that poll just opened.
            stateLock.withLock { repository.recoverOrphanedSessions() }
            val interactive = getSystemService(PowerManager::class.java).isInteractive
            if (interactive) withContext(Dispatchers.Main) { startPolling() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // Every startForegroundService() call must be answered with startForeground(),
        // even when the service is already running.
        promoteToForeground()
        if (!PermissionsHelper.hasUsageAccess(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = lifecycleScope.launch(Dispatchers.Default) {
            while (isActive) {
                try {
                    pollOnce()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // One bad poll (e.g. a transient DB error) must not kill monitoring.
                    Log.e(TAG, "poll failed", e)
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun onScreenOff() {
        pollingJob?.cancel()
        pollingJob = null
        lifecycleScope.launch(Dispatchers.Default) {
            stateLock.withLock {
                // The phone went down — whatever session was open has ended.
                repository.closeOpenSessions()
                currentForeground = null
                lastPollAt = null
            }
            withContext(Dispatchers.Main) { OverlayController.dismiss() }
        }
    }

    private suspend fun pollOnce() = stateLock.withLock {
        if (!PermissionsHelper.hasUsageAccess(this)) {
            repository.closeOpenSessions()
            withContext(Dispatchers.Main) {
                OverlayController.dismiss()
                stopSelf()
            }
            return@withLock
        }

        val now = System.currentTimeMillis()
        val detected = detectForeground(now)
        lastPollAt = now
        if (detected == null || detected == currentForeground) return@withLock
        currentForeground = detected

        // The pause screen is about one app — leaving that app takes it down.
        withContext(Dispatchers.Main) {
            val showingFor = OverlayController.showingFor
            if (showingFor != null && showingFor != detected) OverlayController.dismiss()
        }

        val result = repository.onForegroundAppChanged(detected)
        if (result is ForegroundResult.ShowOverlay && PermissionsHelper.hasOverlayPermission(this)) {
            val streak = trailingStreak(repository.streakOutcomes.first())
            withContext(Dispatchers.Main) { OverlayController.show(applicationContext, result.decision, streak) }
        }
    }

    private fun detectForeground(now: Long): String? {
        val usm = getSystemService(UsageStatsManager::class.java)
        val lookback = usageLookbackMillis(now, lastPollAt, INITIAL_LOOKBACK_MS, LOOKBACK_OVERLAP_MS)
        val events = usm.queryEvents(now - lookback, now) ?: return null
        val found = ArrayList<ForegroundEvent>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            // ACTIVITY_RESUMED (API 29+) has the same value as the older MOVE_TO_FOREGROUND.
            @Suppress("DEPRECATION")
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                found += ForegroundEvent(event.packageName, event.timeStamp)
            }
        }
        return latestForeground(found)
    }

    private fun promoteToForeground() {
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Monitoring", NotificationManager.IMPORTANCE_MIN)
                .apply { description = "ImpulseGuard is watching for your watched apps" },
        )
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ImpulseGuard is watching")
            .setContentText("Only which app is open — never what's on screen")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    override fun onDestroy() {
        pollingJob?.cancel()
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        OverlayController.dismiss()
        // lifecycleScope is cancelled with the service, so finish up on the app scope.
        app.appScope.launch { repository.closeOpenSessions() }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AppMonitorService"
        private const val CHANNEL_ID = "monitoring"
        private const val NOTIFICATION_ID = 1001
        private const val POLL_INTERVAL_MS = 2_500L
        private const val INITIAL_LOOKBACK_MS = 60 * 60_000L
        private const val LOOKBACK_OVERLAP_MS = 10_000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, AppMonitorService::class.java))
        }
    }
}
