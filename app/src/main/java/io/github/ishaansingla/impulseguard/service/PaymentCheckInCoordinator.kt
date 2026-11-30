package io.github.ishaansingla.impulseguard.service

import io.github.ishaansingla.impulseguard.data.ImpulseRepository
import io.github.ishaansingla.impulseguard.domain.Clock
import io.github.ishaansingla.impulseguard.domain.PaymentParser
import io.github.ishaansingla.impulseguard.domain.PaymentPromptDeduper
import io.github.ishaansingla.impulseguard.notifications.CheckInNotifier
import io.github.ishaansingla.impulseguard.notifications.PaymentPrompt
import io.github.ishaansingla.impulseguard.notifications.notificationIdFor
import kotlinx.coroutines.flow.first

data class IncomingNotification(
    val sourcePackage: String,
    val postTime: Long,
    val text: String,
    val ongoing: Boolean,
    val groupSummary: Boolean,
)

enum class CheckInOutcome {
    IGNORED, NOT_A_PAYMENT, TRACKING_OFF, PAUSED, NO_SESSION, APP_GONE, DUPLICATE, PROMPTED,
}

/**
 * Turns a posted notification into (at most one) "planned or impulse?" prompt.
 * Kept free of Android framework types so every branch is unit-testable.
 */
class PaymentCheckInCoordinator(
    private val repository: ImpulseRepository,
    private val notifier: CheckInNotifier,
    private val ownPackage: String,
    private val clock: Clock,
    private val deduper: PaymentPromptDeduper = PaymentPromptDeduper(clock, ImpulseRepository.MANUAL_ATTRIBUTION_MS),
) {
    suspend fun onNotification(n: IncomingNotification): CheckInOutcome {
        // Group summaries repeat their children's text; ongoing ones are "in progress".
        if (n.sourcePackage == ownPackage || n.ongoing || n.groupSummary) return CheckInOutcome.IGNORED
        val amount = PaymentParser.parse(n.text) ?: return CheckInOutcome.NOT_A_PAYMENT

        val settings = repository.settings.first()
        if (!settings.smarterTracking) return CheckInOutcome.TRACKING_OFF
        if (settings.isPaused(clock.now())) return CheckInOutcome.PAUSED

        val session = repository.findSessionForPayment() ?: return CheckInOutcome.NO_SESSION
        val app = repository.getWatchedApp(session.appId) ?: return CheckInOutcome.APP_GONE

        // Already logged (e.g. manually), or another app already reported this payment.
        if (repository.hasRecentSimilarPurchase(session.id, amount)) return CheckInOutcome.DUPLICATE
        if (!deduper.shouldPrompt(session.id, amount)) return CheckInOutcome.DUPLICATE

        val dedupeKey = "pay:${session.id}:$amount:${n.postTime}"
        notifier.showPaymentPrompt(
            PaymentPrompt(
                notificationId = notificationIdFor(dedupeKey),
                sessionId = session.id,
                appId = app.id,
                appName = app.name,
                amount = amount,
                dedupeKey = dedupeKey,
            ),
        )
        return CheckInOutcome.PROMPTED
    }
}
