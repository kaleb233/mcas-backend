package com.mcas.core.service

import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.toMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

/** What the person noted about one planned intake. */
data class IntakeException(val id: String, val date: LocalDate, val time: LocalTime, val taken: Boolean, val dose: Double?, val rev: Long) {
    /** As planned after all: nothing to tell. */
    val none: Boolean get() = taken && dose == null
}

/**
 * The intakes of the standing medication (ADR 0023). They are worked out from the phases and what the person noted, never
 * stored: no thousand entries a year, nothing to sync, and a corrected plan is right for the past, too.
 */
object StandingIntakes {
    /** A noted time still belongs to its intake after the plan was corrected by no more than this. */
    private const val SAME_INTAKE_MIN = 180

    /** The planned intakes that count from [from] to [to] (inclusive), by time; what lies ahead is among them. */
    fun between(conn: Sql, from: LocalDate, to: LocalDate, zone: ZoneId): List<StandingIntakeDto> {
        val rows = conn.query(
            "SELECT * FROM medication_schedules WHERE deleted = 0 AND countsFrom <> 0 AND startDate <= ? AND (endDate IS NULL OR endDate >= ?) ORDER BY startDate, rowid",
            to.toString(), from.toString(),
        ) { RowStore.toStored(Tables.medicationSchedules, it.toMap()) }
        if (rows.isEmpty()) return emptyList()
        val exceptions = conn.query("SELECT * FROM intake_exceptions WHERE deleted = 0 AND date BETWEEN ? AND ?", from.toString(), to.toString()) {
            RowStore.toStored(Tables.intakeExceptions, it.toMap())
        }.groupBy({ it.data["medicationDefId"] as String }, { it.toIntakeException() })
        return rows.groupBy { it.data["medicationDefId"] as String }
            .flatMap { (medication, phases) -> of(medication, phases.map { it.toPhase() }, exceptions[medication].orEmpty(), from, to, zone) }
            .sortedWith(compareBy({ it.timestamp }, { it.medicationDefId }))
    }

    /** The intakes of one medication. */
    fun of(medication: String, phases: List<Phase>, exceptions: List<IntakeException>, from: LocalDate, to: LocalDate, zone: ZoneId): List<StandingIntakeDto> {
        val noted = exceptions.groupBy { it.date }
        val out = ArrayList<StandingIntakeDto>()
        for (phase in SchedulePlan.untangle(phases)) {
            var day = maxOf(from, phase.start)
            while (day <= to && phase.covers(day)) {
                val intakes = phase.counting(day, zone)
                val different = match(intakes.map { it.first }, noted[day].orEmpty())
                for ((time, at) in intakes) {
                    val exception = different[time]
                    out += StandingIntakeDto(
                        medicationDefId = medication, scheduleId = phase.id!!, date = day.toString(), time = time.toString(), timestamp = at,
                        taken = exception?.taken ?: true,
                        dose = if (exception?.taken == false) null else exception?.dose ?: phase.dose,
                        plannedDose = phase.dose,
                        notedTime = (exception?.time ?: time).toString(),
                        rev = exception?.rev ?: 0,
                    )
                }
                day = day.plusDays(1)
            }
        }
        return out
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

internal fun Stored.toIntakeException() = IntakeException(
    id = id,
    date = LocalDate.parse(data["date"] as String),
    time = LocalTime.parse(data["time"] as String),
    taken = data["taken"] as Boolean,
    dose = (data["dose"] as Number?)?.toDouble(),
    rev = rev,
)
