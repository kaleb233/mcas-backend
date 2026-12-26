package com.mcas.core.service

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One phase of a regular medication: a stretch of days with the same dose and times. Without an [id] it is new. */
data class Phase(
    val id: String?,
    val start: LocalDate,
    /** Last day (inclusive); null while it is open. */
    val end: LocalDate?,
    val dose: Double? = null,
    /** Clock times of a day, sorted. */
    val times: List<LocalTime> = emptyList(),
    val timesPerDay: Int? = null,
    /** Every n-th day from [start]. */
    val everyDays: Int = 1,
    val rampUpDays: Int? = null,
    val comment: String? = null,
    /** From this moment its intakes count without an entry (epoch ms); 0: never. */
    val countsFrom: Long = 0,
    /** It was switched off at this moment (epoch ms); 0: not. */
    val countsUntil: Long = 0,
    /** Switched off until further notice, not ended. */
    val paused: Boolean = false,
) {
    val standing: Boolean get() = countsFrom != 0L

    fun covers(date: LocalDate): Boolean = date >= start && (end == null || date <= end)

    /** Whether it is a day on which something is taken: with a rhythm of two days, every other one. */
    fun inRhythm(date: LocalDate): Boolean = covers(date) && ChronoUnit.DAYS.between(start, date) % everyDays == 0L

    /** Whether it is taken regularly on [date]: also between two intakes, but not any more on the day it was switched off. */
    fun isTaken(date: LocalDate, zone: ZoneId): Boolean = covers(date) && (countsUntil == 0L || date < SchedulePlan.date(countsUntil, zone))

    /** The planned intakes of [date] with their moments, whether they count or not. */
    fun intakes(date: LocalDate, zone: ZoneId): List<Pair<LocalTime, Long>> =
        if (!inRhythm(date)) emptyList() else times.map { it to date.atTime(it).atZone(zone).toInstant().toEpochMilli() }

    /** The intakes of [date] that count without an entry. */
    fun counting(date: LocalDate, zone: ZoneId): List<Pair<LocalTime, Long>> =
        if (!standing) emptyList() else intakes(date, zone).filter { (_, at) -> at >= countsFrom && (countsUntil == 0L || at < countsUntil) }

    /** The first day from [day] on that keeps the rhythm of this phase. */
    fun nextInRhythm(day: LocalDate): LocalDate {
        val past = ChronoUnit.DAYS.between(start, day)
        return if (past <= 0) start else day.plusDays((everyDays - past % everyDays) % everyDays)
    }

    /** The same medication as far as taking it goes. */
    fun sameAs(other: Phase): Boolean =
        dose == other.dose && times == other.times && timesPerDay == other.timesPerDay && everyDays == other.everyDays
}

/**
 * What switching off, switching on and changing do to the phases of one medication (ADR 0023) – pure functions from its
 * phases to its phases, sorted by their start. The ids say which ones stay, new ones have none. A result that is equal to
 * the input means that there is nothing (more) to do, so every call can be repeated.
 */
object SchedulePlan {
    /**
     * Phases without overlaps. Two sides may have planned the same days until that is settled (ADR 0022); the later phase
     * counts then, as in [StandingIntakes], and the earlier one ends before it.
     */
    fun untangle(phases: List<Phase>): List<Phase> {
        val sorted = phases.sortedBy { it.start }
        return sorted.mapIndexedNotNull { index, phase ->
            val next = sorted.getOrNull(index + 1)?.start
            when {
                next == null || phase.end != null && phase.end < next -> phase
                next > phase.start -> phase.copy(end = next.minusDays(1))
                else -> null
            }
        }
    }

    /**
     * Switched off [at] this moment: what was planned earlier that day still counts. It comes back by itself on
     * [resumeOn], until [plannedEnd] if it is known; without that day it stays off, marked as paused or, if [ended], as
     * over. What was planned for later goes, too – otherwise it would start on its own. Null if there is nothing to
     * switch off, or nothing left to come back on that day. [due] are the moments of today's intakes, if they are not those
     * of the plan.
     */
    fun stop(phases: List<Phase>, at: Long, resumeOn: LocalDate?, ended: Boolean, zone: ZoneId, plannedEnd: LocalDate? = null, due: List<Long>? = null): List<Phase>? {
        val today = date(at, zone)
        require(resumeOn == null || resumeOn > today && !ended)
        val running = running(phases, today)
        val (planned, past) = phases.filter { it !== running }.partition { it.start > today }
        val last = running ?: past.maxByOrNull { it.start } ?: return null
        val goesOn = listOfNotNull(running?.copy(id = null)) + planned
        val back = when {
            resumeOn == null -> emptyList()
            // Off without a day to come back until now.
            goesOn.isEmpty() -> listOf(last.again(resumeOn, plannedEnd))
            else -> startingOn(resumeOn, goesOn)
        }
        if (resumeOn != null && back.isEmpty()) return null
        val off = back.isEmpty() && !ended
        val stopped = if (running == null) {
            last.copy(paused = off)
        } else {
            val reached = running.times.isEmpty() || (due ?: running.intakes(today, zone).map { it.second }).any { it < at }
            running.copy(end = if (reached) today else maxOf(today.minusDays(1), running.start), countsUntil = at, paused = off)
        }
        return (past - last + stopped + back).sortedBy { it.start }
    }

