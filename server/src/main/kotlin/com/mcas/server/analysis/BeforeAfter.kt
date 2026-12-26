package com.mcas.server.analysis

import com.mcas.core.analysis.Stats
import org.apache.commons.math3.distribution.TDistribution
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

enum class EffectCategory { LOWER, HIGHER, NO_CLEAR_DIFFERENCE, COUNTS_ONLY, TOO_LITTLE_DATA, NOT_COMPARABLE, RUNNING }

/** One side of a comparison. [rate] is per scale unit over the usable blocks (all included days if none is usable). */
data class SideSummary(val calendarDays: Int, val includedDays: Int, val total: Double, val rate: Double?, val usableBlocks: Int)

data class Comparison(
    val before: SideSummary,
    val after: SideSummary,
    /** after − before. */
    val diff: Double?,
    val low: Double?,
    val high: Double?,
    val category: EffectCategory,
)

/**
 * Before/after comparison of a daily measure in weekly blocks – a pure function over day arrays.
 *
 * Each side's rate is the ratio estimator Σ values / Σ included days over the blocks with enough
 * included days. The interval is a pooled two-sample t-interval over the block residuals. With only
 * about four weekly blocks per side a percentile bootstrap is too narrow: its variance lacks the
 * factor K/(K−1) and it uses normal instead of t quantiles, which gave 14–25 % false alarms in
 * simulations instead of 5 %. Flares lasting several days make neighbouring weeks alike, which the
 * pooled variance does not see either: the interval is widened by the factor that the observed
 * day-to-day correlation implies for this block layout (without it: 15 % false alarms when the
 * latent flare process has a day-to-day correlation of 0.8).
 */
object BeforeAfter {
    const val WEEK = 7
    const val MIN_BLOCK_DAYS = 4
    const val MIN_BLOCKS = 3
    /** Fewer events in both windows together: show the counts, no interval. */
    const val MIN_EVENTS = 4

    /** See [equallyFilled]. */
    const val MIN_FILLED = 0.7
    const val MAX_FILLED_GAP = 0.15

    private const val MIN_PAIRS = 20
    private const val MAX_PHI = 0.9
    private const val HISTORY_DAYS = 84
    private const val ROLLING_DAYS = 28
    private const val ROLLING_MIN_DAYS = 14

    private val tQuantiles = ConcurrentHashMap<Int, Double>()

    /** Up to [weeks] whole weeks ending the day before [end], none starting before [floor] (oldest first). */
    fun weeksBefore(end: Int, weeks: Int, floor: Int): List<IntRange> =
        (weeks downTo 1).map { k -> (end - WEEK * k) until (end - WEEK * (k - 1)) }.filter { it.first >= floor }

    /** Up to [weeks] whole weeks from [start], none ending after [ceiling]. */
    fun weeksAfter(start: Int, weeks: Int, ceiling: Int): List<IntRange> =
        (0 until weeks).map { k -> (start + WEEK * k) until (start + WEEK * (k + 1)) }.filter { it.last <= ceiling }

    /**
     * Whether both windows have a value on enough and on about equally many of their days. Otherwise days that are missing
     * for a reason can make the difference: with good days missing in one window only, up to 43 % of the comparisons
     * without any effect showed one in simulations; with these limits it is at most 10 %.
     */
    fun equallyFilled(before: SideSummary, after: SideSummary): Boolean {
        val shares = listOf(before, after).map { it.includedDays.toDouble() / it.calendarDays.coerceAtLeast(1) }
        return shares.min() >= MIN_FILLED && shares.max() - shares.min() <= MAX_FILLED_GAP
    }

    private class Side(val summary: SideSummary, val y: DoubleArray, val n: IntArray, val blocks: List<IntRange>)

