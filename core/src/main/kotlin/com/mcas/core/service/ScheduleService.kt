package com.mcas.core.service

import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.IntakeExceptionDto
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.api.badRequest
import com.mcas.core.api.conflict
import com.mcas.core.api.notFound
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.queryOne
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Regular medication: one row per phase, a stretch of days with a fixed dose and, for the standing medication
 * (ADR 0023), clock times that count without an entry. [SchedulePlan] says what a change makes of the phases; here it is
 * checked and saved as a whole. Never proposes a dose.
 */
class ScheduleService(private val db: SqlDatabase, private val store: RowStore, private val entries: EntryService, private val zone: ZoneId) {
    private val spec = Tables.medicationSchedules
    private val exceptions = Tables.intakeExceptions

    fun list(): List<ScheduleDto> = db.read { conn -> store.list(conn, spec, "deleted = 0", orderBy = "startDate, rowid").map { it.toScheduleDto() } }

    fun create(input: ScheduleInput): ScheduleDto {
        val values = values(input, null)
        return entries.create(spec, values, prepare = { conn, _ ->
            checkOverlap(conn, values, exceptId = null)
            emptyMap()
        }, id = input.id, createdAt = input.createdAt) { it.toScheduleDto() }
    }

    fun update(id: String, input: ScheduleInput): ScheduleDto {
        // Fields that older clients do not know keep their value (ADR 0020).
        val values = values(input, db.read { store.get(it, spec, id) })
        return entries.update(spec, id, input.baseRev, values, prepare = { conn, _ ->
            checkOverlap(conn, values, exceptId = id)
            emptyMap()
        }) { it.toScheduleDto() }
    }

    /** Another dose, other times or another rhythm from a day on, for good or up to a day: the phases around it follow. */
    fun change(id: String, input: ScheduleChangeInput): ScheduleDto {
        val from = LocalDate.parse(Validation.date(input.date))
        val until = input.until?.let { LocalDate.parse(Validation.date(it, "until")) }
        if (until != null && until < from) badRequest(ErrorCodes.VALIDATION, "until must not be before date")
        val newId = newId(input.newId, "newId")
        val returnId = newId(input.returnId, "returnId")
        return db.write { conn ->
            val old = store.get(conn, spec, id)?.toPhase()
            fun changed(phase: Phase) = phase.copy(
                dose = Validation.range(input.dose, "dose", Rules.DOSE),
                times = input.times?.let(Validation::clockTimes) ?: phase.times,
                everyDays = Validation.range(input.everyDays?.toLong(), "everyDays", Rules.EVERY_DAYS)?.toInt() ?: phase.everyDays,
                rampUpDays = Validation.range(input.rampUpDays?.toLong(), "rampUpDays", Rules.RAMP_UP_DAYS)?.toInt(),
                comment = Validation.text(input.comment, "comment", Rules.COMMENT_MAX),
            ).let { it.copy(timesPerDay = perDay(it.times, input.timesPerDay)) }
            // A repeated change: the new phase exists already (the old one has a new rev by now). It must be the phase
            // this change makes, or the id was used for something else.
            newId?.let { store.get(conn, spec, it) }?.let { repeated ->
                if (repeated.deleted) conflict(ErrorCodes.DELETED, "the phase $newId was deleted")
                val phase = repeated.toPhase()
                val same = old != null && repeated.data["medicationDefId"] == store.get(conn, spec, id)!!.data["medicationDefId"] &&
                    phase.start >= from && changed(phase).let { it.dose == phase.dose && it.times == phase.times && it.timesPerDay == phase.timesPerDay &&
                        it.everyDays == phase.everyDays && it.rampUpDays == phase.rampUpDays && it.comment == phase.comment } && (until == null || phase.end == until)
                if (!same) conflict(ErrorCodes.ID_CONFLICT, "medication_schedules/$newId exists with other content")
                return@write repeated.toScheduleDto()
            }
            val current = entries.requireCurrent(conn, spec, id, input.baseRev)
            val base = current.toPhase()
            if (from <= base.start) badRequest(ErrorCodes.VALIDATION, "the change must come after the phase start")
            if (base.end != null && from > base.end) badRequest(ErrorCodes.VALIDATION, "the change must lie within the phase")
            val medication = current.data["medicationDefId"] as String
            val before = phases(conn, medication)
            val after = SchedulePlan.change(SchedulePlan.untangle(before.map { it.toPhase() }), from, until, changed(base))
                ?: badRequest(ErrorCodes.VALIDATION, "nothing is taken in that time")
            save(conn, medication, before, after, listOf(newId, returnId))
            // The one that starts the change. Mostly it is new; where two sides have planned the same days, another phase may have begun that very day.
            phases(conn, medication).map { it.toScheduleDto() }.first { LocalDate.parse(it.startDate) >= from }
        }
    }

