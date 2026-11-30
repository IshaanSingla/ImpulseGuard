package io.github.ishaansingla.impulseguard.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.ishaansingla.impulseguard.ImpulseGuardApplication
import io.github.ishaansingla.impulseguard.permissions.PermissionsHelper
import io.github.ishaansingla.impulseguard.service.AppMonitorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Brings the monitoring service back after battery savers / OEM task killers stop it.
 * START_STICKY alone isn't honoured on many Indian-market ROMs (MIUI, ColorOS,
 * FuntouchOS, OneUI with "deep sleeping apps"), and without this the tracker would
 * silently stay dead until the user happened to open ImpulseGuard.
 *
 * Starting a foreground service from the background is only allowed on Android 12+
 * when the app is exempt from battery optimisation — hence the "Unrestricted
 * battery" permission row. Without it the start just fails quietly and we retry.
 */
class MonitorWatchdogWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as ImpulseGuardApplication
        if (!app.repository.settings.first().onboardingComplete) return Result.success()
        if (!PermissionsHelper.hasUsageAccess(app)) return Result.success()
        runCatching { AppMonitorService.start(app) }
            .onFailure { Log.w(TAG, "could not restart monitoring", it) }
        // Clock may have jumped while we were asleep.
        app.repository.onClockMaybeChanged()
        return Result.success()
    }

    companion object {
        private const val TAG = "MonitorWatchdog"
        private const val NAME = "monitor-watchdog"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MonitorWatchdogWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
