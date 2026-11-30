package io.github.ishaansingla.impulseguard.domain

import kotlin.math.roundToInt

/**
 * Decides whether a notification's text is an outgoing payment confirmation and,
 * if so, extracts the amount in whole rupees. Deliberately conservative: a missed
 * payment just falls back to manual logging, but a false positive nags the user.
 */
object PaymentParser {
    const val MAX_AMOUNT = 10_00_000

    // Matched on word boundaries: plain substrings would read "Produce Mart" as
    // "due" or "present" as "sent".
    private val POSITIVE = words(
        "paid", "debited", "sent", "spent", "payment successful", "successfully paid",
        "payment of", "purchase", "transaction successful",
    )

    // Money coming in, not-yet-happened payments, failures and OTPs are never purchases.
    private val NEGATIVE = words(
        "received", "credited", "refund", "refunded", "cashback", "sent you", "otp",
        "one time password", "request", "requested", "due", "reminder", "failed", "declined",
        "unsuccessful", "reversed", "will be debited", "scheduled", "pending",
        // Marketing: quick-commerce and delivery apps push "₹100 off your next purchase"
        // many times a day, and "purchase" alone would read those as payments.
        "off", "offer", "offers", "discount", "coupon", "voucher", "upto", "up to", "flat",
        "deal", "deals", "sale", "win", "free", "hurry", "grab", "use code",
    )

    // ₹/Rs/INR followed by an amount. Accepts Indian grouping (1,00,000) and paise.
    // The lookbehind stops "hrs 450" or "mrs 45" being read as rupees.
    private val AMOUNT = Regex(
        """(?:₹|(?<![a-z])rs\.?|(?<![a-z])inr)\s*([0-9]{1,3}(?:,[0-9]{2,3})+|[0-9]+)(?:\.([0-9]{1,2}))?""",
        RegexOption.IGNORE_CASE,
    )

    // An amount right after one of these is a balance or limit, not what was spent.
    private val BALANCE_HINTS = words("bal", "avl", "available", "balance", "limit")

    fun parse(text: String): Int? {
        val lower = text.lowercase()
        if (NEGATIVE.any { it.containsMatchIn(lower) }) return null
        if (POSITIVE.none { it.containsMatchIn(lower) }) return null

        var previousEnd = 0
        for (match in AMOUNT.findAll(text)) {
            // Look back at most 20 chars, and never past the previous amount — otherwise
            // "Bal ₹12,000. ₹450 debited" would read the balance's hint as applying to ₹450.
            val prefixStart = maxOf(previousEnd, match.range.first - 20)
            previousEnd = match.range.last + 1
            val prefix = lower.substring(prefixStart, match.range.first)
            if (BALANCE_HINTS.any { it.containsMatchIn(prefix) }) continue

            val rupees = match.groupValues[1].replace(",", "").toLongOrNull() ?: continue
            val paise = match.groupValues[2].padEnd(2, '0').toIntOrNull() ?: 0
            val amount = (rupees + paise / 100.0).roundToInt()
            if (amount in 1..MAX_AMOUNT) return amount
        }
        return null
    }

    private fun words(vararg phrases: String): List<Regex> =
        phrases.map { Regex("""\b${Regex.escape(it)}\b""") }
}
