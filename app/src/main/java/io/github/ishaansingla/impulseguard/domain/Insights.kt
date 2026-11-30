package io.github.ishaansingla.impulseguard.domain

/** Result of validating what the user typed into an amount field. */
sealed interface AmountInput {
    data class Valid(val rupees: Int) : AmountInput
    data object Empty : AmountInput
    data object TooLarge : AmountInput
    data object Invalid : AmountInput
}

fun parseAmountInput(text: String): AmountInput {
    val cleaned = text.trim().replace(",", "")
    if (cleaned.isEmpty()) return AmountInput.Empty
    if (!cleaned.all { it.isDigit() }) return AmountInput.Invalid
    // Anything longer than 7 digits is over the cap — checked before parsing to avoid overflow.
    if (cleaned.trimStart('0').length > 7) return AmountInput.TooLarge
    val value = cleaned.toInt()
    return when {
        value <= 0 -> AmountInput.Invalid
        value > PaymentParser.MAX_AMOUNT -> AmountInput.TooLarge
        else -> AmountInput.Valid(value)
    }
}

/**
 * "₹6,200 this month, 14 times, mostly after 10pm" — the spec's example of a
 * number specific enough to interrupt autopilot. Returns null unless one part of
 * the day clearly dominates (≥ half of at least [MIN_SAMPLES] opens).
 */
fun timeOfDayPattern(hours: List<Int>): String? {
    if (hours.size < MIN_SAMPLES) return null
    val byBucket = hours.groupingBy { bucketOf(it) }.eachCount()
    val (bucket, count) = byBucket.maxBy { it.value }
    if (count * 2 < hours.size) return null
    return bucket.label
}

private const val MIN_SAMPLES = 4

private enum class DayPart(val label: String) {
    MORNING("mostly in the morning"),
    AFTERNOON("mostly in the afternoon"),
    EVENING("mostly in the evening"),
    LATE_NIGHT("mostly after 10pm"),
}

private fun bucketOf(hour: Int): DayPart = when (hour) {
    in 5..11 -> DayPart.MORNING
    in 12..16 -> DayPart.AFTERNOON
    in 17..21 -> DayPart.EVENING
    else -> DayPart.LATE_NIGHT
}

/** "today" / "yesterday" / "3 days ago" by calendar day, not 24h buckets. */
fun daysAgoLabel(days: Int): String = when {
    days <= 0 -> "today"
    days == 1 -> "yesterday"
    else -> "$days days ago"
}
