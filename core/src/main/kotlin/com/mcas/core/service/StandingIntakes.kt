package com.mcas.core.service

import com.mcas.core.Rules
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.toMap
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/** What the person noted about one planned intake. */
data class IntakeException(val id: String, val date: LocalDate, val time: LocalTime, val taken: Boolean, val dose: Double?, val rev: Long) {
    /** As planned after all: nothing to tell. */
    val none: Boolean get() = taken && dose == null
}

/**
 * The intakes of the standing medication (ADR 0023). They are worked out from the phases, the trials beside them (ADR 0025)
 * and what the person noted, never stored: no thousand entries a year, nothing to sync, and a corrected plan is right for
 * the past, too.
 */
object StandingIntakes {
    /** A noted time still belongs to its intake after the plan was corrected by no more than this. */
    private const val SAME_INTAKE_MIN = 180

    /** The planned intakes that count from [from] to [to] (inclusive), by time; what lies ahead is among them. */
    fun between(conn: Sql, from: LocalDate, to: LocalDate, zone: ZoneId): List<StandingIntakeDto> {
        val phases = conn.query(
            "SELECT * FROM medication_schedules WHERE deleted = 0 AND countsFrom <> 0 AND startDate <= ? AND (endDate IS NULL OR endDate >= ?) ORDER BY startDate, rowid",
            to.toString(), from.toString(),
        ) { RowStore.toStored(Tables.medicationSchedules, it.toMap()) }.groupBy({ it.data["medicationDefId"] as String }, { it.toPhase() })
        val trials = Trials.withMedication(conn, from, to).groupBy { it.medicationDefId!! }
        val medications = phases.keys + trials.keys
        if (medications.isEmpty()) return emptyList()
        val exceptions = conn.query("SELECT * FROM intake_exceptions WHERE deleted = 0 AND date BETWEEN ? AND ?", from.toString(), to.toString()) {
            RowStore.toStored(Tables.intakeExceptions, it.toMap())
        }.groupBy({ it.data["medicationDefId"] as String }, { it.toIntakeException() })
        return medications.flatMap { of(it, phases[it].orEmpty(), exceptions[it].orEmpty(), from, to, zone, trials[it].orEmpty()) }
            .sortedWith(compareBy({ it.timestamp }, { it.medicationDefId }))
    }

    /** The phases of [medication] without overlaps, whether their intakes count without an entry or not. */
    fun plan(conn: Sql, medication: String): List<Phase> = SchedulePlan.untangle(
        conn.query("SELECT * FROM medication_schedules WHERE deleted = 0 AND medicationDefId = ? ORDER BY startDate, rowid", medication) {
            RowStore.toStored(Tables.medicationSchedules, it.toMap()).toPhase()
        },
    )

    /** The intakes of one medication; [trials] are those with it, the latest last. */
    fun of(
        medication: String,
        phases: List<Phase>,
        exceptions: List<IntakeException>,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId,
        trials: List<Trial> = emptyList(),
    ): List<StandingIntakeDto> {
        val noted = exceptions.groupBy { it.date }
        val plan = SchedulePlan.untangle(phases)
        val first = (plan.map { it.start } + trials.map { it.start }).minOrNull() ?: return emptyList()
        return generateSequence(maxOf(from, first)) { it.plusDays(1) }.takeWhile { it <= to }.flatMap { day ->
            val phase = plan.find { it.covers(day) }
            val trial = trials.lastOrNull { it.covers(day) && day !in it.skipped }
            val usual = phase?.counting(day, zone).orEmpty().map { (time, at) -> Planned(time, at, phase!!.dose, phase.id!!) }
            val intakes = (if (trial == null) usual else tried(trial, day, phase, usual, zone)).sortedBy { it.at }
            val different = match(intakes.map { it.time }, noted[day].orEmpty())
            intakes.map { intake ->
                val exception = different[intake.time]
                StandingIntakeDto(
                    medicationDefId = medication, scheduleId = intake.scheduleId, date = day.toString(), time = intake.time.toString(), timestamp = intake.at,
                    taken = exception?.taken ?: true,
                    dose = if (exception?.taken == false) null else exception?.dose ?: intake.dose,
                    plannedDose = intake.dose,
                    notedTime = (exception?.time ?: intake.time).toString(),
                    rev = exception?.rev ?: 0,
                    trialId = intake.trialId,
                )
            }
        }.toList()
    }

