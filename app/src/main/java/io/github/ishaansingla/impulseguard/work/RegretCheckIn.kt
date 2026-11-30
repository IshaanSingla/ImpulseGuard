package io.github.ishaansingla.impulseguard.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.ishaansingla.impulseguard.ImpulseGuardApplication
import io.github.ishaansingla.impulseguard.data.ImpulseRepository
import io.github.ishaansingla.impulseguard.data.PurchaseListener
import io.github.ishaansingla.impulseguard.domain.Clock
import io.github.ishaansingla.impulseguard.domain.TimeWindows
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.notifications.CheckInNotifier
import io.github.ishaansingla.impulseguard.notifications.RegretPrompt
import io.github.ishaansingla.impulseguard.notifications.notificationIdFor
import java.util.concurrent.TimeUnit

/** Spec tag "regret-next-day": the day after an impulse buy, ask whether it was worth it. */
object RegretCheckIn {
    enum class Outcome { MISSING, ALREADY_RETAGGED, PROMPTED }

    suspend fun run(repository: ImpulseRepository, notifier: CheckInNotifier, purchaseId: Long): Outcome {
        val purchase = repository.getPurchase(purchaseId) ?: return Outcome.MISSING // app removed since
        if (purchase.tag != PurchaseTag.IMPULSE) return Outcome.ALREADY_RETAGGED
        notifier.showRegretPrompt(
            RegretPrompt(
                notificationId = notificationIdFor("regret:$purchaseId"),
                purchaseId = purchaseId,
                appName = purchase.appName,
                amount = purchase.amount,
            ),
        )
        return Outcome.PROMPTED
    }
}

class RegretCheckInWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val purchaseId = inputData.getLong(KEY_PURCHASE_ID, -1L)
        if (purchaseId < 0) return Result.failure()
        val app = applicationContext as ImpulseGuardApplication
        RegretCheckIn.run(app.repository, app.notifier, purchaseId)
        return Result.success()
    }

    companion object {
        const val KEY_PURCHASE_ID = "purchase_id"
        fun uniqueName(purchaseId: Long) = "regret-$purchaseId"
    }
}

class WorkManagerRegretScheduler(
    private val context: Context,
    private val windows: TimeWindows,
    private val clock: Clock,
) : PurchaseListener {
    override fun onImpulseLogged(purchaseId: Long, timestamp: Long) {
        val delay = (windows.regretCheckInTime(timestamp) - clock.now()).coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<RegretCheckInWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(RegretCheckInWorker.KEY_PURCHASE_ID to purchaseId))
            .build()
        // KEEP: a redelivered log for the same purchase must not schedule a second check-in.
        WorkManager.getInstance(context)
            .enqueueUniqueWork(RegretCheckInWorker.uniqueName(purchaseId), ExistingWorkPolicy.KEEP, request)
    }
}