    /**
     * Switched on again [at] this moment with what it was before, or with what was planned to come next; it ends on
     * [plannedEnd] if that is known and still to come. On the day it was switched off, that is taken back: it goes on as
     * one phase, and what was due meanwhile is up to the caller ([offSince]).
     */
    fun resume(phases: List<Phase>, at: Long, zone: ZoneId, plannedEnd: LocalDate? = null): List<Phase> {
        val today = date(at, zone)
        if (running(phases, today) != null) return phases
        val (planned, past) = phases.partition { it.start > today }
        val last = past.maxByOrNull { it.start }
        val next = planned.minByOrNull { it.start }
        if (last != null && last.countsUntil != 0L && date(last.countsUntil, zone) == today) {
            val on = last.copy(countsUntil = 0, paused = false)
            val all = when {
                next == null -> past - last + on.copy(end = plannedEnd?.takeIf { it >= today })
                next.sameAs(last) -> past - last + on.copy(end = next.end) + (planned - next)
                else -> past - last + on.copy(end = next.start.minusDays(1)) + planned
            }
            return all.sortedBy { it.start }
        }
        val like = next ?: last ?: return phases
        val stillToday = like.times.isEmpty() || like.times.any { today.atTime(it).atZone(zone).toInstant().toEpochMilli() >= at }
        val first = maxOf(if (stillToday) today else today.plusDays(1), last?.end?.plusDays(1) ?: today)
        val on = like.again(first, if (next != null) next.end else plannedEnd).copy(id = next?.id, countsFrom = if (like.standing) at else 0)
        val before = if (last == null) emptyList() else past - last + last.copy(paused = false)
        return (before + on + (planned - listOfNotNull(next).toSet())).sortedBy { it.start }
    }

    /**
     * The moment since which the medication was off, if switching it on again made [after] of [before] as one phase: what was
     * due since then would count as taken now.
     */
    fun offSince(before: List<Phase>, after: List<Phase>): Long? =
        before.find { phase -> phase.countsUntil != 0L && after.any { it.id == phase.id && it.countsUntil == 0L } }?.countsUntil

    /**
     * From [from] on it is taken like [to] (its days, moments and id do not matter), for good or up to [until]; after that
     * it goes on as before. Without another rhythm the change starts with the next intake. Null if there is none then.
     */
    fun change(phases: List<Phase>, from: LocalDate, until: LocalDate?, to: Phase): List<Phase>? {
        val base = running(phases, from) ?: return null
        require(until == null || until >= from)
        val last = until ?: base.end
        val first = if (to.everyDays == base.everyDays) base.nextInRhythm(from) else from
        if (last != null && first > last) return null
        val before = if (first > base.start) base.copy(end = first.minusDays(1)) else null
        val changed = to.copy(id = if (before == null) base.id else null, start = first, end = last, countsFrom = base.countsFrom, countsUntil = 0, paused = false)
        val (earlier, later) = phases.filter { it !== base }.partition { it.start < from }
        val after = if (until == null) {
            later
        } else {
            val rest = base.nextInRhythm(until.plusDays(1))
            val goesOn = if (base.end == null || rest <= base.end) listOf(base.copy(id = null, start = rest)) else emptyList()
            goesOn + later.filter { it.end == null || it.end > until }.map { if (it.start <= until) it.copy(start = until.plusDays(1)) else it }
        }
        return (earlier + listOfNotNull(before) + changed + after).sortedBy { it.start }
    }

    /** The phase in which the medication is taken on [day]. */
    fun running(phases: List<Phase>, day: LocalDate): Phase? = phases.find { it.covers(day) && it.countsUntil == 0L }

    fun date(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    /** What is left of [phases] from [day] on, the first of them starting right then. */
    private fun startingOn(day: LocalDate, phases: List<Phase>): List<Phase> {
        val left = phases.filter { it.end == null || it.end >= day }.sortedBy { it.start }
        return left.mapIndexed { index, phase -> if (index == 0) phase.copy(start = day) else phase }
    }

    /** A new phase like this one from [first] on, up to [end] unless that is over. */
    private fun Phase.again(first: LocalDate, end: LocalDate?): Phase =
        copy(id = null, start = first, end = end?.takeIf { it >= first }, countsUntil = 0, paused = false)
}
