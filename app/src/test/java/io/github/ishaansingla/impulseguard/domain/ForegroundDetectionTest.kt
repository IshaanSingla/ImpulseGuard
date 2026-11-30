package io.github.ishaansingla.impulseguard.domain

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundDetectionTest {

    // ---- latestForeground ----------------------------------------------------------------

    @Test fun `no events means unknown`() = assertNull(latestForeground(emptyList()))

    @Test fun `latest timestamp wins regardless of order`() =
        assertEquals("b", latestForeground(listOf(ForegroundEvent("b", 300), ForegroundEvent("a", 100), ForegroundEvent("c", 200))))

    @Test fun `tie goes to the later-delivered event`() =
        assertEquals("second", latestForeground(listOf(ForegroundEvent("first", 100), ForegroundEvent("second", 100))))

    @Test fun `a quick round trip resolves to where the user ended up`() =
        assertEquals("zomato", latestForeground(listOf(ForegroundEvent("zomato", 1), ForegroundEvent("gpay", 2), ForegroundEvent("zomato", 3))))

    // ---- resolveForeground ---------------------------------------------------------------

    private fun resumed(pkg: String, t: Long, cls: String? = null) = ForegroundEvent(pkg, t, UsageKind.RESUMED, cls)
    private fun paused(pkg: String, t: Long, cls: String? = null) = ForegroundEvent(pkg, t, UsageKind.PAUSED, cls)
    private fun locked(t: Long) = ForegroundEvent("android", t, UsageKind.SCREEN_LOCKED)

    @Test fun `no events keeps the previous front app`() =
        assertEquals("blinkit", resolveForeground("blinkit", emptyList()))

    @Test fun `app paused with nothing resumed means nothing is in front`() =
        assertNull(resolveForeground("blinkit", listOf(paused("blinkit", 1))))

    @Test fun `swiping away from recents closes the app even with no launcher event`() =
        assertNull(resolveForeground(null, listOf(resumed("blinkit", 1, "Main"), paused("blinkit", 2, "Main"))))

    @Test fun `locking the phone clears the front app`() =
        assertNull(resolveForeground("blinkit", listOf(locked(5))))

    @Test fun `unlocking without returning to the app is not a new open`() =
        // The 60-min lookback replays the old resume, but the lock after it wins.
        assertNull(resolveForeground(null, listOf(resumed("blinkit", 1), locked(2))))

    @Test fun `switching apps lands on the new app`() =
        assertEquals("launcher", resolveForeground("blinkit", listOf(paused("blinkit", 1), resumed("launcher", 2))))

    @Test fun `in-app activity hop is not leaving the app`() =
        assertEquals(
            "blinkit",
            resolveForeground(null, listOf(resumed("blinkit", 1, "A"), resumed("blinkit", 2, "B"), paused("blinkit", 3, "A"))),
        )

    @Test fun `pause of a background app does not affect the front app`() =
        assertEquals("zomato", resolveForeground("zomato", listOf(paused("gpay", 1))))

    @Test fun `replaying overlapping events gives the same answer`() {
        val events = listOf(resumed("blinkit", 1, "A"), paused("blinkit", 2, "A"), resumed("launcher", 3, "L"))
        val first = resolveForeground(null, events)
        assertEquals(first, resolveForeground(first, events))
    }

    // ---- usageLookbackMillis -------------------------------------------------------------

    @Test fun `a phone off for days never looks back more than the initial window`() =
        assertEquals(3_600_000L, usageLookbackMillis(now = 900_000_000, lastPollAt = 100_000, initialLookback = 3_600_000, overlap = 10_000))

    @Test fun `first poll looks back the initial window`() =
        assertEquals(3_600_000L, usageLookbackMillis(now = 10_000_000, lastPollAt = null, initialLookback = 3_600_000, overlap = 10_000))

    @Test fun `normal poll covers since last poll plus overlap`() =
        assertEquals(12_500L, usageLookbackMillis(now = 100_000, lastPollAt = 97_500, initialLookback = 3_600_000, overlap = 10_000))

    @Test fun `a late poll widens the window so no switch is missed`() =
        assertEquals(70_000L, usageLookbackMillis(now = 160_000, lastPollAt = 100_000, initialLookback = 3_600_000, overlap = 10_000))

    @Test fun `clock going backwards still keeps at least the overlap`() =
        assertEquals(10_000L, usageLookbackMillis(now = 100_000, lastPollAt = 200_000, initialLookback = 3_600_000, overlap = 10_000))

    // ---- PaymentPromptDeduper ------------------------------------------------------------

    private class MutableClock(var t: Long) : Clock {
        override fun now() = t
    }

    @Test fun `first report prompts, the same payment reported again does not`() {
        val d = PaymentPromptDeduper(MutableClock(0), windowMillis = 600_000)
        assertTrue(d.shouldPrompt(sessionId = 1, amount = 450))
        assertFalse(d.shouldPrompt(sessionId = 1, amount = 450))
    }

    @Test fun `different amount or session is a different payment`() {
        val d = PaymentPromptDeduper(MutableClock(0), windowMillis = 600_000)
        assertTrue(d.shouldPrompt(1, 450))
        assertTrue(d.shouldPrompt(1, 451))
        assertTrue(d.shouldPrompt(2, 450))
    }

    @Test fun `memory expires after the window`() {
        val clock = MutableClock(0)
        val d = PaymentPromptDeduper(clock, windowMillis = 600_000)
        assertTrue(d.shouldPrompt(1, 450))
        clock.t = 600_000
        assertFalse(d.shouldPrompt(1, 450)) // boundary is inclusive
        clock.t = 1_200_001
        assertTrue(d.shouldPrompt(1, 450))
    }

    @Test fun `concurrent reports of one payment prompt exactly once`() {
        val d = PaymentPromptDeduper(MutableClock(0), windowMillis = 600_000)
        val threads = 32
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val prompts = AtomicInteger()
        repeat(threads) {
            pool.execute {
                start.await()
                if (d.shouldPrompt(7, 999)) prompts.incrementAndGet()
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(1, prompts.get())
    }
}
