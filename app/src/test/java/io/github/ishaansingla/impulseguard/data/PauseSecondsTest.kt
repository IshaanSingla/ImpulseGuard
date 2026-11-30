package io.github.ishaansingla.impulseguard.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PauseSecondsTest {
    @Test fun `at the threshold the pause is the minimum`() = assertEquals(5, pauseSecondsFor(opensToday = 3, threshold = 3, pastLimit = false))

    @Test fun `each extra open adds five seconds`() = assertEquals(15, pauseSecondsFor(opensToday = 5, threshold = 3, pastLimit = false))

    @Test fun `being past a weekly limit adds ten seconds`() = assertEquals(15, pauseSecondsFor(opensToday = 1, threshold = 3, pastLimit = true))

    @Test fun `never longer than thirty seconds`() = assertEquals(30, pauseSecondsFor(opensToday = 40, threshold = 1, pastLimit = true))
}
