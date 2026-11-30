package com.example.impulseguard

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.impulseguard.data.ImpulseRepository
import com.example.impulseguard.data.local.AppDatabase
import com.example.impulseguard.data.settings.SettingsDataStore
import com.example.impulseguard.domain.SystemClock
import com.example.impulseguard.domain.TimeWindows
import com.example.impulseguard.notifications.AndroidCheckInNotifier
import com.example.impulseguard.notifications.CheckInNotifier
import com.example.impulseguard.service.PaymentCheckInCoordinator
import com.example.impulseguard.work.MonitorWatchdogWorker
import com.example.impulseguard.work.WorkManagerRegretScheduler
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency container — one instance of each collaborator per process. */
class ImpulseGuardApplication : Application() {
    /** For work that must outlive any one component (receivers, service teardown). */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("ImpulseGuard", "background work failed", e) },
    )

    private val windows = TimeWindows()

    val notifier: CheckInNotifier by lazy { AndroidCheckInNotifier(this) }

    val repository: ImpulseRepository by lazy {
        ImpulseRepository(
            db = AppDatabase.get(this),
            settingsStore = SettingsDataStore.create(this),
            clock = SystemClock,
            windows = windows,
            purchaseListener = WorkManagerRegretScheduler(this, windows, SystemClock),
        )
    }

    override fun onCreate() {
        super.onCreate()
        // Wall-clock jumps (manual change, time-zone travel, midnight while asleep) must
        // refresh every "today" / "this month" figure immediately.
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = repository.onClockMaybeChanged()
            },
            IntentFilter().apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        runCatching { MonitorWatchdogWorker.schedule(this) }
            .onFailure { Log.w("ImpulseGuard", "watchdog not scheduled", it) }
    }

    // A single coordinator per process so its de-duplication memory is shared.
    val paymentCoordinator: PaymentCheckInCoordinator by lazy {
        PaymentCheckInCoordinator(repository, notifier, packageName, SystemClock)
    }
}
