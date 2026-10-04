package com.example.impulseguard

import android.app.Application
import android.util.Log
import com.example.impulseguard.data.ImpulseRepository
import com.example.impulseguard.data.local.AppDatabase
import com.example.impulseguard.data.settings.SettingsDataStore
import com.example.impulseguard.domain.SystemClock
import com.example.impulseguard.domain.TimeWindows
import com.example.impulseguard.notifications.AndroidCheckInNotifier
import com.example.impulseguard.notifications.CheckInNotifier
import com.example.impulseguard.service.PaymentCheckInCoordinator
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

    // A single coordinator per process so its de-duplication memory is shared.
    val paymentCoordinator: PaymentCheckInCoordinator by lazy {
        PaymentCheckInCoordinator(repository, notifier, packageName, SystemClock)
    }
}
