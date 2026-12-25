package com.mcas.server.api

import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.store.RowStore
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.string
import com.mcas.server.analysis.AnalysisService
import com.mcas.server.analysis.Regimens
import com.mcas.server.analysis.Stats
import com.mcas.server.db.Database
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Regular regimens found in the intake history (as the analysis estimates them) that no phase covers yet. Only proposals
 * to adopt what the person has been doing: nothing is created, and nothing suggests taking anything else.
 */
class ScheduleSuggestions(private val db: Database, private val store: RowStore, private val zone: ZoneId) {
    private class Taken(val date: LocalDate, val minute: Int, val dose: Double?)

    fun list(): List<ScheduleSuggestionDto> = db.read { conn ->
        val lastDataDay = AnalysisService.dataBounds(conn)?.second ?: return@read emptyList()
        val regular = conn.query("SELECT id FROM medication_defs WHERE deleted = 0 AND asNeeded = 0 AND COALESCE(kind, '') <> 'EMERGENCY'") {
            it.getString(1)
        }.toSet()
        val phases = store.list(conn, Tables.medicationSchedules, "deleted = 0").groupBy { it.data["medicationDefId"] as String }
        val intakes = HashMap<String, MutableList<Taken>>()
        conn.query("SELECT medicationDefId, date, dose, timestamp FROM medication_entries WHERE deleted = 0 ORDER BY date, timestamp") { rs ->
            val medication = rs.string(1)
            if (medication in regular) {
                val dose = rs.getDouble(3).takeUnless { rs.wasNull() }
                val time = Instant.ofEpochMilli(rs.getLong(4)).atZone(zone).toLocalTime()
                intakes.getOrPut(medication) { mutableListOf() } += Taken(LocalDate.parse(rs.getString(2)), time.toSecondOfDay() / 60, dose)
            }
        }
        intakes.flatMap { (medication, list) ->
            val origin = list.first().date
            val perDay = list.groupBy { it.date }
            val days = perDay.keys.map { ChronoUnit.DAYS.between(origin, it).toInt() }.sorted()
            Regimens.segments(days).mapNotNull { regimen ->
                val start = origin.plusDays(regimen.first.toLong())
                val last = origin.plusDays(regimen.last.toLong())
                val ongoing = !last.isBefore(lastDataDay.minusDays(Regimens.MAX_GAP.toLong()))
                val end = if (ongoing) null else last
                val covered = phases[medication].orEmpty().any { phase ->
                    val phaseStart = LocalDate.parse(phase.data["startDate"] as String)
                    val phaseEnd = (phase.data["endDate"] as String?)?.let(LocalDate::parse) ?: LocalDate.MAX
                    !phaseStart.isAfter(end ?: LocalDate.MAX) && !start.isAfter(phaseEnd)
                }
                if (covered) return@mapNotNull null
                val inRegimen = perDay.filterKeys { !it.isBefore(start) && !it.isAfter(last) }.values
                val timesPerDay = Stats.median(inRegimen.map { it.size.toDouble() })?.roundToInt()?.coerceIn(1, 24)
                val doses = inRegimen.flatten().mapNotNull { it.dose }
                ScheduleSuggestionDto(
                    medicationDefId = medication,
                    startDate = start.toString(),
                    endDate = end?.toString(),
                    timesPerDay = timesPerDay,
                    dose = doses.groupingBy { it }.eachCount().maxWithOrNull(compareBy<Map.Entry<Double, Int>> { it.value }.thenBy { -it.key })?.key,
                    intakeDays = regimen.intakeDays,
                    times = usualTimes(inRegimen.map { day -> day.map { it.minute } }, timesPerDay),
                )
            }
        }.sortedWith(compareBy({ it.startDate }, { it.medicationDefId }))
    }

    companion object {
        /** Half of the intakes lie closer to the usual time than this, or there is no usual time. */
        private const val MAX_SPREAD_MIN = 90.0
        private const val ROUND_MIN = 15

        /**
         * The usual clock times on the days with exactly [timesPerDay] intakes ([days]: minutes of the day, sorted), rounded
         * to quarters of an hour; empty where they vary too much to say.
         */
        fun usualTimes(days: List<List<Int>>, timesPerDay: Int?): List<String> {
            val typical = days.filter { it.size == timesPerDay }.map { it.sorted() }
            if (typical.isEmpty()) return emptyList()
            val times = typical.first().indices.map { index ->
                val minutes = typical.map { it[index].toDouble() }
                val usual = Stats.median(minutes)!!
                if (Stats.median(minutes.map { abs(it - usual) })!! > MAX_SPREAD_MIN) return emptyList()
                (usual / ROUND_MIN).roundToInt() * ROUND_MIN % (24 * 60)
            }
            return if (times.distinct().size < times.size) emptyList() else times.sorted().map { LocalTime.of(it / 60, it % 60).toString() }
        }
    }
}
