package com.mcas.core.service

import com.mcas.core.Rules
import com.mcas.core.analysis.Safety
import com.mcas.core.api.TrialDayDto
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.doubleOrNull
import com.mcas.core.store.query
import com.mcas.core.store.string
import com.mcas.core.store.toMap
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What is tried: trials of the same thing are counted and compared together. */
data class TrialThing(val kind: String, val foodItemId: String?, val medicationDefId: String?, val title: String?, val dose: Double?) {
    companion object {
        fun of(kind: String, foodItemId: String?, medicationDefId: String?, title: String?, dose: Double?) =
            TrialThing(kind, foodItemId, medicationDefId, title?.trim()?.lowercase(Locale.ROOT), dose)
    }
}

/** A stored trial with its days. */
class Trial(val stored: Stored) {
    val id: String get() = stored.id
    val kind: String = stored.data["kind"] as String
    val foodItemId = stored.data["foodItemId"] as String?
    val medicationDefId = stored.data["medicationDefId"] as String?
    val dose: Double? = (stored.data["dose"] as Number?)?.toDouble()

    /** Clock times at which a new medication is taken, or another dose if they are not the usual ones. */
    val times: List<LocalTime> = stored.clockTimes().map(LocalTime::parse)
    val everyDays: Int = (stored.data["everyDays"] as Number).toInt()
    val thing = TrialThing.of(kind, foodItemId, medicationDefId, stored.data["title"] as String?, dose)
    val start: LocalDate = LocalDate.parse(stored.data["startDate"] as String)
    val end: LocalDate = LocalDate.parse(stored.data["endDate"] as String)

    /** The moments at which it was started on its first day and ended on its last one; null: the whole day. */
    val beginsAt: Long? = (stored.data["beginsAt"] as Number?)?.toLong()
    val endsAt: Long? = (stored.data["endsAt"] as Number?)?.toLong()
    val time: LocalTime? = (stored.data["time"] as String?)?.let(LocalTime::parse)

    /** That a doctor knows of everything severe about the same thing, as the person has said. */
    val confirmation: Safety.Confirmation? = Safety.Confirmation.of(stored.data)

    /** It was planned ahead and does not begin: nothing of it counts ([TrialService.holdBack]). */
    val isHeld: Boolean = stored.data["held"] as Boolean

    /** What the person said about its days, which may have been others then; [Trials.withoutIt] knows more. */
    val skipped: Set<LocalDate> = (stored.data["skippedDates"] as List<*>).map { LocalDate.parse(it.toString()) }.filter { it in start..end }.toSet()
    val days: Int get() = ChronoUnit.DAYS.between(start, end).toInt() + 1

    fun covers(day: LocalDate): Boolean = day in start..end

    /** Whether a new medication is taken on [day], which is one of the trial. */
    fun inRhythm(day: LocalDate): Boolean = ChronoUnit.DAYS.between(start, day) % everyDays == 0L

    /** From this moment on it counts: whoever starts one during its first day has taken by then what was usual. */
    fun begins(zone: ZoneId): Long = beginsAt?.takeIf { SchedulePlan.date(it, zone) == start } ?: midnight(zone)

    /** Until this moment it counts: whoever ends one during its last day takes the usual from then on. */
    fun ends(zone: ZoneId): Long = ended(zone) ?: midnight(end.plusDays(1), zone)

    /** When the person ended it on its last day; not if it got another last day since. */
    fun ended(zone: ZoneId): Long? = endsAt?.takeIf { SchedulePlan.date(it, zone) == end }

    /** Whether it is over on [today]: its last day has passed, or the person has ended it. */
    fun isOver(today: LocalDate, zone: ZoneId): Boolean = end < today || end == today && ended(zone) != null

    /** It was set up before its first day and begins by itself: the person has not started it during that day. */
    fun isAhead(zone: ZoneId): Boolean = SchedulePlan.date((stored.data["createdAt"] as Number).toLong(), zone) < start && beginsAt?.let { SchedulePlan.date(it, zone) } != start

