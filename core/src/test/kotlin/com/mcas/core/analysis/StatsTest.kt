package com.mcas.core.analysis

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** Reference values from the usual tables of exact Poisson limits; the server compares many more with a library. */
class StatsTest {
    private fun assertNear(expected: Double, actual: Double) = assertEquals(expected, actual, 5e-5)

    @Test
    fun `exact limits of a Poisson mean`() {
        for ((observed, limits) in mapOf(0 to (0.0 to 3.6889), 1 to (0.0253 to 5.5716), 5 to (1.6235 to 11.6683), 10 to (4.7954 to 18.3904))) {
            val (low, high) = Stats.poissonInterval(observed)
            assertNear(limits.first, low)
            assertNear(limits.second, high)
        }
        assertNear(2.9957, Stats.poissonUpper(0))
        assertNear(10.5130, Stats.poissonUpper(5))
    }

    @Test
    fun `counts too large for the first term of the sum`() {
        // e^-2000 is 0 for a double; the limits are close to those of a bell curve then.
        val (low, high) = Stats.poissonInterval(2000)
        assertEquals(1913.3, low, 0.1)
        assertEquals(2089.6, high, 0.1)
    }
}