    /**
     * Deletes a phase that was never true, and with it what was noted about days no other phase covers: notes are about
     * planned intakes. A medication that was really taken is stopped instead.
     */
    fun delete(id: String, baseRev: Long?) = db.write { conn ->
        if (!entries.startDelete(conn, spec, id, baseRev)) return@write
        val medication = store.get(conn, spec, id)!!.data["medicationDefId"] as String
        store.tombstone(conn, spec, id, WriteContext.current.source)
        forget(conn, medication) { true }
    }

    /** Switches [medication] off; answers with its phases. */
    fun stop(medication: String, input: ScheduleStopInput): List<ScheduleDto> {
        val at = moment(input.at)
        val resumeOn = input.resumeOn?.let { LocalDate.parse(Validation.date(it, "resumeOn")) }
        if (resumeOn != null && resumeOn <= SchedulePlan.date(at, zone)) badRequest(ErrorCodes.VALIDATION, "resumeOn must be a later day")
        if (resumeOn != null && input.ended) badRequest(ErrorCodes.VALIDATION, "what has ended does not come back")
        return plan(medication, input.baseRev, input.newId) { conn, phases, plannedEnd ->
            val due = intakes(conn, medication, phases, SchedulePlan.date(at, zone)).takeIf { day -> day.any { it.trialId != null } }?.map { it.timestamp }
            SchedulePlan.stop(phases, at, resumeOn, input.ended, zone, plannedEnd, due) ?: badRequest(ErrorCodes.VALIDATION, "nothing is taken in that time")
        }
    }

    /** Switches [medication] on again; answers with its phases. */
    fun resume(medication: String, input: ScheduleResumeInput): List<ScheduleDto> {
        val at = moment(input.at)
        return plan(medication, input.baseRev, input.newId) { conn, phases, plannedEnd ->
            val after = SchedulePlan.resume(phases, at, zone, plannedEnd)
            SchedulePlan.offSince(phases, after)?.let { off ->
                val missed = intakes(conn, medication, after, SchedulePlan.date(off, zone)).filter { it.timestamp in off until at }
                for (intake in missed) leaveOut(conn, medication, LocalDate.parse(intake.date), LocalTime.parse(intake.time))
            }
            after
        }
    }

    /**
     * Notes that a planned intake went differently, or as planned after all. Whether it is (still) planned does not matter
     * here; that shows when the intakes are worked out.
     */
    fun note(input: IntakeExceptionInput): IntakeExceptionDto {
        val date = Validation.date(input.date)
        val time = Validation.clockTime(input.time, "time")
        val dose = if (input.taken) Validation.range(input.dose, "dose", Rules.DOSE) else null
        var values: Row = mapOf("taken" to input.taken, "dose" to dose)
        return db.write { conn ->
            val context = WriteContext.current
            val current = store.get(conn, exceptions, Ids.intakeId(input.medicationDefId, date, time.toString()))
            // A deleted note starts over; only a syncing phone names its deletion.
            val live = current?.takeUnless { it.deleted && !context.revive }
            if (input.baseRev != (live?.rev ?: 0L)) {
                // Taken and dose belong together, so nothing is merged: a phone that syncs asks, everyone else looks again.
                val clash = context.clash
                if (clash == null || live == null) conflict(ErrorCodes.STALE, "changed in the meantime, reload")
                val seen = if (input.baseRev == 0L) NOTHING else store.snapshotAt(conn, exceptions.name, live.id, input.baseRev) ?: conflict(ErrorCodes.STALE, "unknown baseRev, reload")
                val merged = clash.merge(conn, exceptions, seen, live, values)
                values = values.keys.associateWith { merged[it] }
            }
            // Otherwise the row gets a new rev even so: a syncing phone needs it to know that an older change cannot arrive any more.
            if (context.merge && live != null && !live.deleted && values.all { (field, value) -> Values.same(value, live.data[field]) }) return@write live.toIntakeExceptionDto()
            note(conn, input.medicationDefId, date, time, values).toIntakeExceptionDto()
        }
    }

