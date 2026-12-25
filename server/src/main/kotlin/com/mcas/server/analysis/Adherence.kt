package com.mcas.server.analysis

import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.service.Phase
import com.mcas.core.service.SchedulePlan
import com.mcas.core.service.StandingIntakes
import com.mcas.core.store.Sql
import com.mcas.core.store.query
import com.mcas.core.store.string
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One day of a phase: what was planned and what was taken. */
data class AdherenceDay(
    val date: LocalDate,
    val planned: Int,
    val taken: Int,
    /** Whether anything is known about this day; otherwise nothing counts as planned. */
    val logged: Boolean,
    /** Intakes that count without an entry, and planned ones the person left out (ADR 0023). */
    val assumed: Int = 0,
    val skipped: Int = 0,
)

data class AdherenceWeek(val start: LocalDate, val planned: Int, val taken: Int) {
    val ratio: Double? get() = if (planned > 0) taken.toDouble() / planned else null
}

/** The [days] of a phase and what they add up to; [extra] intakes are those beyond the plan of a day. */
class AdherenceResult(val days: List<AdherenceDay>, val extra: Int) {
    val weeks: List<AdherenceWeek> = days.chunked(BeforeAfter.WEEK).map { week -> AdherenceWeek(week.first().date, planned(week), taken(week)) }
    val planned: Int = planned(days)

    /** Taken intakes, capped at the plan per day. */
    val taken: Int = taken(days)
    val ratio: Double? = ratio(days)
    val last28Ratio: Double? = ratio(days.takeLast(28))
    val loggedDays: Int = days.count { it.logged }
    val unloggedDays: Int = days.size - loggedDays
    val assumed: Int = days.sumOf { it.assumed }
    val skipped: Int = days.sumOf { it.skipped }

    private fun planned(days: List<AdherenceDay>) = days.sumOf { it.planned }

    private fun taken(days: List<AdherenceDay>) = days.sumOf { minOf(it.taken, it.planned) }

    private fun ratio(days: List<AdherenceDay>): Double? = planned(days).let { if (it > 0) taken(days).toDouble() / it else null }
}

/**
 * What was taken in a stretch of days, to hold phases against: the entries, and the planned intakes of the standing
 * medication that were due by then.
 *
 * - Where intakes count without an entry, what is planned was taken unless the person noted something else, and an entry
 *   is one more. Before the medication was set up like this a missing entry says nothing, so these days stay out.
 * - Everywhere else entries count. A day without any medication entry is not logged rather than missed.
 */
class IntakeRecord private constructor(private val zone: ZoneId, entries: List<Entry>, due: List<StandingIntakeDto>) {
    private class Entry(val medication: String, val date: LocalDate, val time: Long)

    /** The entries by medication and day. */
    private val entries: Map<Pair<String, LocalDate>, List<Entry>> = entries.groupBy { it.medication to it.date }

    /** The planned intakes that count without an entry, by phase and day. */
    private val due: Map<Pair<String, LocalDate>, List<StandingIntakeDto>> = due.groupBy { it.scheduleId to LocalDate.parse(it.date) }

    /** Days with any medication entry. */
    private val logged: Set<LocalDate> = entries.map { it.date }.toSet()

    /** The adherence of [phase] of [medication] on its days from [from] to [to]. */
    fun adherence(medication: String, phase: Phase, from: LocalDate, to: LocalDate): AdherenceResult {
        val start = maxOf(phase.start, from)
        val end = minOf(phase.end ?: to, to)
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.map { day(medication, phase, it) }.toList()
        return AdherenceResult(days, extra = days.filter { it.logged && phase.timesPerDay != null }.sumOf { maxOf(0, it.taken - it.planned) })
    }

    fun day(medication: String, phase: Phase, date: LocalDate): AdherenceDay {
        val own = entries[medication to date].orEmpty()
        if (!phase.standing) {
            val isLogged = date in logged
            val inRhythm = ChronoUnit.DAYS.between(phase.start, date) % phase.everyDays == 0L
            return AdherenceDay(date, if (isLogged && inRhythm) phase.timesPerDay ?: 0 else 0, own.size, isLogged)
        }
        if (date < SchedulePlan.date(phase.countsFrom, zone)) return AdherenceDay(date, 0, own.size, logged = false)
        val intakes = due[phase.id to date].orEmpty()
        val skipped = intakes.count { !it.taken }
        val assumed = intakes.size - skipped
        return AdherenceDay(date, intakes.size, assumed + own.count { it.time >= phase.countsFrom }, true, assumed, skipped)
    }

    /** Whether more was taken on [date] than planned: an intake on top, or a higher dose. */
    fun beyondPlan(medication: String, phase: Phase, date: LocalDate): Boolean {
        if (phase.timesPerDay == null) return false
        val higher = due[phase.id to date].orEmpty().any { (it.dose ?: 0.0) > (it.plannedDose ?: Double.MAX_VALUE) }
        return higher || day(medication, phase, date).let { it.logged && it.taken > it.planned }
    }

    companion object {
        /** Everything from [from] to [to] up to the moment [now]. */
        fun load(conn: Sql, zone: ZoneId, from: LocalDate, to: LocalDate, now: Long) = IntakeRecord(
            zone,
            conn.query("SELECT medicationDefId, date, timestamp FROM medication_entries WHERE deleted = 0 AND date BETWEEN ? AND ?", from.toString(), to.toString()) {
                Entry(it.string(1), LocalDate.parse(it.string(2)), it.getLong(3))
            },
            StandingIntakes.between(conn, from, to, zone).filter { it.timestamp <= now },
        )
    }
}