    private fun side(values: DoubleArray, included: BooleanArray, blocks: List<IntRange>, scale: Double): Side {
        var calendar = 0
        var includedDays = 0
        var total = 0.0
        val ys = ArrayList<Double>()
        val ns = ArrayList<Int>()
        val usable = ArrayList<IntRange>()
        for (block in blocks) {
            var y = 0.0
            var n = 0
            for (day in block) {
                calendar++
                if (day !in values.indices || !included[day]) continue
                y += values[day]
                n++
            }
            includedDays += n
            total += y
            if (n >= MIN_BLOCK_DAYS) {
                ys += y
                ns += n
                usable += block
            }
        }
        val usableDays = ns.sum()
        val rate = when {
            usableDays > 0 -> scale * ys.sum() / usableDays
            includedDays > 0 -> scale * total / includedDays
            else -> null
        }
        return Side(SideSummary(calendar, includedDays, total, rate, ns.size), ys.toDoubleArray(), ns.toIntArray(), usable)
    }

    /**
     * [scale] converts the per-day rate (30 for "per 30 days", 1 for a daily mean); [counts] marks event
     * counts, which need [MIN_EVENTS]. A [running] comparison reports the values so far without a verdict,
     * so looking early and repeatedly cannot produce false alarms. [history] (days before the before
     * window) helps to estimate the day-to-day correlation.
     */
    fun compare(
        values: DoubleArray,
        included: BooleanArray,
        before: List<IntRange>,
        after: List<IntRange>,
        scale: Double,
        counts: Boolean,
        running: Boolean = false,
        history: IntRange? = null,
    ): Comparison {
        val b = side(values, included, before, scale)
        val a = side(values, included, after, scale)
        val beforeRate = b.summary.rate
        val afterRate = a.summary.rate
        val diff = if (beforeRate != null && afterRate != null) afterRate - beforeRate else null
        fun result(category: EffectCategory, low: Double? = null, high: Double? = null) =
            Comparison(b.summary, a.summary, diff, low, high, category)

        if (running) return result(EffectCategory.RUNNING)
        val k1 = b.y.size
        val k2 = a.y.size
        if (k1 < MIN_BLOCKS || k2 < MIN_BLOCKS || diff == null) return result(EffectCategory.TOO_LITTLE_DATA)
        if (counts && b.y.sum() + a.y.sum() < MIN_EVENTS) return result(EffectCategory.COUNTS_ONLY)
        val pooled = (residualSquares(b, scale) + residualSquares(a, scale)) / (k1 + k2 - 2)
        if (pooled <= 1e-12) return result(EffectCategory.COUNTS_ONLY)
        val segments = listOfNotNull(history, b.blocks.first().first..b.blocks.last().last, a.blocks.first().first..a.blocks.last().last)
        val factor = varianceFactor(autocorrelation(values, included, segments), b.blocks, a.blocks)
        val half = tQuantile(k1 + k2 - 2) * sqrt(pooled * (1.0 / k1 + 1.0 / k2) * factor)
        val low = diff - half
        val high = diff + half
        val category = when {
            high < 0 -> EffectCategory.LOWER
            low > 0 -> EffectCategory.HIGHER
            else -> EffectCategory.NO_CLEAR_DIFFERENCE
        }
        return result(category, low, high)
    }

    /**
     * Correlation between days [k] apart: ρ(k) = weight · φ^k, estimated from lags 1 and 2 of the
     * included days, each segment centred on its own mean (a level shift between before and after is
     * not autocorrelation). Two parameters, because a flare process measured with day-to-day noise
     * keeps its correlation longer than its lag 1 suggests.
     */
    class Autocorrelation(val weight: Double, val phi: Double) {
        fun at(lag: Int): Double = if (lag == 0) 1.0 else weight * phi.pow(lag)

        companion object {
            val NONE = Autocorrelation(0.0, 0.0)
        }
    }