    private fun note(conn: Sql, medication: String, date: String, time: LocalTime, values: Row): Stored {
        val alive = conn.queryOne("SELECT 1 FROM medication_defs WHERE id = ? AND deleted = 0", medication) { true } == true
        if (!alive) badRequest(ErrorCodes.VALIDATION, "medicationDefId $medication does not exist")
        val now = store.now()
        val id = Ids.intakeId(medication, date, time.toString())
        val old = store.get(conn, exceptions, id)
        val key = mapOf("id" to id, "medicationDefId" to medication, "date" to date, "time" to time.toString(), "createdAt" to (old?.data?.get("createdAt") ?: now))
        store.put(conn, exceptions, Values.complete(exceptions, key + values + ("updatedAt" to maxOf(now, (old?.updatedAt ?: 0L) + 1)), null, now), WriteContext.current.source)
        return store.get(conn, exceptions, id)!!
    }

    /** The intakes of [day] as [phases] and what is tried that day plan them. */
    private fun intakes(conn: Sql, medication: String, phases: List<Phase>, day: LocalDate): List<StandingIntakeDto> =
        StandingIntakes.of(medication, phases, emptyList(), day, day, zone, Trials.withMedication(conn, day, day).filter { it.medicationDefId == medication })

    /** What was due while the medication was off was not taken, unless the person has noted something about it. */
    private fun leaveOut(conn: Sql, medication: String, day: LocalDate, time: LocalTime) {
        val noted = store.get(conn, exceptions, Ids.intakeId(medication, day.toString(), time.toString()))?.takeUnless { it.deleted }
        if (noted == null || noted.toIntakeException().none) note(conn, medication, day.toString(), time, mapOf("taken" to false, "dose" to null))
    }

    // ---- Phases as a whole ---------------------------------------------------------------

    /**
     * Lets [change] work out the phases of [medication] and saves them. If that changes nothing, somebody has done the same
     * already – or this very call has, and its answer got lost.
     */
    private fun plan(medication: String, baseRev: Long?, newId: String?, change: (Sql, List<Phase>, LocalDate?) -> List<Phase>): List<ScheduleDto> {
        val id = newId(newId, "newId")
        return db.write { conn ->
            val before = phases(conn, medication)
            if (before.isEmpty()) notFound("no phase of medication $medication")
            val phases = SchedulePlan.untangle(before.map { it.toPhase() })
            val after = change(conn, phases, plannedEnd(conn, phases))
            if (after != phases) {
                if (baseRev == null) badRequest(ErrorCodes.BASE_REV_REQUIRED, "baseRev is required")
                if (baseRev != before.maxOf { it.rev }) conflict(ErrorCodes.STALE, "changed in the meantime, reload")
                save(conn, medication, before, after, listOf(id))
            }
            phases(conn, medication).map { it.toScheduleDto() }
        }
    }

    /**
     * Deletes what was noted about intakes of [medication] on [days] for which nothing is planned any more, neither by a phase
     * nor by a trial: a note is about a planned intake.
     */
    internal fun forget(conn: Sql, medication: String, days: (LocalDate) -> Boolean) {
        val source = WriteContext.current.source
        val planned = phases(conn, medication).map { it.toPhase() }
        val tried = Trials.all(conn).filter { it.kind == Rules.Trials.MEDICATION && it.medicationDefId == medication }
        for (row in store.list(conn, exceptions, "deleted = 0 AND medicationDefId = ?", listOf(medication))) {
            val day = LocalDate.parse(row.data["date"] as String)
            if (days(day) && planned.none { it.covers(day) } && tried.none { it.covers(day) }) store.tombstone(conn, exceptions, row.id, source)
        }
    }

    /**
     * The last day that was planned before the medication was switched off. The phase only says how far it got, its history
     * has the rest; null if there was none or it is not known here.
     */
    private fun plannedEnd(conn: Sql, phases: List<Phase>): LocalDate? {
        val off = phases.lastOrNull { it.countsUntil != 0L } ?: return null
        val before = store.history(conn, spec.name, off.id!!).firstOrNull { ((it.snapshot["countsUntil"] as? JsonPrimitive)?.longOrNull ?: 0L) == 0L }
        return (before?.snapshot?.get("endDate") as? JsonPrimitive)?.contentOrNull?.let(LocalDate::parse)
    }

    private fun phases(conn: Sql, medication: String): List<Stored> =
        store.list(conn, spec, "deleted = 0 AND medicationDefId = ?", listOf(medication), "startDate, rowid")

