package com.mcas.server.api

import com.mcas.core.service.EntryService
import com.mcas.core.service.WriteContext
import com.mcas.core.service.Validation
import com.mcas.core.service.toScheduleDto
import com.mcas.core.api.badRequest
import com.mcas.core.api.conflict
import com.mcas.core.api.ErrorCodes
import com.mcas.core.store.string
import com.mcas.server.analysis.AnalysisService
import com.mcas.server.analysis.Regimens
import com.mcas.server.analysis.Stats
import com.mcas.server.db.Database
import com.mcas.server.db.Ids
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.query
import com.mcas.core.store.Sql
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleSuggestionDto

/** Therapy phases: one row per stretch of a regular medication with a fixed dose. */
class ScheduleService(private val db: Database, private val store: RowStore, private val entries: EntryService) {

    fun list(): List<ScheduleDto> = db.read { conn ->
        store.list(conn, Tables.medicationSchedules, "deleted = 0", orderBy = "startDate, rowid").map { it.toScheduleDto() }
    }

    fun create(input: ScheduleInput): ScheduleDto {
        val values = values(input)
        return entries.create(Tables.medicationSchedules, values, prepare = { conn, _ ->
            checkOverlap(conn, values, exceptId = null)
            emptyMap()
        }, id = input.id, createdAt = input.createdAt) { it.toScheduleDto() }
    }

    fun update(id: String, input: ScheduleInput): ScheduleDto {
        val values = values(input)
        return entries.update(Tables.medicationSchedules, id, input.baseRev, values, prepare = { conn, _ ->
            checkOverlap(conn, values, exceptId = id)
            emptyMap()
        }) { it.toScheduleDto() }
    }

    /** Dose change from [ScheduleChangeInput.date]: ends the phase the day before and starts the next one, atomically. */
    fun change(id: String, input: ScheduleChangeInput): ScheduleDto {
        val date = Validation.date(input.date)
        val dose = Validation.range(input.dose, "dose", 0.0, 1_000_000.0)
        val timesPerDay = Validation.range(input.timesPerDay?.toLong(), "timesPerDay", 1, 24)
        val rampUpDays = Validation.range(input.rampUpDays?.toLong(), "rampUpDays", 0, 180)
        val comment = Validation.text(input.comment, "comment", COMMENT_MAX)
        val newId = input.newId?.also { if (!com.mcas.core.Ids.isValid(it)) badRequest("validation", "newId must be a lowercase UUID") }
        return db.write { conn ->
            // A repeated change: the new phase exists already (the old one has a new rev by now). It must be the phase
            // this change makes, or the id was used for something else.
            newId?.let { store.get(conn, Tables.medicationSchedules, it) }?.let { repeated ->
                if (repeated.deleted) conflict(ErrorCodes.DELETED, "the phase $newId was deleted")
                val spec = Tables.medicationSchedules
                val expected = mapOf(
                    "medicationDefId" to store.get(conn, spec, id)?.data?.get("medicationDefId"),
                    "startDate" to date,
                    "dose" to dose,
                    "timesPerDay" to timesPerDay,
                    "rampUpDays" to rampUpDays,
                    "comment" to comment,
                )
                val same = expected.all { (field, value) ->
                    val stored = value?.let { v -> spec.colByName[field]?.let { Values.coerce(it, v) } ?: v }
                    Values.same(stored, repeated.data[field])
                }
                if (!same) conflict(ErrorCodes.ID_CONFLICT, "medication_schedules/$newId exists with other content")
                return@write repeated.toScheduleDto()
            }
            val current = entries.requireCurrent(conn, Tables.medicationSchedules, id, input.baseRev)
            val start = current.data["startDate"] as String
            val end = current.data["endDate"] as String?
            if (date <= start) badRequest("validation", "the change must come after the phase start")
            if (end != null && date > end) badRequest("validation", "the change must lie within the phase")
            val now = store.now()
            val ended = LinkedHashMap(current.data)
            ended["endDate"] = LocalDate.parse(date).minusDays(1).toString()
            ended["updatedAt"] = maxOf(now, current.updatedAt + 1)
            store.put(conn, Tables.medicationSchedules, ended, WriteContext.current.source)
            val phaseId = newId ?: Ids.newId()
            val data = Values.complete(
                Tables.medicationSchedules,
                mapOf(
                    "id" to phaseId,
                    "medicationDefId" to current.data["medicationDefId"],
                    "startDate" to date,
                    "endDate" to end,
                    "dose" to dose,
                    "timesPerDay" to timesPerDay,
                    "rampUpDays" to rampUpDays,
                    "comment" to comment,
                    "createdAt" to now,
                    "updatedAt" to now,
                ),
                null,
                now,
            )
            store.put(conn, Tables.medicationSchedules, data, WriteContext.current.source)
            store.get(conn, Tables.medicationSchedules, phaseId)!!.toScheduleDto()
        }
    }

