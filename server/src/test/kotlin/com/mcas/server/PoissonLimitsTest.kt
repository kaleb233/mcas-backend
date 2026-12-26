package com.mcas.server

import com.mcas.core.analysis.Stats
import org.apache.commons.math3.distribution.GammaDistribution
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** The limits core works out itself, so that phones need no library for them, are those of the library the server had (ADR 0026). */
class PoissonLimitsTest {
    @Test
    fun `the limits are those of the gamma distribution`() {
        // Tighter than the library's own default, which stops 1e-9 away.
        fun quantile(shape: Double, p: Double) = GammaDistribution(null, shape, 1.0, 1e-12).inverseCumulativeProbability(p)
        for (observed in (0..60) + (70..600 step 53)) for (level in listOf(0.8, 0.95, 0.99)) {
            val (low, high) = Stats.poissonInterval(observed, level)
            val message = "$observed at $level"
            assertEquals(if (observed == 0) 0.0 else quantile(observed.toDouble(), (1 - level) / 2), low, 1e-8, message)
            assertEquals(quantile(observed + 1.0, 1 - (1 - level) / 2), high, 1e-8, message)
            assertEquals(quantile(observed + 1.0, level), Stats.poissonUpper(observed, level), 1e-8, message)
        }
    }
}
