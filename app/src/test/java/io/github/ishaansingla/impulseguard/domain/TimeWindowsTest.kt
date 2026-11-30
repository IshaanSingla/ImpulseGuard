package io.github.ishaansingla.impulseguard.domain

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeWindowsTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val newYork = ZoneId.of("America/New_York") // has DST
    private val ist = TimeWindows { kolkata }
    private val ny = TimeWindows { newYork }

    private fun at(zone: ZoneId, y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test fun `start of day is local midnight`() =
        assertEquals(at(kolkata, 2026, 10, 4), ist.startOfDay(at(kolkata, 2026, 10, 4, 23, 59)))

    @Test fun `exactly midnight is its own start of day`() {
        val midnight = at(kolkata, 2026, 10, 4)
        assertEquals(midnight, ist.startOfDay(midnight))
    }

    @Test fun `next day boundary`() =
        assertEquals(at(kolkata, 2026, 10, 5), ist.startOfNextDay(at(kolkata, 2026, 10, 4, 10)))

    @Test fun `next day across a month end`() =
        assertEquals(at(kolkata, 2026, 11, 1), ist.startOfNextDay(at(kolkata, 2026, 10, 31, 22)))

    @Test fun `next day across a year end`() =
        assertEquals(at(kolkata, 2027, 1, 1), ist.startOfNextDay(at(kolkata, 2026, 12, 31, 23, 59)))

    @Test fun `week starts on Monday`() {
        // 2026-10-04 is a Sunday → the week began Monday 2026-09-28.
        assertEquals(at(kolkata, 2026, 9, 28), ist.startOfWeek(at(kolkata, 2026, 10, 4, 15)))
    }

    @Test fun `Monday is its own week start`() =
        assertEquals(at(kolkata, 2026, 9, 28), ist.startOfWeek(at(kolkata, 2026, 9, 28, 0, 1)))

    @Test fun `month start and next month`() {
        assertEquals(at(kolkata, 2026, 10, 1), ist.startOfMonth(at(kolkata, 2026, 10, 31, 23)))
        assertEquals(at(kolkata, 2026, 11, 1), ist.startOfNextMonth(at(kolkata, 2026, 10, 15)))
    }

    @Test fun `next month from December rolls the year`() =
        assertEquals(at(kolkata, 2027, 1, 1), ist.startOfNextMonth(at(kolkata, 2026, 12, 20)))

    @Test fun `next month from 31st of January lands on 1st of February`() =
        assertEquals(at(kolkata, 2027, 2, 1), ist.startOfNextMonth(at(kolkata, 2027, 1, 31, 12)))

    @Test fun `days ago`() =
        assertEquals(at(kolkata, 2026, 9, 28), ist.startOfDayDaysAgo(at(kolkata, 2026, 10, 4, 18), 6))

    @Test fun `hour of day is local`() = assertEquals(22, ist.hourOfDay(at(kolkata, 2026, 10, 4, 22, 30)))

    // ---- DST: a "day" is not always 24h -----------------------------------------------

    @Test fun `spring forward day is 23 hours`() {
        val start = ny.startOfDay(at(newYork, 2026, 3, 8, 12))
        val next = ny.startOfNextDay(at(newYork, 2026, 3, 8, 12))
        assertEquals(23L * 3600_000, next - start)
    }

    @Test fun `fall back day is 25 hours`() {
        val start = ny.startOfDay(at(newYork, 2026, 11, 1, 12))
        val next = ny.startOfNextDay(at(newYork, 2026, 11, 1, 12))
        assertEquals(25L * 3600_000, next - start)
    }

    // ---- Calendar days, not 24h buckets ------------------------------------------------

    @Test fun `ten minutes across midnight is one day ago`() =
        assertEquals(1, ist.calendarDaysBetween(at(kolkata, 2026, 10, 3, 23, 55), at(kolkata, 2026, 10, 4, 0, 5)))

    @Test fun `23 hours within the same date is zero days ago`() =
        assertEquals(0, ist.calendarDaysBetween(at(kolkata, 2026, 10, 4, 0, 30), at(kolkata, 2026, 10, 4, 23, 30)))

    // ---- Regret check-in time ------------------------------------------------------------

    @Test fun `check-in is next day same time during waking hours`() =
        assertEquals(at(kolkata, 2026, 10, 5, 14, 20), ist.regretCheckInTime(at(kolkata, 2026, 10, 4, 14, 20)))

    @Test fun `late night purchase is asked about at 9pm next day`() =
        assertEquals(at(kolkata, 2026, 10, 5, 21), ist.regretCheckInTime(at(kolkata, 2026, 10, 4, 23, 40)))

    @Test fun `early morning purchase is asked about at 10am next day`() =
        assertEquals(at(kolkata, 2026, 10, 5, 10), ist.regretCheckInTime(at(kolkata, 2026, 10, 4, 2, 15)))

    @Test fun `check-in is always in the future`() {
        val purchase = at(kolkata, 2026, 10, 4, 21, 0)
        assert(ist.regretCheckInTime(purchase) > purchase)
    }
}
