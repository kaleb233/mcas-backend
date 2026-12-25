package com.mcas.server.analysis

import kotlin.math.ln

/**
 * Stretches of time in which about the same share of the days is observed. Days without entries are seldom missing by
 * chance: it is the quiet ones that nobody writes about. What someone ate mainly while those were missing looks like a
 * trigger next to a time in which every evening is answered. So a stretch ends where the share changes, and days are
 * compared only with those of a stretch in which about as many count (the same [level]).
 *
 * The changes are found in the days themselves (binary segmentation: the split that makes the observed days most likely,
 * as long as it gains enough), whatever the reason: the evening question is answered from some day on, or less and less.
 */
class Stretches private constructor(
    /** The first day of every stretch but the first. */
    val cuts: List<Int>,
    private val levels: IntArray,
) {
    /** Which days [day] may be compared with: those of the same level. */
    fun level(day: Int): Int = levels[day]

    companion object {
        private const val MIN_DAYS = 7

        /** What a split has to gain in log-likelihood: a steady share is split in about one of eight journals of four months. */
        private const val MIN_GAIN = 4.0

        /** Shares that are this close count as the same. */
        private const val ALIKE = 0.1

        fun of(observed: BooleanArray): Stretches {
            val sums = IntArray(observed.size + 1)
            for (day in observed.indices) sums[day + 1] = sums[day] + if (observed[day]) 1 else 0
            val bounds = sortedSetOf(0, observed.size)
            split(sums, 0, observed.size, bounds)
            val stretches = bounds.zipWithNext { from, to -> from until to }
            val levels = IntArray(observed.size)
            var level = -1
            var lowest = 0.0
            for ((share, days) in stretches.map { (sums[it.last + 1] - sums[it.first]).toDouble() / it.count() to it }.sortedBy { it.first }) {
                if (level < 0 || share - lowest > ALIKE) {
                    level++
                    lowest = share
                }
                for (day in days) levels[day] = level
            }
            return Stretches(stretches.drop(1).map { it.first }, levels)
        }

        private fun split(sums: IntArray, from: Int, to: Int, bounds: MutableSet<Int>) {
            val whole = logLikelihood(sums, from, to)
            val best = (from + MIN_DAYS..to - MIN_DAYS).maxByOrNull { logLikelihood(sums, from, it) + logLikelihood(sums, it, to) } ?: return
            if (logLikelihood(sums, from, best) + logLikelihood(sums, best, to) - whole < MIN_GAIN) return
            bounds += best
            split(sums, from, best, bounds)
            split(sums, best, to, bounds)
        }

        /** Of the days from [from] until [to], if each is observed with the share that is. */
        private fun logLikelihood(sums: IntArray, from: Int, to: Int): Double {
            val days = to - from
            val observed = sums[to] - sums[from]
            fun part(count: Int) = if (count == 0) 0.0 else count * ln(count.toDouble() / days)
            return part(observed) + part(days - observed)
        }
    }
}
