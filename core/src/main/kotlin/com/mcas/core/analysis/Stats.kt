package com.mcas.core.analysis

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

object Stats {
    /** Exact (Garwood) interval for a Poisson mean given [observed] events. */
    fun poissonInterval(observed: Int, level: Double = 0.95): Pair<Double, Double> {
        val alpha = 1 - level
        return (if (observed == 0) 0.0 else poissonMean(observed - 1, 1 - alpha / 2)) to poissonMean(observed, alpha / 2)
    }

    /** One-sided upper bound of a Poisson mean. */
    fun poissonUpper(observed: Int, level: Double = 0.95): Double = poissonMean(observed, 1 - level)

    /** The Poisson mean with which at most [events] happen with probability [p]. */
    private fun poissonMean(events: Int, p: Double): Double {
        var low = 0.0
        var high = events + 1.0
        while (poissonCdf(events, high) > p) high *= 2
        repeat(60) {
            val middle = (low + high) / 2
            if (poissonCdf(events, middle) > p) low = middle else high = middle
        }
        return high
    }

    /** P(N ≤ [events]), added up in logarithms: beyond a [mean] of 745 the first term alone is too small for a double. */
    private fun poissonCdf(events: Int, mean: Double): Double {
        if (mean == 0.0) return 1.0
        val step = ln(mean)
        var term = -mean
        var sum = exp(term)
        for (i in 1..events) {
            term += step - ln(i.toDouble())
            sum += exp(term)
        }
        return sum
    }

    /** Standardised excess of observed over expected events; small expectations are floored at 1. */
    fun z(observed: Int, expected: Double): Double = (observed - expected) / sqrt(max(expected, 1.0))

    /** Empirical quantile that never interpolates downwards (conservative for thresholds). */
    fun upperQuantile(values: DoubleArray, q: Double): Double {
        require(values.isNotEmpty())
        val sorted = values.sortedArray()
        val index = (ceil(q * sorted.size).toInt() - 1).coerceIn(0, sorted.size - 1)
        return sorted[index]
    }

    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    fun round(value: Double, digits: Int = 3): Double {
        if (value.isNaN() || value.isInfinite()) return value
        val factor = Math.pow(10.0, digits.toDouble())
        return kotlin.math.round(value * factor) / factor
    }

    fun nearlyEqual(a: Double, b: Double, eps: Double = 1e-9) = abs(a - b) <= eps
}
