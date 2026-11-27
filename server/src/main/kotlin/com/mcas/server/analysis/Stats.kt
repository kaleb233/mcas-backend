package com.mcas.server.analysis

import org.apache.commons.math3.distribution.BetaDistribution
import org.apache.commons.math3.distribution.GammaDistribution
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

object Stats {
    /** Exact (Garwood) interval for a Poisson mean given [observed] events. */
    fun poissonInterval(observed: Int, level: Double = 0.95): Pair<Double, Double> {
        val alpha = 1 - level
        val low = if (observed == 0) 0.0 else GammaDistribution(observed.toDouble(), 1.0).inverseCumulativeProbability(alpha / 2)
        val high = GammaDistribution(observed + 1.0, 1.0).inverseCumulativeProbability(1 - alpha / 2)
        return low to high
    }

    /** One-sided upper bound of a Poisson mean. */
    fun poissonUpper(observed: Int, level: Double = 0.95): Double =
        GammaDistribution(observed + 1.0, 1.0).inverseCumulativeProbability(level)

    /** One-sided Clopper-Pearson upper bound of a proportion. */
    fun binomialUpper(successes: Int, trials: Int, level: Double = 0.95): Double =
        if (trials == 0 || successes >= trials) 1.0
        else BetaDistribution(successes + 1.0, (trials - successes).toDouble()).inverseCumulativeProbability(level)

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

    /** Average ranks (1-based), ties share their mean rank. */
    fun ranks(values: DoubleArray): DoubleArray {
        val order = values.indices.sortedBy { values[it] }
        val result = DoubleArray(values.size)
        var i = 0
        while (i < order.size) {
            var j = i
            while (j + 1 < order.size && values[order[j + 1]] == values[order[i]]) j++
            val rank = (i + j) / 2.0 + 1
            for (k in i..j) result[order[k]] = rank
            i = j + 1
        }
        return result
    }

    fun pearson(x: DoubleArray, y: DoubleArray): Double? {
        val n = x.size
        if (n < 3) return null
        val mx = x.average()
        val my = y.average()
        var sxy = 0.0
        var sxx = 0.0
        var syy = 0.0
        for (i in 0 until n) {
            val dx = x[i] - mx
            val dy = y[i] - my
            sxy += dx * dy
            sxx += dx * dx
            syy += dy * dy
        }
        if (sxx == 0.0 || syy == 0.0) return null
        return sxy / sqrt(sxx * syy)
    }

    fun spearman(x: DoubleArray, y: DoubleArray): Double? = pearson(ranks(x), ranks(y))

    /** Lag-1 autocorrelation over consecutive days where both values exist. */
    fun lag1(series: Array<Double?>): Double {
        val a = ArrayList<Double>()
        val b = ArrayList<Double>()
        for (i in 1 until series.size) {
            val prev = series[i - 1] ?: continue
            val cur = series[i] ?: continue
            a += prev
            b += cur
        }
        if (a.size < 10) return 0.0
        return pearson(a.toDoubleArray(), b.toDoubleArray()) ?: 0.0
    }

    /** Effective sample size of a correlation between two autocorrelated series (Bartlett). */
    fun effectiveN(n: Int, rx: Double, ry: Double): Double {
        val product = (rx * ry).coerceIn(-0.95, 0.95)
        return (n * (1 - product) / (1 + product)).coerceIn(4.0, n.toDouble())
    }

    /** Fisher-z interval of a correlation with an effective sample size. */
    fun correlationInterval(rho: Double, nEff: Double, zCrit: Double = 1.959964): Pair<Double, Double> {
        val clamped = rho.coerceIn(-0.999999, 0.999999)
        val center = 0.5 * kotlin.math.ln((1 + clamped) / (1 - clamped))
        val se = 1 / sqrt(max(nEff - 3, 1.0))
        return tanh(center - zCrit * se) to tanh(center + zCrit * se)
    }

    /**
     * Value minus the median of a centred window ([halfBefore] days before, [halfAfter] after);
     * null where the value is missing or the window has fewer than [minValues] values.
     */
    fun detrend(series: Array<Double?>, halfBefore: Int = 14, halfAfter: Int = 13, minValues: Int = 7): Array<Double?> =
        Array(series.size) { i ->
            val value = series[i] ?: return@Array null
            val window = ArrayList<Double>()
            for (j in max(0, i - halfBefore)..minOf(series.size - 1, i + halfAfter)) series[j]?.let { window += it }
            if (window.size < minValues) null else value - median(window)!!
        }

    fun round(value: Double, digits: Int = 3): Double {
        if (value.isNaN() || value.isInfinite()) return value
        val factor = Math.pow(10.0, digits.toDouble())
        return kotlin.math.round(value * factor) / factor
    }

    fun nearlyEqual(a: Double, b: Double, eps: Double = 1e-9) = abs(a - b) <= eps
}
