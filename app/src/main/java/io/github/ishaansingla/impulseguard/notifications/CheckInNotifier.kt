package io.github.ishaansingla.impulseguard.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.ishaansingla.impulseguard.R
import io.github.ishaansingla.impulseguard.model.formatRupees
import io.github.ishaansingla.impulseguard.service.PurchaseActionReceiver

data class PaymentPrompt(
    val notificationId: Int,
    val sessionId: Long,
    val appId: String,
    val appName: String,
    val amount: Int,
    val dedupeKey: String,
)

data class RegretPrompt(
    val notificationId: Int,
    val purchaseId: Long,
    val appName: String,
    val amount: Int,
)

/** Everything that posts or clears a check-in notification — faked in tests. */
interface CheckInNotifier {
    fun showPaymentPrompt(prompt: PaymentPrompt)
    fun showRegretPrompt(prompt: RegretPrompt)
    fun cancel(notificationId: Int)
}

/**
 * Stable per-key ids, kept clear of the monitoring service's fixed id so a prompt
 * can never replace (or be cancelled as) the foreground-service notification.
 */
fun notificationIdFor(key: String): Int = (key.hashCode() and 0x3FFFFFFF) + FIRST_CHECK_IN_ID

private const val FIRST_CHECK_IN_ID = 10_000

class AndroidCheckInNotifier(private val context: Context) : CheckInNotifier {
    private val manager = NotificationManagerCompat.from(context)

    override fun showPaymentPrompt(prompt: PaymentPrompt) {
        ensureChannel()
        val planned = PurchaseActionReceiver.logPaymentIntent(context, prompt, planned = true)
        val impulse = PurchaseActionReceiver.logPaymentIntent(context, prompt, planned = false)
        notify(
            prompt.notificationId,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_guard)
                .setContentTitle("₹${formatRupees(prompt.amount)} at ${prompt.appName} — planned or impulse?")
                .setContentText("Payment caught right after your ${prompt.appName} session. One tap to log it.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .addAction(0, "Planned", broadcast(planned))
                .addAction(0, "Impulse", broadcast(impulse)),
        )
    }

    override fun showRegretPrompt(prompt: RegretPrompt) {
        ensureChannel()
        val regret = PurchaseActionReceiver.retagIntent(context, prompt, regret = true)
        val fine = PurchaseActionReceiver.retagIntent(context, prompt, regret = false)
        notify(
            prompt.notificationId,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_guard)
                .setContentTitle("Yesterday's ₹${formatRupees(prompt.amount)} at ${prompt.appName}")
                .setContentText("Still glad you bought it, or do you regret it?")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .addAction(0, "I regret it", broadcast(regret))
                .addAction(0, "Worth it", broadcast(fine)),
        )
    }

    override fun cancel(notificationId: Int) = manager.cancel(notificationId)

    // Each intent carries a unique data URI, so PendingIntents never collide —
    // extras alone don't distinguish them, and FLAG_UPDATE_CURRENT would let one
    // prompt's buttons silently overwrite another's.
    private fun broadcast(intent: Intent): PendingIntent =
        PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun notify(id: Int, builder: NotificationCompat.Builder) {
        // Without POST_NOTIFICATIONS (Android 13+) there's nothing to show; logging
        // then falls back to the in-app "Log a purchase" button.
        if (!manager.areNotificationsEnabled()) return
        try {
            manager.notify(id, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call.
        }
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Purchase check-ins", NotificationManager.IMPORTANCE_HIGH)
            .apply { description = "One-tap \"planned or impulse?\" and next-day check-ins" }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "purchase_checkin"
    }
}