    fun midnight(zone: ZoneId): Long = midnight(start, zone)

    private fun midnight(day: LocalDate, zone: ZoneId): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()

    /** When the food is eaten on [day]; without a time that is not known. */
    fun moment(day: LocalDate, zone: ZoneId): Long? = time?.let { day.atTime(it).atZone(zone).toInstant().toEpochMilli() }

    /** The first moment at which anything of it can have been: a food may have been eaten before the person said so. */
    fun since(zone: ZoneId): Long = moment(start, zone) ?: begins(zone)

    /** The days on which the food was eaten: not the last one if the trial was ended before it was time. */
    fun eatenOn(zone: ZoneId): List<LocalDate> = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.filter { it !in skipped && !(it == end && isUnreached(zone)) }.toList()

    private fun isUnreached(zone: ZoneId): Boolean = ended(zone)?.let { at -> (moment(end, zone) ?: Long.MIN_VALUE) >= at } == true
}

/** A food eaten as part of a trial: not among the meals of the day, but eaten all the same. */
data class TrialFood(val trialId: String, val foodItemId: String, val date: LocalDate, val timestamp: Long?)

/**
 * The trials of the person as rows and as days (ADR 0025). A day of a trial counts without an entry, like an intake of the
 * regular medication: it follows from the trial and is never stored, only that it was left out is.
 */
object Trials {
    /** All of them, the latest first. */
    fun all(conn: Sql): List<Trial> = conn.query("SELECT * FROM trials WHERE deleted = 0 ORDER BY startDate DESC, createdAt DESC, id DESC") { trial(it.toMap()) }

    /** Those that begin on [day] or later, the earliest first. */
    fun from(conn: Sql, day: LocalDate): List<Trial> = conn.query("SELECT * FROM trials WHERE deleted = 0 AND startDate >= ? ORDER BY startDate, createdAt, id", day.toString()) { trial(it.toMap()) }

    /** Those with a day from [from] to [to], the earliest first. */
    fun between(conn: Sql, from: LocalDate, to: LocalDate): List<Trial> =
        conn.query("SELECT * FROM trials WHERE deleted = 0 AND startDate <= ? AND endDate >= ? ORDER BY startDate, createdAt, id", to.toString(), from.toString()) { trial(it.toMap()) }

    /** Those of [between] that say something about the intakes of a medication. */
    fun withMedication(conn: Sql, from: LocalDate, to: LocalDate): List<Trial> = between(conn, from, to).filter { it.medicationDefId != null && !it.isHeld }

    private fun trial(row: Map<String, Any?>) = Trial(RowStore.toStored(Tables.trials, row))

    /**
     * The days on which the person did without what [trial] is about: those they said, and what the regular medication knows.
     * With a medication a day counts if it was taken as tried, or not at all if it is left out. The days between two intakes
     * go by the last one that was due: ahead of the first there is nothing of the trial yet.
     */
    fun withoutIt(conn: Sql, trial: Trial, today: LocalDate, zone: ZoneId): Set<LocalDate> {
        val days = days(trial)
        if (trial.isHeld) return days.toSet()
        val medication = trial.medicationDefId ?: return if (trial.kind == Rules.Trials.FOOD) days.toSet() - trial.eatenOn(zone).toSet() else trial.skipped
        val last = minOf(trial.end, today)
        if (last < trial.start) return trial.skipped
        val intakes = StandingIntakes.between(conn, trial.start, last, zone).filter { it.medicationDefId == medication }.groupBy { LocalDate.parse(it.date) }
        // Started on two devices, the same thing may be there twice: the intakes are those of one of them.
        val same = between(conn, trial.start, last).filter { it.thing == trial.thing && !it.isHeld }.map { it.id }.toSet()
        val entered = conn.query(
            "SELECT date, dose FROM medication_entries WHERE deleted = 0 AND medicationDefId = ? AND date BETWEEN ? AND ?", medication, trial.start.toString(), last.toString(),
        ) { LocalDate.parse(it.string(1)) to it.doubleOrNull(2) }.groupBy({ it.first }, { it.second })
        val phases = StandingIntakes.plan(conn, medication)

        val without = HashSet(trial.skipped)
        var goesOn = false
        for (day in days.takeWhile { it <= last }) {
            val phase = phases.find { it.covers(day) }
            val planned = intakes[day].orEmpty()
            val doses = entered[day].orEmpty()
            val due = if (trial.kind == Rules.Trials.MEDICATION) trial.inRhythm(day) else phase == null || phase.inRhythm(day)
            val asTried = when {
                day in trial.skipped -> false
                trial.kind == Rules.Trials.OMIT -> doses.isEmpty() && planned.none { it.taken }
                trial.kind == Rules.Trials.MEDICATION -> planned.any { it.trialId in same && it.taken }
                phase == null -> false
                phase.standing -> planned.any { it.trialId in same && it.taken && it.dose == trial.dose }
                // Its intakes count with entries only: what the person says about the trial is all there is, or what they entered.
                else -> doses.isEmpty() || doses.any { it == null || it == trial.dose }
            }
            // Left out, but taken on a day between: from then on it was not without it.
            if (due || trial.kind == Rules.Trials.OMIT && !asTried && day !in trial.skipped) goesOn = asTried
            if (!goesOn) without += day
        }
        return without
    }

