package com.example.impulseguard.domain

data class ForegroundEvent(val packageName: String, val timestamp: Long)

/**
 * The app currently in front is whichever one most recently came to the
 * foreground. Ties (same millisecond) go to the later event in delivery order,
 * which is how UsageStatsManager reports them.
 */
fun latestForeground(events: List<ForegroundEvent>): String? =
    events.fold(null as ForegroundEvent?) { best, e ->
        if (best == null || e.timestamp >= best.timestamp) e else best
    }?.packageName

/**
 * How far back to query usage events on a poll. A fixed window would silently
 * drop a switch if a poll was delayed (Doze, CPU contention), so the window
 * always covers back to the previous poll plus a safety overlap.
 */
fun usageLookbackMillis(now: Long, lastPollAt: Long?, initialLookback: Long, overlap: Long): Long =
    if (lastPollAt == null) initialLookback else (now - lastPollAt + overlap).coerceAtLeast(overlap)

/**
 * Collapses the same payment reported by several sources (UPI app + bank SMS app
 * + the merchant app) into a single "planned or impulse?" prompt.
 */
class PaymentPromptDeduper(private val clock: Clock, private val windowMillis: Long) {
    private val seen = HashMap<Pair<Long, Int>, Long>()

    @Synchronized
    fun shouldPrompt(sessionId: Long, amount: Int): Boolean {
        val now = clock.now()
        seen.entries.removeAll { now - it.value > windowMillis }
        val key = sessionId to amount
        if (key in seen) return false
        seen[key] = now
        return true
    }
}
