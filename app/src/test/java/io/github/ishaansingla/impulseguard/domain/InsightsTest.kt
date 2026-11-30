package io.github.ishaansingla.impulseguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsightsTest {

    // ---- Amount input --------------------------------------------------------------------

    @Test fun `valid amount`() = assertEquals(AmountInput.Valid(450), parseAmountInput("450"))
    @Test fun `surrounding whitespace is ignored`() = assertEquals(AmountInput.Valid(450), parseAmountInput("  450 "))
    @Test fun `commas are accepted`() = assertEquals(AmountInput.Valid(100000), parseAmountInput("1,00,000"))
    @Test fun `leading zeros are fine`() = assertEquals(AmountInput.Valid(45), parseAmountInput("0045"))
    @Test fun `empty`() = assertEquals(AmountInput.Empty, parseAmountInput(""))
    @Test fun `blank`() = assertEquals(AmountInput.Empty, parseAmountInput("   "))
    @Test fun `zero is invalid`() = assertEquals(AmountInput.Invalid, parseAmountInput("0"))
    @Test fun `all zeros is invalid`() = assertEquals(AmountInput.Invalid, parseAmountInput("0000"))
    @Test fun `negative is invalid`() = assertEquals(AmountInput.Invalid, parseAmountInput("-50"))
    @Test fun `decimal is invalid`() = assertEquals(AmountInput.Invalid, parseAmountInput("49.5"))
    @Test fun `letters are invalid`() = assertEquals(AmountInput.Invalid, parseAmountInput("12a"))
    @Test fun `at cap is valid`() = assertEquals(AmountInput.Valid(1000000), parseAmountInput("1000000"))
    @Test fun `over cap is too large`() = assertEquals(AmountInput.TooLarge, parseAmountInput("1000001"))

    @Test fun `beyond Int range does not overflow`() =
        assertEquals(AmountInput.TooLarge, parseAmountInput("99999999999999999999"))

    // ---- Time-of-day pattern -------------------------------------------------------------

    @Test fun `too few samples gives no pattern`() = assertNull(timeOfDayPattern(listOf(23, 23, 23)))

    @Test fun `late night dominance`() = assertEquals("mostly after 10pm", timeOfDayPattern(listOf(22, 23, 0, 1, 14)))

    @Test fun `late night bucket wraps past midnight`() =
        assertEquals("mostly after 10pm", timeOfDayPattern(listOf(22, 2, 3, 4)))

    @Test fun `evening dominance`() = assertEquals("mostly in the evening", timeOfDayPattern(listOf(17, 19, 21, 21, 9)))
    @Test fun `morning dominance`() = assertEquals("mostly in the morning", timeOfDayPattern(listOf(5, 8, 11, 11)))
    @Test fun `afternoon dominance`() = assertEquals("mostly in the afternoon", timeOfDayPattern(listOf(12, 13, 16, 16, 20)))

    @Test fun `exactly half counts as dominant`() =
        assertEquals("mostly in the evening", timeOfDayPattern(listOf(18, 19, 9, 13)))

    @Test fun `no clear majority gives no pattern`() = assertNull(timeOfDayPattern(listOf(8, 13, 18, 23, 9)))

    @Test fun `bucket edges`() {
        assertEquals("mostly in the morning", timeOfDayPattern(listOf(5, 5, 5, 5)))
        assertEquals("mostly after 10pm", timeOfDayPattern(listOf(4, 4, 4, 4)))
        assertEquals("mostly in the evening", timeOfDayPattern(listOf(21, 21, 21, 21)))
        assertEquals("mostly after 10pm", timeOfDayPattern(listOf(22, 22, 22, 22)))
    }

    // ---- Days-ago label ------------------------------------------------------------------

    @Test fun `days ago labels`() {
        assertEquals("today", daysAgoLabel(0))
        assertEquals("yesterday", daysAgoLabel(1))
        assertEquals("4 days ago", daysAgoLabel(4))
        assertEquals("today", daysAgoLabel(-1)) // clock skew must not print "-1 days ago"
    }
}
