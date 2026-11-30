package io.github.ishaansingla.impulseguard.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import io.github.ishaansingla.impulseguard.ImpulseGuardApplication
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.notifications.PaymentPrompt
import io.github.ishaansingla.impulseguard.notifications.RegretPrompt
import kotlinx.coroutines.launch

/** Handles the one-tap buttons on check-in notifications; writes straight to the database. */
class PurchaseActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as ImpulseGuardApplication
        val pending = goAsync()
        app.appScope.launch {
            try {
                handle(app, intent)
            } catch (e: Exception) {
                // A bad/stale intent must never crash the process.
                Log.e(TAG, "action ${intent.action} failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(app: ImpulseGuardApplication, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        when (intent.action) {
            ACTION_LOG_PAYMENT -> {
                val appId = intent.getStringExtra(EXTRA_APP_ID) ?: return
                val dedupeKey = intent.getStringExtra(EXTRA_DEDUPE_KEY) ?: return
                app.repository.logNotificationPurchase(
                    sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L),
                    appId = appId,
                    amount = intent.getIntExtra(EXTRA_AMOUNT, 0),
                    planned = intent.getBooleanExtra(EXTRA_CHOICE, false),
                    dedupeKey = dedupeKey,
                )
            }
            ACTION_RETAG -> {
                val purchaseId = intent.getLongExtra(EXTRA_PURCHASE_ID, -1L)
                if (purchaseId >= 0 && intent.getBooleanExtra(EXTRA_CHOICE, false)) {
                    app.repository.retagPurchase(purchaseId, PurchaseTag.REGRET)
                }
            }
            else -> return
        }
        app.notifier.cancel(notificationId)
    }

    companion object {
        private const val TAG = "PurchaseAction"
        const val ACTION_LOG_PAYMENT = "io.github.ishaansingla.impulseguard.action.LOG_PAYMENT"
        const val ACTION_RETAG = "io.github.ishaansingla.impulseguard.action.RETAG"
        private const val EXTRA_NOTIFICATION_ID = "notification_id"
        private const val EXTRA_SESSION_ID = "session_id"
        private const val EXTRA_APP_ID = "app_id"
        private const val EXTRA_AMOUNT = "amount"
        private const val EXTRA_DEDUPE_KEY = "dedupe_key"
        private const val EXTRA_PURCHASE_ID = "purchase_id"
        private const val EXTRA_CHOICE = "choice"

        fun logPaymentIntent(context: Context, prompt: PaymentPrompt, planned: Boolean): Intent =
            Intent(context, PurchaseActionReceiver::class.java).apply {
                action = ACTION_LOG_PAYMENT
                data = Uri.parse("impulseguard://checkin/pay/${Uri.encode(prompt.dedupeKey)}/$planned")
                putExtra(EXTRA_NOTIFICATION_ID, prompt.notificationId)
                putExtra(EXTRA_SESSION_ID, prompt.sessionId)
                putExtra(EXTRA_APP_ID, prompt.appId)
                putExtra(EXTRA_AMOUNT, prompt.amount)
                putExtra(EXTRA_DEDUPE_KEY, prompt.dedupeKey)
                putExtra(EXTRA_CHOICE, planned)
            }

        fun retagIntent(context: Context, prompt: RegretPrompt, regret: Boolean): Intent =
            Intent(context, PurchaseActionReceiver::class.java).apply {
                action = ACTION_RETAG
                data = Uri.parse("impulseguard://checkin/regret/${prompt.purchaseId}/$regret")
                putExtra(EXTRA_NOTIFICATION_ID, prompt.notificationId)
                putExtra(EXTRA_PURCHASE_ID, prompt.purchaseId)
                putExtra(EXTRA_CHOICE, regret)
            }
    }
}
