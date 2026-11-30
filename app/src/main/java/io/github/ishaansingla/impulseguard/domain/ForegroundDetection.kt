package io.github.ishaansingla.impulseguard.domain

enum class UsageKind {
    /** An activity came to the front (ACTIVITY_RESUMED / MOVE_TO_FOREGROUND). */
    RESUMED,

    /** An activity left the front (ACTIVITY_PAUSED / ACTIVITY_STOPPED). */
    PAUSED,

    /** Screen went non-interactive or the keyguard came up — no app is in front any more. */
    SCREEN_LOCKED,
}

data class ForegroundEvent(
    val packageName: String,
    val timestamp: Long,
    val kind: UsageKind = UsageKind.RESUMED,
    val className: String? = null,
)

/**
 * The app currently in front is whichever one most recently came to the
 * foreground. Ties (same millisecond) go to the later event in delivery order,
 * which is how UsageStatsManager reports them.
 */
fun latestForeground(events: List<ForegroundEvent>): String? =
    events.filter { it.kind == UsageKind.RESUMED }.fold(null as ForegroundEvent?) { best, e ->
        if (best == null || e.timestamp >= best.timestamp) e else best
    }?.packageName

/**
 * Replays usage events (in delivery order) on top of [previous], the app we last
 * believed was in front, and returns what's in front now — or null if the front
 * app left and nothing else came up (lock screen, an OEM recents screen that
 * reports no event, the app being swiped away).
 *
 * Looking only at "latest resumed" can't see an app *leaving*, which is what made
 * every unlock look like a fresh open of whatever app was used before locking.
 *
 * Resumed activity classes are tracked per front package, so an in-app hop
 * (A paused → B resumed, or the rarer B resumed → A paused) isn't mistaken for
 * leaving. When we don't know which activities are resumed (state carried over
 * from an earlier poll), any pause of the front package counts as leaving; the
 * next RESUMED restores it.
 */
fun resolveForeground(previous: String?, events: List<ForegroundEvent>): String? {
    var front = previous
    // null = unknown (carried over from a previous poll).
    var resumedClasses: MutableSet<String>? = null
    for (e in events) {
        when (e.kind) {
            UsageKind.RESUMED -> {
                if (e.packageName != front || resumedClasses == null) {
                    front = e.packageName
                    resumedClasses = mutableSetOf()
                }
                val cls = e.className
                if (cls != null) resumedClasses?.add(cls)
            }
            UsageKind.PAUSED -> {
                if (e.packageName != front) continue
                val classes = resumedClasses
                if (classes == null || e.className == null) {
                    front = null
                    resumedClasses = null
                } else {
                    classes.remove(e.className)
                    if (classes.isEmpty()) {
                        front = null
                        resumedClasses = null
                    }
                }
            }
            UsageKind.SCREEN_LOCKED -> {
                front = null
                resumedClasses = null
            }
        }
    }
    return front
}

/**
 * How far back to query usage events on a poll. A fixed window would silently
 * drop a switch if a poll was delayed (Doze, CPU contention), so the window
 * always covers back to the previous poll plus a safety overlap — but never more
 * than [initialLookback], so a phone left off for days doesn't replay days of events.
 */
fun usageLookbackMillis(now: Long, lastPollAt: Long?, initialLookback: Long, overlap: Long): Long =
    if (lastPollAt == null) {
        initialLookback
    } else {
        (now - lastPollAt + overlap).coerceIn(overlap, maxOf(overlap, initialLookback))
    }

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
