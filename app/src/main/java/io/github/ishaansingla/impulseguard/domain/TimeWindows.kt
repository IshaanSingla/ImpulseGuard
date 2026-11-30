package io.github.ishaansingla.impulseguard.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Injectable source of "now" so time-dependent logic is testable. */
fun interface Clock {
    fun now(): Long
}

object SystemClock : Clock {
    override fun now(): Long = System.currentTimeMillis()
}

/**
 * Calendar-period boundaries in the user's time zone. Uses java.time rather than
 * fixed 24h arithmetic so DST transitions (23h/25h days) land on real midnights.
 * Weeks start on Monday.
 */
class TimeWindows(private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {

    private fun at(t: Long): ZonedDateTime = Instant.ofEpochMilli(t).atZone(zone())

    fun startOfDay(t: Long): Long = at(t).toLocalDate().atStartOfDay(zone()).toInstant().toEpochMilli()

    fun startOfNextDay(t: Long): Long =
        at(t).toLocalDate().plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()

    fun startOfDayDaysAgo(t: Long, days: Long): Long =
        at(t).toLocalDate().minusDays(days).atStartOfDay(zone()).toInstant().toEpochMilli()

    fun startOfWeek(t: Long): Long =
        at(t).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zone()).toInstant().toEpochMilli()

    fun startOfMonth(t: Long): Long =
        at(t).toLocalDate().withDayOfMonth(1).atStartOfDay(zone()).toInstant().toEpochMilli()

    fun startOfNextMonth(t: Long): Long =
        at(t).toLocalDate().withDayOfMonth(1).plusMonths(1).atStartOfDay(zone()).toInstant().toEpochMilli()

    fun hourOfDay(t: Long): Int = at(t).hour

    /** Calendar days between two instants: 23:50 yesterday → 00:10 today is 1, not 0. */
    fun calendarDaysBetween(earlier: Long, later: Long): Int =
        ChronoUnit.DAYS.between(at(earlier).toLocalDate(), at(later).toLocalDate()).toInt()

    /**
     * When to ask "still glad, or regret it?" about an impulse buy: the next
     * calendar day at the same local time, clamped to waking hours [10:00, 21:00].
     */
    fun regretCheckInTime(purchaseTime: Long): Long {
        val purchase = at(purchaseTime)
        val nextDay = purchase.toLocalDate().plusDays(1)
        val time = purchase.toLocalTime().coerceIn(CHECK_IN_EARLIEST, CHECK_IN_LATEST)
        return nextDay.atTime(time).atZone(zone()).toInstant().toEpochMilli()
    }

    private companion object {
        val CHECK_IN_EARLIEST: LocalTime = LocalTime.of(10, 0)
        val CHECK_IN_LATEST: LocalTime = LocalTime.of(21, 0)
    }
}