    fun autocorrelation(values: DoubleArray, included: BooleanArray, segments: List<IntRange>): Autocorrelation {
        var squares = 0.0
        val products = DoubleArray(3)
        val pairs = IntArray(3)
        for (segment in segments) {
            val days = segment.filter { it in values.indices && included[it] }
            if (days.size < 3) continue
            val mean = days.sumOf { values[it] } / days.size
            for (day in days) {
                squares += (values[day] - mean) * (values[day] - mean)
                for (lag in 1..2) {
                    val other = day + lag
                    if (other > segment.last || other !in values.indices || !included[other]) continue
                    products[lag] += (values[day] - mean) * (values[other] - mean)
                    pairs[lag]++
                }
            }
        }
        if (pairs[1] < MIN_PAIRS || squares <= 1e-12) return Autocorrelation.NONE
        val r1 = products[1] / squares
        if (r1 <= 0.0) return Autocorrelation.NONE
        val r2 = if (pairs[2] >= MIN_PAIRS) products[2] / squares else r1 * r1
        val phi = (r2 / r1).coerceIn(r1.coerceAtMost(MAX_PHI), MAX_PHI)
        return Autocorrelation((r1 / phi).coerceIn(0.0, 1.0), phi)
    }

    /**
     * Var(difference of the side means) over the expected naive pooled variance when the days are
     * correlated as [correlation] says, for exactly this block layout. At least 1.
     */
    fun varianceFactor(correlation: Autocorrelation, before: List<IntRange>, after: List<IntRange>): Double {
        if (correlation.weight <= 0.0 || before.size < 2 || after.size < 2) return 1.0
        fun cov(a: IntRange, b: IntRange): Double {
            var sum = 0.0
            for (i in a) for (j in b) sum += correlation.at(abs(i - j))
            return sum / (a.count().toDouble() * b.count())
        }
        fun meanVariance(blocks: List<IntRange>) = blocks.sumOf { a -> blocks.sumOf { b -> cov(a, b) } } / (blocks.size.toDouble() * blocks.size)
        val k1 = before.size
        val k2 = after.size
        val varianceBefore = meanVariance(before)
        val varianceAfter = meanVariance(after)
        val covariance = before.sumOf { a -> after.sumOf { b -> cov(a, b) } } / (k1.toDouble() * k2)
        val spread = before.sumOf { cov(it, it) } - k1 * varianceBefore + after.sumOf { cov(it, it) } - k2 * varianceAfter
        val naive = spread / (k1 + k2 - 2) * (1.0 / k1 + 1.0 / k2)
        return max(1.0, (varianceBefore + varianceAfter - 2 * covariance) / naive)
    }

    /**
     * Regression to the mean: the before window (starting at [beforeStart]) was worse than the 75th
     * percentile of the 4-week means in up to 12 weeks before it. Needs at least 4 weeks of history
     * that are [like] the before window.
     */
    fun aboveUsual(
        values: DoubleArray,
        included: BooleanArray,
        beforeStart: Int,
        beforeRate: Double?,
        scale: Double,
        like: (IntRange) -> Boolean = { true },
    ): Boolean {
        if (beforeRate == null) return false
        val means = ArrayList<Double>()
        for (start in maxOf(0, beforeStart - HISTORY_DAYS)..beforeStart - ROLLING_DAYS) {
            if (!like(start until start + ROLLING_DAYS)) continue
            var sum = 0.0
            var n = 0
            for (day in start until minOf(start + ROLLING_DAYS, values.size)) {
                if (!included[day]) continue
                sum += values[day]
                n++
            }
            if (n >= ROLLING_MIN_DAYS) means += scale * sum / n
        }
        if (means.isEmpty()) return false
        return beforeRate > Stats.upperQuantile(means.toDoubleArray(), 0.75)
    }

    /** Σ of squared block residuals around the side's ratio estimate, scaled to an average block. */
    private fun residualSquares(side: Side, scale: Double): Double {
        val theta = scale * side.y.sum() / side.n.sum()
        val meanN = side.n.average()
        var sum = 0.0
        for (i in side.y.indices) {
            val residual = (scale * side.y[i] - theta * side.n[i]) / meanN
            sum += residual * residual
        }
        return sum
    }

    private fun tQuantile(df: Int): Double =
        tQuantiles.getOrPut(df) { TDistribution(df.toDouble()).inverseCumulativeProbability(0.975) }
}