    /** Turns the rows of [medication] into the phases [after]; new ones get their ids from [ids], in order (null: any). */
    private fun save(conn: Sql, medication: String, before: List<Stored>, after: List<Phase>, ids: List<String?>) {
        val source = WriteContext.current.source
        for (row in before) if (after.none { it.id == row.id }) store.tombstone(conn, spec, row.id, source)
        val left = ArrayDeque(ids)
        for (phase in after) {
            val values = values(phase)
            val row = before.find { it.id == phase.id }
            if (row == null) {
                entries.insert(conn, spec, values + ("medicationDefId" to medication), id = left.removeFirstOrNull())
            } else if (values.any { (field, value) -> !Values.same(value, row.data[field]) }) {
                store.put(conn, spec, row.data + values + mapOf("updatedAt" to maxOf(store.now(), row.updatedAt + 1)), source)
            }
        }
    }

    private fun values(phase: Phase): Row = mapOf(
        "startDate" to phase.start.toString(),
        "endDate" to phase.end?.toString(),
        "dose" to phase.dose,
        "timesPerDay" to phase.timesPerDay?.toLong(),
        "rampUpDays" to phase.rampUpDays?.toLong(),
        "comment" to phase.comment,
        "times" to clockJson(phase.times),
        "everyDays" to phase.everyDays.toLong(),
        "countsFrom" to phase.countsFrom,
        "countsUntil" to phase.countsUntil,
        "paused" to phase.paused,
    )

    // ---- Input ---------------------------------------------------------------------------

    private fun values(input: ScheduleInput, current: Stored?): Row {
        val start = Validation.date(input.startDate, "startDate")
        val end = input.endDate?.let { Validation.date(it, "endDate") }
        if (end != null && end < start) badRequest(ErrorCodes.VALIDATION, "endDate must not be before startDate")
        val times = input.times?.let(Validation::clockTimes) ?: current?.toPhase()?.times.orEmpty()
        return mapOf(
            "medicationDefId" to input.medicationDefId,
            "startDate" to start,
            "endDate" to end,
            "dose" to Validation.range(input.dose, "dose", Rules.DOSE),
            "timesPerDay" to perDay(times, input.timesPerDay)?.toLong(),
            "rampUpDays" to Validation.range(input.rampUpDays?.toLong(), "rampUpDays", Rules.RAMP_UP_DAYS),
            "comment" to Validation.text(input.comment, "comment", Rules.COMMENT_MAX),
            "times" to clockJson(times),
            "everyDays" to (Validation.range(input.everyDays?.toLong(), "everyDays", Rules.EVERY_DAYS) ?: current?.data?.get("everyDays") ?: 1L),
            "countsFrom" to (input.countsFrom?.let { moment(it, "countsFrom") } ?: current?.data?.get("countsFrom") ?: 0L),
            "countsUntil" to (input.countsUntil?.let { moment(it, "countsUntil") } ?: current?.data?.get("countsUntil") ?: 0L),
            "paused" to (input.paused ?: current?.data?.get("paused") ?: false),
        )
    }

    /** With clock times their number counts, whatever a client says. */
    private fun perDay(times: List<LocalTime>, given: Int?): Int? =
        if (times.isNotEmpty()) times.size else Validation.range(given?.toLong(), "timesPerDay", Rules.INTAKES_PER_DAY)?.toInt()

    /** 0 is "never" or "not"; anything else a moment. */
    private fun moment(value: Long, field: String): Long = if (value == 0L) 0L else Validation.timestamp(value, field)

    private fun moment(at: Long?): Long {
        val now = store.now()
        return at?.let { Validation.range(it, "at", Rules.TIMESTAMP.first, now + Rules.MAX_CLOCK_SKEW_MS) } ?: now
    }

    private fun newId(id: String?, field: String): String? =
        id?.also { if (!Ids.isValid(it)) badRequest(ErrorCodes.VALIDATION, "$field must be a lowercase UUID") }

    /** Phases of one medication must not overlap: adherence and before/after need one plan per day. */
    private fun checkOverlap(conn: Sql, values: Row, exceptId: String?) {
        val start = values["startDate"] as String
        val end = values["endDate"] as String? ?: OPEN_END
        val others = store.list(conn, spec, "deleted = 0 AND medicationDefId = ? AND id <> ?", listOf(values["medicationDefId"], exceptId ?: ""))
        val clash = others.firstOrNull { other -> start <= (other.data["endDate"] as String? ?: OPEN_END) && other.data["startDate"] as String <= end }
        if (clash != null) conflict(ErrorCodes.SCHEDULE_OVERLAP, "overlaps the phase from ${clash.data["startDate"]}")
    }

    private companion object {
        const val OPEN_END = "9999-12-31"

        /** The note nobody has made yet. */
        val NOTHING: Row = mapOf("taken" to true, "dose" to null)
    }
}
