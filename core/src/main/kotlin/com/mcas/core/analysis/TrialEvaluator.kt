package com.mcas.core.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What the person says about every day (ADR 0024). [worse]: which way it gets worse, with more energy or with less. */
enum class Sign(val worse: Int) { ENERGY(-1), THIRST(1), NIGHT(1), COMPLAINTS(1) }

/**
 * The days of a trial as indexes into the calendar, both ends included; on the [skipped] ones the person did without. One that
 * was [ended] during its last day is over already.
 */
class TrialSpan(val start: Int, val end: Int, val skipped: Set<Int> = emptySet(), val ended: Boolean = false) {
    val done: List<Int> = (start..end).filter { it !in skipped }

    /** The last day that belongs to it, one after it was done for the last time: some things show a day later. */
    val last: Int? = done.lastOrNull()?.plus(TrialEvaluator.AFTER)

    /** The days whose answers are compared with others. What is said about the night is about the one before the day. */
    fun days(sign: Sign): List<Int> = if (sign == Sign.NIGHT) done.map { it + TrialEvaluator.AFTER } else done + listOfNotNull(last)
}

/** One sign on two sets of days. */
data class SignDays(val days: Int, val mean: Double?, val more: Int, val less: Int)

/** A sign during a trial and on the days around it. */
data class SignNumbers(val sign: Sign, val trial: SignDays, val around: SignDays)

enum class TrialOutcome {
    /** The trial is not over. */
    RUNNING,

    /** The days after it, to compare with, are not over. */
    WAITING,

    /** Before or after it there are hardly any days without another trial. */
    TOO_FEW_DAYS,

    /** On too many of the days nothing was said. */
    GAPS,

    /** The calendar is too short to tell what differences are usual for this person. */
    TOO_LITTLE_HISTORY,
    WORSE,
    BETTER,
    NO_CLEAR_DIFFERENCE,
}

/** What trials of the same thing say together. */
data class TrialComparison(
    val outcome: TrialOutcome,
    /** The signs that were compared; without evening answers only the energy. */
    val signs: List<Sign> = emptyList(),
    /** Those that tell the outcome most, at most two. */
    val leading: List<Sign> = emptyList(),
    /** Those that differ clearly on their own, and whether for the worse. */
    val clear: Map<Sign, Boolean> = emptyMap(),
    /** How many of the trials the comparison rests on. */
    val trials: Int = 0,
)

/**
 * Whether the days of a trial were different from the days around it – a pure function over the person's calendar, on the
 * server and on the phone (ADR 0025). It never says why.
 *
 * The days of the trial and the one after it are compared with up to [SIDE] days before and after that belong to no trial.
 * How large such a difference gets by itself, the person's own calendar says: the same pattern of days is laid over every
 * other place of it. The mean square of those differences is the yardstick, and the limit comes from a t distribution with
 * as many degrees of freedom as the calendar has independent places. The signs are judged together (the sum of all, each
 * measured by its own yardstick) and, more strictly, one by one. Several trials of the same thing are averaged.
 *
 * Simulated journals without any effect show one in 2–7 % of the cases (docs/analysis.md).
 */
