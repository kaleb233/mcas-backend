package com.mcas.server.analysis

import com.mcas.core.analysis.Stats
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/** The numbers behind the correlations between daily series. */
object CorrelationStats {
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
            if (window.size < minValues) null else value - Stats.median(window)!!
        }
}
