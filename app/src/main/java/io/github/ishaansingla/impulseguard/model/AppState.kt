package io.github.ishaansingla.impulseguard.model

import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Indian digit grouping (1,00,000). Done by hand rather than via NumberFormat: the
 * JDK's DecimalFormat can't express the 3-then-2 grouping at all, and on Android
 * the result depends on the device's locale data.
 */
fun formatRupees(n: Int): String {
    val digits = abs(n.toLong()).toString()
    val sign = if (n < 0) "-" else ""
    if (digits.length <= 3) return sign + digits
    val head = digits.dropLast(3)
    val pairs = head.reversed().chunked(2).joinToString(",").reversed()
    return "$sign$pairs,${digits.takeLast(3)}"
}

fun timeAgoLabel(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val diff = (nowMillis - timestampMillis).coerceAtLeast(0)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(diff)
    val hours = TimeUnit.MILLISECONDS.toHours(diff)
    val days = TimeUnit.MILLISECONDS.toDays(diff)
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        hours < 24 -> if (hours == 1L) "1 hour ago" else "$hours hours ago"
        days == 1L -> "1 day ago"
        else -> "$days days ago"
    }
}

enum class ColorRole { ACCENT, ACCENT2 }

enum class AppCategory(val label: String) {
    FOOD_DELIVERY("Food delivery"),
    SHOPPING("Shopping"),
    OTHER("Other"),
}

enum class PurchaseTag { IMPULSE, PLANNED, REGRET }
enum class PurchaseSource { MANUAL, NOTIFICATION }
enum class Stage { LOADING, ONBOARDING, APP }
enum class Tab { HOME, STREAK, APPS, SETTINGS }

data class LastPurchase(val amount: Int, val daysAgo: Int, val tag: PurchaseTag)

data class WatchedApp(
    val id: String,
    val name: String,
    val category: AppCategory,
    val initial: String,
    val colorRole: ColorRole,
    val weeklyLimit: Int,
    val enabled: Boolean,
)

/** Real, well-known package names — matched against the actual foreground app on-device. */
object DefaultWatchedApps {
    val CATALOG = listOf(
        WatchedApp("com.application.zomato", "Zomato", AppCategory.FOOD_DELIVERY, "Z", ColorRole.ACCENT, 2000, true),
        WatchedApp("in.swiggy.android", "Swiggy", AppCategory.FOOD_DELIVERY, "S", ColorRole.ACCENT, 1500, true),
        WatchedApp("in.amazon.mShop.android.shopping", "Amazon", AppCategory.SHOPPING, "A", ColorRole.ACCENT2, 3000, true),
        WatchedApp("com.myntra.android", "Myntra", AppCategory.SHOPPING, "M", ColorRole.ACCENT2, 2000, false),
        WatchedApp("com.grofers.customerapp", "Blinkit", AppCategory.FOOD_DELIVERY, "B", ColorRole.ACCENT, 1500, true),
        WatchedApp("com.zeptoconsumerapp", "Zepto", AppCategory.FOOD_DELIVERY, "Z", ColorRole.ACCENT, 1500, true),
        WatchedApp("com.flipkart.android", "Flipkart", AppCategory.SHOPPING, "F", ColorRole.ACCENT2, 3000, false),
    )
}

data class PurchaseLogEntry(
    val id: Long,
    val appId: String,
    val appName: String,
    val initial: String,
    val amount: Int,
    val tag: PurchaseTag,
    val timestamp: Long,
) {
    val timeAgo: String get() = timeAgoLabel(timestamp)
}

data class PermissionItem(
    val id: String,
    val name: String,
    /** Tracking doesn't work reliably without it (vs. optional extras like notification access). */
    val required: Boolean = false,
    val granted: Boolean,
    val whyOpen: Boolean,
    val why: String,
)

/** Everything the pause screen shows. [sessionId] is null for an in-app preview. */
data class OverlayDecision(
    val appId: String,
    val appName: String,
    val initial: String,
    val colorRole: ColorRole,
    val sessionId: Long?,
    val opensToday: Int,
    val opensThisMonth: Int,
    val spentThisMonth: Int,
    val lastImpulse: LastPurchase?,
    val pattern: String?,
    val limitWarning: String?,
    /** Seconds before "let me through" appears; leaving never waits. */
    val pauseSeconds: Int = DEFAULT_PAUSE_SECONDS,
)

const val DEFAULT_PAUSE_SECONDS = 5

data class DayCount(val dayStart: Long, val count: Int)

fun tagLabel(tag: PurchaseTag): String = when (tag) {
    PurchaseTag.IMPULSE -> "Impulse"
    PurchaseTag.PLANNED -> "Planned"
    PurchaseTag.REGRET -> "Regret"
}

/** true = no purchase followed that open, false = a purchase followed, null = no real data yet. */
fun trailingStreak(outcomes: List<Boolean?>): Int {
    var n = 0
    for (i in outcomes.indices.reversed()) {
        if (outcomes[i] == true) n++ else break
    }
    return n
}