    private data class Planned(val time: LocalTime, val at: Long, val dose: Double?, val scheduleId: String, val trialId: String? = null)

    /**
     * What is planned on [day] of a [trial], beside the [usual] of the [phase] that day belongs to: nothing if it is left out,
     * otherwise the tried dose instead, or a new medication on top. What was due before the trial began is as usual, and so is
     * what is due since it was ended.
     */
    private fun tried(trial: Trial, day: LocalDate, phase: Phase?, usual: List<Planned>, zone: ZoneId): List<Planned> {
        val time = trial.begins(zone) until trial.ends(zone)
        fun at(times: List<LocalTime>, scheduleId: String) = times.map { time -> Planned(time, day.atTime(time).atZone(zone).toInstant().toEpochMilli(), trial.dose, scheduleId, trial.id) }
        val instead = when (trial.kind) {
            Rules.Trials.OMIT -> emptyList()
            Rules.Trials.DOSE -> when {
                trial.times.isEmpty() -> usual.map { it.copy(dose = trial.dose, trialId = trial.id) }
                // At other times, but only as long as it is taken at all and counts without an entry.
                phase == null || !phase.standing || !phase.inRhythm(day) -> emptyList()
                else -> at(trial.times, phase.id!!).filter { it.at >= phase.countsFrom && (phase.countsUntil == 0L || it.at < phase.countsUntil) }
            }
            else -> if (trial.inRhythm(day)) at(trial.times, trial.id) else emptyList()
        }.filter { it.at in time }
        // Started after the last of its own times: it begins tomorrow, and what was still to come today is as usual.
        if (instead.isEmpty() && trial.kind == Rules.Trials.DOSE && trial.times.isNotEmpty() && day == trial.start && trial.beginsAt != null) return usual
        return usual.filter { it.at !in time } + instead
    }

    /**
     * Which note belongs to which of the planned [times] of a day: the one for that very time, otherwise the nearest one
     * left that says something. So a note survives a correction of the plan from 22:00 to 21:30.
     */
    fun match(times: List<LocalTime>, exceptions: List<IntakeException>): Map<LocalTime, IntakeException> {
        if (exceptions.isEmpty()) return emptyMap()
        val out = HashMap<LocalTime, IntakeException>()
        val left = ArrayList(exceptions)
        for (time in times) left.find { it.time == time }?.let {
            out[time] = it
            left -= it
        }
        left.removeAll { it.none }
        val open = times.filter { it !in out }.toMutableList()
        for ((time, exception) in open.flatMap { time -> left.map { time to it } }.sortedBy { (time, exception) -> distance(time, exception.time) }) {
            if (time !in open || exception !in left || distance(time, exception.time) > SAME_INTAKE_MIN) continue
            out[time] = exception
            open -= time
            left -= exception
        }
        return out
    }

    private fun distance(a: LocalTime, b: LocalTime): Int = abs(a.toSecondOfDay() - b.toSecondOfDay()) / 60
}

fun Stored.toPhase() = Phase(
    id = id,
    start = LocalDate.parse(data["startDate"] as String),
    end = (data["endDate"] as String?)?.let(LocalDate::parse),
    dose = (data["dose"] as Number?)?.toDouble(),
    times = clockTimes().map(LocalTime::parse),
    timesPerDay = (data["timesPerDay"] as Number?)?.toInt(),
    everyDays = (data["everyDays"] as Number).toInt(),
    rampUpDays = (data["rampUpDays"] as Number?)?.toInt(),
    comment = data["comment"] as String?,
    countsFrom = (data["countsFrom"] as Number).toLong(),
    countsUntil = (data["countsUntil"] as Number).toLong(),
    paused = data["paused"] as Boolean,
)

internal fun Stored.clockTimes(): List<String> = (data["times"] as JsonArray).map { it.jsonPrimitive.content }

/** Clock times as they are stored. */
internal fun clockJson(times: List<LocalTime>) = JsonArray(times.map { JsonPrimitive(it.toString()) })

internal fun Stored.toIntakeException() = IntakeException(
    id = id,
    date = LocalDate.parse(data["date"] as String),
    time = LocalTime.parse(data["time"] as String),
    taken = data["taken"] as Boolean,
    dose = (data["dose"] as Number?)?.toDouble(),
    rev = rev,
)
