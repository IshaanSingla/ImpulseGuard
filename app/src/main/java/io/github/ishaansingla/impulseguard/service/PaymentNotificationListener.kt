package io.github.ishaansingla.impulseguard.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.ishaansingla.impulseguard.ImpulseGuardApplication
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reads only the text of posted notifications — on-device, never stored or sent
 * anywhere — and hands it to [PaymentCheckInCoordinator]. All decisions live there.
 * The coordinator itself bails out unless the user turned on "Smarter tracking".
 */
class PaymentNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.e(TAG, "check-in failed", e) },
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val extras = notification.extras
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT)
            .mapNotNull { extras.getCharSequence(it)?.toString() }
            .distinct()
            .joinToString(" ")
        val incoming = IncomingNotification(
            sourcePackage = sbn.packageName,
            postTime = sbn.postTime,
            text = text,
            ongoing = sbn.isOngoing,
            groupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
        )
        val coordinator = (application as ImpulseGuardApplication).paymentCoordinator
        scope.launch { coordinator.onNotification(incoming) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PaymentListener"
    }
}
