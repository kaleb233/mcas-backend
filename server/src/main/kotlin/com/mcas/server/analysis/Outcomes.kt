package com.mcas.server.analysis

import com.mcas.core.analysis.Reaction
import com.mcas.core.analysis.Reactions

/**
 * Reaction onsets of one arrangement (the real one or a day-shifted copy) and the reaction
 * phases around them:
 * - active: from onset until the reaction is over (≥ 6 h, episodes until 2 h after their end).
 *   Nothing eaten or done then is analysed – it would be part of the reaction itself.
 * - recent: the 24 h after an onset. Mast cells are primed and people eat differently, so
 *   exposures in this phase are only compared with other exposures in this phase.
 */
class Outcomes private constructor(
    val onsets: LongArray,
    /** Index into the reaction list for each onset (to look details up). */
    val reactionIndex: IntArray,
    private val active: Intervals,
    private val recent: Intervals,
) {
    /** Index of the first onset in (after, upTo], or -1. */
    fun first(after: Long, upTo: Long): Int {
        var lo = 0
        var hi = onsets.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (onsets[mid] <= after) lo = mid + 1 else hi = mid
        }
        return if (lo < onsets.size && onsets[lo] <= upTo) lo else -1
    }

    fun any(after: Long, upTo: Long) = first(after, upTo) >= 0

    fun active(time: Long) = active.contains(time)

    fun recent(time: Long) = recent.contains(time)

    private class Intervals(starts: LongArray, lengths: LongArray) {
        private val start: LongArray
        private val end: LongArray

        init {
            val order = starts.indices.sortedBy { starts[it] }
            val mergedStart = ArrayList<Long>()
            val mergedEnd = ArrayList<Long>()
            for (i in order) {
                val from = starts[i]
                val to = from + lengths[i]
                if (mergedEnd.isNotEmpty() && from <= mergedEnd.last()) {
                    if (to > mergedEnd.last()) mergedEnd[mergedEnd.size - 1] = to
                } else {
                    mergedStart += from
                    mergedEnd += to
                }
            }
            start = mergedStart.toLongArray()
            end = mergedEnd.toLongArray()
        }

        fun contains(time: Long): Boolean {
            var lo = 0
            var hi = start.size - 1
            var found = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (start[mid] <= time) {
                    found = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            return found >= 0 && time < end[found]
        }
    }

    companion object {
        const val ACTIVE_MS = 6 * Reactions.HOUR
        const val RECENT_MS = 24 * Reactions.HOUR

        fun of(starts: LongArray, activeLengths: LongArray): Outcomes {
            val order = starts.indices.sortedBy { starts[it] }
            return Outcomes(
                onsets = LongArray(order.size) { starts[order[it]] },
                reactionIndex = IntArray(order.size) { order[it] },
                active = Intervals(starts, activeLengths),
                recent = Intervals(starts, LongArray(starts.size) { maxOf(RECENT_MS, activeLengths[it]) }),
            )
        }
    }
}

/**
 * Builds [Outcomes] for the real reactions and for copies moved by whole observed days (cyclic,
 * clock time kept). Moving keeps the clock-time pattern and the clustering of reactions but breaks
 * any link to what was eaten or done, which makes it the reference for "chance". Only observed
 * days count as steps, so gaps without entries do not swallow moved reactions.
 */
class ReactionShifter(private val data: AnalysisData, val reactions: List<Reaction>) {
    private val observed = ObservedDays(data)
    private val day = IntArray(reactions.size) { data.dayOf(reactions[it].start) }
    private val offset = LongArray(reactions.size) { reactions[it].start - data.dayStart[day[it]] }
    private val activeLength = LongArray(reactions.size) { i -> activeLength(data, reactions[i]) }

    /** Number of distinct shifts the data allows. */
    val span: Int get() = observed.count

    fun outcomes(shiftDays: Int): Outcomes {
        val starts = LongArray(reactions.size) { i -> data.dayStart[observed.shift(day[i], shiftDays)] + offset[i] }
        return Outcomes.of(starts, activeLength)
    }

    companion object {
        const val MIN_SHIFT = 7
        const val MAX_SHIFTS = 199
        const val MIN_SHIFTS = 19

        fun activeLength(data: AnalysisData, reaction: Reaction): Long {
            val lastEvent = reaction.events.maxOf { it.time }
            val episodeEnd = reaction.episodeId?.let { id ->
                data.episodes.firstOrNull { it.id == id }?.let { (it.end ?: (it.start + Reactions.OPEN_EPISODE_MS)) + Reactions.EPISODE_TAIL_MS }
            } ?: 0L
            return maxOf(Outcomes.ACTIVE_MS, lastEvent - reaction.start, episodeEnd - reaction.start)
        }

        /** Shift sizes 7 … days−7, evenly thinned to at most [MAX_SHIFTS]. */
        fun shifts(days: Int): List<Int> {
            val all = (MIN_SHIFT..days - MIN_SHIFT).toList()
            if (all.size <= MAX_SHIFTS) return all
            return (0 until MAX_SHIFTS).map { all[(it.toLong() * (all.size - 1) / (MAX_SHIFTS - 1)).toInt()] }.distinct()
        }
    }
}

/** Maps days to their rank among observed days, so shifts step over gaps without entries. */
class ObservedDays(data: AnalysisData) {
    private val days = (0 until data.days).filter { data.observed[it] }.toIntArray()
    private val rank = IntArray(data.days) { -1 }.also { ranks -> days.forEachIndexed { index, day -> ranks[day] = index } }
    private val calendar = data.days

    val count: Int get() = days.size

    /** The day [shift] observed days after [day] (cyclic); unobserved days move on the calendar. */
    fun shift(day: Int, shift: Int): Int {
        if (day !in rank.indices) return day
        val position = rank[day]
        if (position < 0 || days.isEmpty()) return Math.floorMod(day + shift, calendar)
        return days[Math.floorMod(position + shift, days.size)]
    }
}
