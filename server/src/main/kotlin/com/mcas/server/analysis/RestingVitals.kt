package com.mcas.server.analysis

import com.mcas.core.api.DayVitalsDto
import com.mcas.core.store.string
import com.mcas.core.store.query
import com.mcas.core.store.Sql

data class VitalObs(
    val id: String,
    val date: String,
    val time: Long,
    val position: String,
    val heartRate: Int?,
    val systolic: Int?,
    val diastolic: Int?,
    val spo2: Int?,
)

/**
 * Resting values: per day and body position the median of the measurements that were not taken during a
 * reaction – a pulse measured because of a flare is no resting pulse. Derived on every read, never stored.
 * Stand test readings are no vital entries and never part of it.
 */
object RestingVitals {
    /** Also the tie-break order for the primary position. */
    val POSITIONS = com.mcas.core.Rules.VITAL_POSITIONS

    /** A symptom without a duration counts as lasting one hour for "during a reaction". */
    const val UNDATED_EVENT_MS = Reactions.HOUR

    fun load(conn: Sql, from: String, to: String): List<VitalObs> = conn.query(
        """
        SELECT id, date, timestamp, position, heartRate, systolic, diastolic, spo2
        FROM vital_entries WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY timestamp, rowid
        """.trimIndent(),
        from, to,
    ) { rs ->
        fun int(i: Int) = rs.getInt(i).takeUnless { rs.wasNull() }
        VitalObs(rs.string(1), rs.string(2), rs.getLong(3), rs.string(4), int(5), int(6), int(7), int(8))
    }

    /** Reaction stretches as for every reaction: symptoms from severity 2, live SYMPTOM tags and episodes. */
    fun reactionWindows(events: List<ReactionEvent>, episodes: List<EpisodeSpan>): List<ReactionWindow> =
        Reactions.windows(events.filter { it.source != ReactionSource.SYMPTOM || it.severity >= 2 }, episodes, UNDATED_EVENT_MS)

    fun duringReaction(time: Long, windows: List<ReactionWindow>): Boolean = windows.any { it.contains(time) }

    /** Date → resting values per position that has measurements that day. */
    fun daily(vitals: List<VitalObs>, windows: List<ReactionWindow>): Map<String, List<DayVitalsDto>> =
        vitals.groupBy { it.date }.mapValues { (_, entries) ->
            entries.groupBy { it.position }.map { (position, list) ->
                val (during, resting) = list.partition { duringReaction(it.time, windows) }
                DayVitalsDto(
                    position = position,
                    heartRate = median(resting.mapNotNull { it.heartRate }),
                    systolic = median(resting.mapNotNull { it.systolic }),
                    diastolic = median(resting.mapNotNull { it.diastolic }),
                    spo2 = median(resting.mapNotNull { it.spo2 }),
                    count = resting.size,
                    duringReaction = during.size,
                )
            }.sortedBy { POSITIONS.indexOf(it.position) }
        }

    /** The position with the most days of resting values; ties go to sitting, then lying. */
    fun primaryPosition(days: Collection<List<DayVitalsDto>>): String? {
        val counts = POSITIONS.associateWith { position -> days.count { day -> day.any { it.position == position && it.count > 0 } } }
        val best = counts.values.max()
        return if (best == 0) null else POSITIONS.first { counts[it] == best }
    }

    fun median(values: List<Int>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}