    private fun days(trial: Trial): List<LocalDate> = generateSequence(trial.start) { it.plusDays(1) }.takeWhile { it <= trial.end }.toList()

    /** The trials that the days from [from] to [to] belong to, by day; what lies ahead is among them. */
    fun days(conn: Sql, from: LocalDate, to: LocalDate, today: LocalDate, zone: ZoneId): List<TrialDayDto> {
        val trials = between(conn, from, to)
        if (trials.isEmpty()) return emptyList()
        val all = all(conn).asReversed()
        val eaten = foods(conn, from, to, zone).associateBy { it.trialId to it.date }
        return trials.flatMap { trial ->
            val without = withoutIt(conn, trial, today, zone)
            val number = all.filter { it.thing == trial.thing }.indexOfFirst { it.id == trial.id } + 1
            val phases = if (trial.kind == Rules.Trials.DOSE) StandingIntakes.plan(conn, trial.medicationDefId!!) else emptyList()
            days(trial).filter { it in from..to }.map { day ->
                val done = day !in without
                val food = eaten[trial.id to day]
                TrialDayDto(
                    trial = trial.stored.toTrialDto(), date = day.toString(), number = number, day = ChronoUnit.DAYS.between(trial.start, day).toInt() + 1, days = trial.days,
                    done = done, byHand = phases.any { it.covers(day) && !it.standing }, timestamp = food?.timestamp, logged = done && trial.kind == Rules.Trials.FOOD && food == null,
                )
            }
        }.sortedWith(compareBy({ it.date }, { it.trial.startDate }))
    }

    /** The foods eaten as part of a trial, without those that are among the meals of their day already. */
    fun foods(conn: Sql, from: LocalDate, to: LocalDate, zone: ZoneId): List<TrialFood> {
        val trials = between(conn, from, to).filter { it.kind == Rules.Trials.FOOD && !it.isHeld }
        if (trials.isEmpty()) return emptyList()
        val logged = conn.query(
            "SELECT DISTINCT m.date, x.foodItemId FROM meal_entries m JOIN ${Tables.MEAL_FOODS} x ON x.mealEntryId = m.id WHERE m.deleted = 0 AND m.date BETWEEN ? AND ?",
            from.toString(), to.toString(),
        ) { it.string(1) to it.string(2) }.toSet()
        // Started on two devices, the same food was eaten once all the same.
        return trials.flatMap { trial ->
            trial.eatenOn(zone).filter { it in from..to && (it.toString() to trial.foodItemId!!) !in logged }.map { TrialFood(trial.id, trial.foodItemId!!, it, trial.moment(it, zone)) }
        }.distinctBy { it.foodItemId to it.date }
    }
}