class TrialEvaluator(
    private val values: Map<Sign, Array<Int?>>,
    /** Every trial, whatever it is about: its days are nobody's usual ones. */
    trials: List<TrialSpan>,
    /** Index of today; the days before it are over. */
    private val today: Int,
) {
    private val size = values.values.maxOf { it.size }
    private val busy = BooleanArray(size).also { busy ->
        for (trial in trials) for (day in trial.start..(trial.last ?: trial.end) + GAP) if (day in busy.indices) busy[day] = true
    }

    /** The first day about which something was said. */
    private val first = (0 until size).firstOrNull { day -> values.values.any { it.getOrNull(day) != null } } ?: size

    /** The days around [trial] it is compared with, as far as they are free. */
    fun around(trial: TrialSpan): List<Int> = sides(trial).let { (before, after) -> before + after }

    /** The days after [trial] that will be compared, up to the next trial. */
    fun after(trial: TrialSpan): List<Int> = sides(trial).second

    /** Whether every day that [trial] needs is over. */
    fun isComplete(trial: TrialSpan): Boolean = (after(trial).lastOrNull() ?: trial.last ?: trial.end) < today

    /** Whether there are enough days around [trial] to compare it with, if the person says something about those still to come. */
    fun hasRoom(trial: TrialSpan): Boolean = sides(trial, minOf(first, today)).toList().all { it.size >= MIN_SIDE }

    fun numbers(trial: TrialSpan): List<SignNumbers> = Sign.entries.mapNotNull { sign ->
        val series = values[sign] ?: return@mapNotNull null
        fun of(days: List<Int>): SignDays {
            val said = days.mapNotNull { series.getOrNull(it) }
            return SignDays(said.size, if (said.isEmpty()) null else said.average(), said.count { it > 0 }, said.count { it < 0 })
        }
        SignNumbers(sign, of(trial.days(sign).filter { it <= today }), of(around(trial).filter { it <= today }))
    }

    /** What [trials] of the same thing say together; the latest of them decides whether it can be said yet. */
    fun compare(trials: List<TrialSpan>): TrialComparison {
        val latest = trials.maxByOrNull { it.start } ?: return TrialComparison(TrialOutcome.GAPS)
        if (latest.end >= today && !latest.ended) return TrialComparison(TrialOutcome.RUNNING)
        if (!isComplete(latest)) return TrialComparison(TrialOutcome.WAITING)
        val places = trials.filter { it.done.isNotEmpty() && isComplete(it) }.map(::Place)
        // All signs that every day of the comparison can have; without evening answers that is the energy.
        val evening = values.keys.toList()
        return judge(places.filter { it.tells(evening) }, evening)
            ?: judge(places.filter { it.tells(ENERGY_ONLY) }, ENERGY_ONLY)
            ?: TrialComparison(
                when {
                    places.any { it.tells(ENERGY_ONLY) || it.tells(evening) } -> TrialOutcome.TOO_LITTLE_HISTORY
                    places.isNotEmpty() && places.none { it.hasRoom } -> TrialOutcome.TOO_FEW_DAYS
                    else -> TrialOutcome.GAPS
                },
            )
    }

    private fun judge(places: List<Place>, signs: List<Sign>): TrialComparison? {
        if (places.isEmpty() || signs.isEmpty()) return null
        val measured = places.map { it.measure(signs) ?: return null }
        val repeats = sqrt(places.size.toDouble())
        val df = measured.minOf { it.df }
        val total = measured.map { it.total }.average() * repeats
        val single = signs.associateWith { sign -> measured.map { it.single.getValue(sign) }.average() * repeats }
        val outcome = when {
            abs(total) < StudentT.quantile(1 - ALPHA / 2, df) -> TrialOutcome.NO_CLEAR_DIFFERENCE
            total > 0 -> TrialOutcome.WORSE
            else -> TrialOutcome.BETTER
        }
        val leading = if (outcome == TrialOutcome.NO_CLEAR_DIFFERENCE || signs.size == 1) {
            emptyList()
        } else {
            val same = single.filterValues { it * total > 0 }.entries.sortedByDescending { abs(it.value) }
            same.filterIndexed { index, (_, value) -> index == 0 || abs(value) >= LEADING }.take(2).map { it.key }
        }
        val limit = StudentT.quantile(1 - ALPHA / (4 * signs.size), df)
        val clear = if (signs.size == 1) emptyMap() else single.filterValues { abs(it) >= limit }.mapValues { it.value > 0 }
        return TrialComparison(outcome, signs, leading, clear, places.size)
    }

    private class Measured(val total: Double, val single: Map<Sign, Double>, val df: Int)

    /** The pattern of days of one trial, to be laid over any place of the calendar. */
    private inner class Place(trial: TrialSpan) {
        private val start = trial.start
        private val days = Sign.entries.associateWith { sign -> trial.days(sign).map { it - start } }
        private val length = trial.last!! - start + 1
        private val before: List<Int>
        private val after: List<Int>

        init {
            val (left, right) = sides(trial)
            before = left.map { it - start }
            after = right.map { it - start }
        }

        /** Whether there are enough days to compare with, whatever was said about them. */
        val hasRoom: Boolean get() = before.size >= MIN_SIDE && after.size >= MIN_SIDE

        /** Whether enough was said about the trial and the days around it: a day without an answer is seldom one by chance. */
        fun tells(signs: List<Sign>): Boolean = signs.all { sign ->
            difference(sign, start) != null && listOf(before, after).all { side -> side.count { values[sign]?.getOrNull(start + it) != null } >= least(side.size) }
        }

        /** For the worse: how much [sign] is different at the place that begins at [at]; null if too little was said there. */
        private fun difference(sign: Sign, at: Int): Double? {
            val series = values[sign] ?: return null
            if (at + (before.firstOrNull() ?: 0) < first || at + maxOf(length - 1, after.lastOrNull() ?: 0) > today) return null
            fun mean(offsets: List<Int>, least: Int, free: Boolean): Double? {
                var sum = 0
                var count = 0
                for (offset in offsets) {
                    val day = at + offset
                    if (free && busy[day]) continue
                    sum += series.getOrNull(day) ?: continue
                    count++
                }
                return if (count >= least) sum.toDouble() / count else null
            }
            val own = days.getValue(sign)
            val during = mean(own, least(own.size), free = false) ?: return null
            val left = mean(before, MIN_SIDE, free = true) ?: return null
            val right = mean(after, MIN_SIDE, free = true) ?: return null
            return (during - (left + right) / 2) * sign.worse
        }

        private fun least(days: Int): Int = kotlin.math.ceil(MIN_FILLED * days - 1e-9).toInt()

        /** The trial by the yardstick of all other places; null if there are too few of them. */
        fun measure(signs: List<Sign>): Measured? {
            val free = (first..today).filter { at -> (at until at + length).all { it < size && !busy[it] } }
            val others = free.mapNotNull { at -> signs.map { difference(it, at) ?: return@mapNotNull null } }
            if (others.size < MIN_PLACES) return null
            val scale = signs.withIndex().map { (i, sign) ->
                // As if there had been a few days more on which the sign differed: one that hardly ever does tells little.
                sqrt((others.sumOf { it[i] * it[i] } + RARE_DAYS / days.getValue(sign).size) / (others.size + length))
            }
            fun total(differences: List<Double>) = differences.indices.sumOf { differences[it] / scale[it] }
            val spread = sqrt(others.sumOf { total(it) * total(it) } / others.size)
            val own = signs.map { difference(it, start)!! }
            return Measured(
                total = if (spread > 0) total(own) / spread else 0.0,
                single = signs.withIndex().associate { (i, sign) -> sign to own[i] / scale[i] },
                df = max(MIN_DF, (others.size / (1.5 * length)).roundToInt()),
            )
        }
    }

    /** The free days before and after [trial] that lie in the calendar, which begins with the day [from]. */
    private fun sides(trial: TrialSpan, from: Int = first): Pair<List<Int>, List<Int>> {
        val last = trial.last ?: trial.end
        // The next trial ends the time after this one, although its days are still to come.
        fun free(day: Int) = day >= from && (day >= size || !busy[day])
        val next = ((last + GAP + 1) until size).firstOrNull { busy[it] } ?: Int.MAX_VALUE
        return ((trial.start - SIDE) until trial.start).filter(::free) to ((last + GAP + 1)..(last + GAP + SIDE)).filter { it < next }
    }

    companion object {
        const val AFTER = 1

        /** Left out after a trial, so that nothing of it is among the usual days. */
        const val GAP = 1

        /** Days compared on each side. */
        const val SIDE = 14
        private const val MIN_SIDE = 5

        /** Of the days; with a stricter limit one evening without an answer would spoil a trial of three days. */
        private const val MIN_FILLED = 2.0 / 3
        private const val MIN_PLACES = 25
        private const val MIN_DF = 3
        private const val RARE_DAYS = 6.0
        private const val ALPHA = 0.05
        private const val LEADING = 1.5
        private val ENERGY_ONLY = listOf(Sign.ENERGY)
    }
}
