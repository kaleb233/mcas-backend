package com.mcas.core.analysis

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Student's t distribution for whole degrees of freedom, where its distribution function is a finite sum. */
object StudentT {
    /** P(T ≤ [t]) with [df] degrees of freedom. */
    fun cdf(t: Double, df: Int): Double {
        require(df >= 1)
        val angle = atan(t / sqrt(df.toDouble()))
        val square = cos(angle) * cos(angle)
        var term = 1.0
        var sum = 1.0
        return if (df % 2 == 0) {
            for (k in 1..(df - 2) / 2) {
                term *= square * (2 * k - 1) / (2 * k)
                sum += term
            }
            0.5 + sin(angle) * sum / 2
        } else {
            for (k in 1..(df - 3) / 2) {
                term *= square * (2 * k) / (2 * k + 1)
                sum += term
            }
            0.5 + (angle + if (df == 1) 0.0 else sin(angle) * cos(angle) * sum) / PI
        }
    }

    /** The value that T stays below with probability [p] (0.5 to 1). */
    fun quantile(p: Double, df: Int): Double {
        require(p in 0.5..0.999999)
        var low = 0.0
        var high = 1.0
        while (cdf(high, df) < p) high *= 2
        repeat(60) {
            val middle = (low + high) / 2
            if (cdf(middle, df) < p) low = middle else high = middle
        }
        return high
    }
}