    /**
     * Regular regimens found in the intake history (as the analysis estimates them) that no phase
     * covers yet. Nothing is created: the user adopts suggestions one by one.
     */
    fun suggestions(): List<ScheduleSuggestionDto> = db.read { conn ->
        val lastDataDay = AnalysisService.dataBounds(conn)?.second ?: return@read emptyList()
        val regular = conn.query("SELECT id FROM medication_defs WHERE deleted = 0 AND asNeeded = 0 AND COALESCE(kind, '') <> 'EMERGENCY'") {
            it.getString(1)
        }.toSet()
        val phases = store.list(conn, Tables.medicationSchedules, "deleted = 0").groupBy { it.data["medicationDefId"] as String }
        val intakes = HashMap<String, MutableList<Pair<LocalDate, Double?>>>()
        conn.query("SELECT medicationDefId, date, dose FROM medication_entries WHERE deleted = 0 ORDER BY date") { rs ->
            val medication = rs.string(1)
            if (medication in regular) {
                val dose = rs.getDouble(3).takeUnless { rs.wasNull() }
                intakes.getOrPut(medication) { mutableListOf() } += LocalDate.parse(rs.getString(2)) to dose
            }
        }
        intakes.flatMap { (medication, list) ->
            val origin = list.first().first
            val perDay = list.groupBy { it.first }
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
                val inRegimen = perDay.filterKeys { !it.isBefore(start) && !it.isAfter(last) }
                val counts = inRegimen.values.map { it.size.toDouble() }
                val doses = inRegimen.values.flatten().mapNotNull { it.second }
                ScheduleSuggestionDto(
                    medicationDefId = medication,
                    startDate = start.toString(),
                    endDate = end?.toString(),
                    timesPerDay = Stats.median(counts)?.roundToInt()?.coerceIn(1, 24),
                    dose = doses.groupingBy { it }.eachCount().maxWithOrNull(compareBy<Map.Entry<Double, Int>> { it.value }.thenBy { -it.key })?.key,
                    intakeDays = regimen.intakeDays,
                )
            }
        }.sortedWith(compareBy({ it.startDate }, { it.medicationDefId }))
    }

    private fun values(input: ScheduleInput): Row {
        val start = Validation.date(input.startDate, "startDate")
        val end = input.endDate?.let { Validation.date(it, "endDate") }
        if (end != null && end < start) badRequest("validation", "endDate must not be before startDate")
        return mapOf(
            "medicationDefId" to input.medicationDefId,
            "startDate" to start,
            "endDate" to end,
            "dose" to Validation.range(input.dose, "dose", 0.0, 1_000_000.0),
            "timesPerDay" to Validation.range(input.timesPerDay?.toLong(), "timesPerDay", 1, 24),
            "rampUpDays" to Validation.range(input.rampUpDays?.toLong(), "rampUpDays", 0, 180),
            "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
        )
    }

    /** Phases of one medication must not overlap: adherence and before/after need one plan per day. */
    private fun checkOverlap(conn: Sql, values: Row, exceptId: String?) {
        val start = values["startDate"] as String
        val end = values["endDate"] as String? ?: OPEN_END
        val others = store.list(
            conn,
            Tables.medicationSchedules,
            "deleted = 0 AND medicationDefId = ? AND id <> ?",
            listOf(values["medicationDefId"], exceptId ?: ""),
        )
        val clash = others.firstOrNull { other ->
            val otherStart = other.data["startDate"] as String
            val otherEnd = other.data["endDate"] as String? ?: OPEN_END
            start <= otherEnd && otherStart <= end
        }
        if (clash != null) conflict("schedule_overlap", "overlaps the phase from ${clash.data["startDate"]}")
    }

    companion object {
        private const val COMMENT_MAX = 2000
        private const val OPEN_END = "9999-12-31"
    }
}
