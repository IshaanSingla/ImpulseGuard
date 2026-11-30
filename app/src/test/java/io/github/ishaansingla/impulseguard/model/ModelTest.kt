package io.github.ishaansingla.impulseguard.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelTest {

    @Test fun `rupees use Indian digit grouping`() {
        assertEquals("0", formatRupees(0))
        assertEquals("999", formatRupees(999))
        assertEquals("1,000", formatRupees(1000))
        assertEquals("12,300", formatRupees(12300))
        assertEquals("1,00,000", formatRupees(100000))
        assertEquals("10,00,000", formatRupees(1000000))
        assertEquals("1,00,00,000", formatRupees(10000000))
        assertEquals("2,14,74,83,647", formatRupees(Int.MAX_VALUE))
    }

    @Test fun `negative rupees`() {
        assertEquals("-450", formatRupees(-450))
        assertEquals("-1,00,000", formatRupees(-100000))
        assertEquals("-2,14,74,83,648", formatRupees(Int.MIN_VALUE)) // abs() of MIN_VALUE overflows Int
    }

    @Test fun `time ago`() {
        val now = 10_000_000_000L
        assertEquals("Just now", timeAgoLabel(now - 30_000, now))
        assertEquals("1 min ago", timeAgoLabel(now - 60_000, now))
        assertEquals("59 min ago", timeAgoLabel(now - 59 * 60_000, now))
        assertEquals("1 hour ago", timeAgoLabel(now - 60 * 60_000, now))
        assertEquals("23 hours ago", timeAgoLabel(now - 23 * 3_600_000, now))
        assertEquals("1 day ago", timeAgoLabel(now - 24 * 3_600_000, now))
        assertEquals("5 days ago", timeAgoLabel(now - 5 * 24 * 3_600_000, now))
    }

    @Test fun `future timestamp from clock skew reads as just now`() =
        assertEquals("Just now", timeAgoLabel(20_000, 10_000))

    @Test fun `trailing streak counts wins back from the most recent`() {
        assertEquals(0, trailingStreak(emptyList()))
        assertEquals(0, trailingStreak(List(10) { null }))
        assertEquals(3, trailingStreak(listOf(true, false, true, true, true)))
        assertEquals(0, trailingStreak(listOf(true, true, false)))
        assertEquals(2, trailingStreak(listOf(null, null, true, true)))
        assertEquals(10, trailingStreak(List(10) { true }))
    }

    @Test fun `a gap with no data breaks the streak`() = assertEquals(1, trailingStreak(listOf(true, null, true)))
}
