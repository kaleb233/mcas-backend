package com.mcas.server.analysis

import com.mcas.core.analysis.ReactionSource
import com.mcas.core.store.query
import com.mcas.core.store.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.mcas.core.store.Sql
import java.time.LocalDate
import kotlin.math.abs

/** Before/after result of one measure; flags explain why a difference may not be the therapy's doing. */
data class EffectResult(
    val comparison: Comparison,
    /** The before window was worse than usual – an improvement afterwards is expected anyway (regression to the mean). */
    val beforeAboveUsual: Boolean,
    /** Counting every observed day instead of routine days gives another category. */
    val daySelectionSensitive: Boolean,
)

data class TherapyConfounder(val kind: String, val day: Int?, val refId: String? = null, val detail: String? = null, val value: Double? = null)

data class TherapyWeek(val startDay: Int, val segment: String, val burden: Double?, val reactionsPer30: Double?)

data class ChangeEffect(
    val change: TherapyChange,
    val before: List<IntRange>,
    val after: List<IntRange>,
    val reactions: EffectResult,
    val burden: EffectResult,
    val confounders: List<TherapyConfounder>,
    val weeks: List<TherapyWeek>,
)

/** One exposure of a food challenge (a step's meal or manual time). */
data class ChallengeExposure(val challengeId: String, val time: Long)

/**
 * Before/after comparisons for recorded therapy phases (docs/analysis.md): reactions per 30 days and
 * the mean daily burden in [weeks] whole weeks before a change and the same after its ramp-up,
 * counted on routine days only. The decision rule lives in [BeforeAfter].
 */
class TherapyEngine(
    val data: AnalysisData,
    private val challengeExposures: List<ChallengeExposure> = emptyList(),
    val weeks: Int = WEEKS,
) {
    val changes: List<TherapyChange> = TherapyChanges.compute(data)
    private val routine = data.routineDays()
    private val lastDay = data.days - 1
    private val reactionsPerDay = DoubleArray(data.days)
    private val burdenPerDay = DoubleArray(data.days) { data.burden[it]?.toDouble() ?: 0.0 }
    private val intakesByMedication: Map<String, IntArray>
    private val anyIntake = BooleanArray(data.days)
    private val rescuePerDay = IntArray(data.days)

    init {
        for (reaction in data.reactions(ReactionSource.entries.toSet(), MIN_SEVERITY)) {
            val day = data.dayOf(reaction.start)
            if (day in 0 until data.days) reactionsPerDay[day] += 1.0
        }
        for (day in 0 until data.days) if (reactionsPerDay[day] == 0.0 && data.untimedSymptomDays[day]) reactionsPerDay[day] = 1.0
        val intakes = HashMap<String, IntArray>()
        for (med in data.meds) {
            if (med.day !in 0 until data.days) continue
            intakes.getOrPut(med.medicationId) { IntArray(data.days) }[med.day]++
            anyIntake[med.day] = true
            val info = data.medications[med.medicationId]
            if (info != null && (info.asNeeded || info.kind == "EMERGENCY")) rescuePerDay[med.day]++
        }
        intakesByMedication = intakes
    }

    /** Comparisons for recorded phases (estimated regimens only appear as confounders). */
    fun effects(): List<ChangeEffect> = changes.filter { !it.estimated && it.kind != ChangeKind.RAMPED }.map(::effect)

    fun effect(change: TherapyChange): ChangeEffect {
        val c = change.day
        val rampUp = change.rampUpDays.coerceAtLeast(0)
        val sameMedication = changes.filter { it.medicationId == change.medicationId && it.kind != ChangeKind.RAMPED && it !== change }
        val previous = sameMedication.filter { it.day < c }.maxByOrNull { it.day }
        val next = sameMedication.filter { it.day > c }.minByOrNull { it.day }
        val floor = maxOf(0, previous?.let { it.day + it.rampUpDays } ?: 0)
        val afterEnd = minOf(c + rampUp + BeforeAfter.WEEK * weeks - 1, next?.let { it.day - 1 } ?: Int.MAX_VALUE)
        val running = afterEnd > lastDay
        val before = BeforeAfter.weeksBefore(c, weeks, floor)
        val after = BeforeAfter.weeksAfter(c + rampUp, weeks, minOf(afterEnd, lastDay))

        val reactions = result(reactionsPerDay, before, after, REACTION_SCALE, counts = true, running = running)
        val burden = result(burdenPerDay, before, after, 1.0, counts = false, running = running)
        val spanStart = before.firstOrNull()?.first ?: c
        val spanEnd = minOf(afterEnd, lastDay)
        return ChangeEffect(
            change = change,
            before = before,
            after = after,
            reactions = reactions,
            burden = burden,
            confounders = confounders(change, before, after, spanStart, spanEnd, reactions.comparison),
            weeks = weekly(c, rampUp, spanEnd),
        )
    }

    private fun result(
        values: DoubleArray,
        before: List<IntRange>,
        after: List<IntRange>,
        scale: Double,
        counts: Boolean,
        running: Boolean,
    ): EffectResult {
        val history = before.firstOrNull()?.let { maxOf(0, it.first - HISTORY_DAYS) until it.first }
        val main = BeforeAfter.compare(values, routine, before, after, scale, counts, running, history)
        val alternative = BeforeAfter.compare(values, data.observed, before, after, scale, counts, running, history)
        val decided = setOf(EffectCategory.LOWER, EffectCategory.HIGHER, EffectCategory.NO_CLEAR_DIFFERENCE)
        val sensitive = main.category in decided && alternative.category in decided && main.category != alternative.category
        val aboveUsual = before.isNotEmpty() && BeforeAfter.aboveUsual(values, routine, before.first().first, main.before.rate, scale)
        return EffectResult(main, aboveUsual, sensitive)
    }

    private fun confounders(
        change: TherapyChange,
        before: List<IntRange>,
        after: List<IntRange>,
        spanStart: Int,
        spanEnd: Int,
        reactions: Comparison,
    ): List<TherapyConfounder> {
        val out = mutableListOf<TherapyConfounder>()
        val span = spanStart..spanEnd
        for (other in changes) {
            if (other.medicationId == change.medicationId || other.kind == ChangeKind.RAMPED) continue
            val rampOverlaps = other.kind != ChangeKind.STOP && other.rampUpDays > 0 &&
                other.day <= spanEnd && other.day + other.rampUpDays > spanStart
            if (other.day in span || rampOverlaps) {
                out += TherapyConfounder("OTHER_CHANGE", other.day, other.medicationId, other.kind.name)
            }
        }
        challengeExposures.filter { data.dayOf(it.time) in span }.groupBy { it.challengeId }.forEach { (id, list) ->
            out += TherapyConfounder("CHALLENGE", list.minOf { data.dayOf(it.time) }, id)
        }
        data.firstSymptomEntryDay?.let { if (it > spanStart && it <= spanEnd) out += TherapyConfounder("MEASUREMENT_CHANGE", it) }

        val coverageBefore = reactions.before.includedDays.toDouble() / reactions.before.calendarDays.coerceAtLeast(1)
        val coverageAfter = reactions.after.includedDays.toDouble() / reactions.after.calendarDays.coerceAtLeast(1)
        if (before.isNotEmpty() && coverageBefore < MIN_COVERAGE) out += TherapyConfounder("LOW_COVERAGE", null, detail = "BEFORE", value = Stats.round(coverageBefore, 2))
        if (after.isNotEmpty() && coverageAfter < MIN_COVERAGE) out += TherapyConfounder("LOW_COVERAGE", null, detail = "AFTER", value = Stats.round(coverageAfter, 2))
        if (before.isNotEmpty() && after.isNotEmpty() && abs(coverageAfter - coverageBefore) > MAX_COVERAGE_GAP) {
            out += TherapyConfounder("COVERAGE_GAP", null, value = Stats.round(coverageAfter - coverageBefore, 2))
        }

        val rescueBefore = sumOn(before) { rescuePerDay[it].toDouble() }
        val rescueAfter = sumOn(after) { rescuePerDay[it].toDouble() }
        val daysBefore = reactions.before.includedDays
        val daysAfter = reactions.after.includedDays
        if (daysBefore > 0 && daysAfter > 0 && rescueBefore + rescueAfter >= 4) {
            val rateBefore = rescueBefore / daysBefore
            val rateAfter = rescueAfter / daysAfter
            if (rateAfter >= 2 * rateBefore || rateAfter <= 0.5 * rateBefore) {
                out += TherapyConfounder("RESCUE_CHANGE", null, value = if (rateBefore > 0) Stats.round(rateAfter / rateBefore, 2) else null)
            }
        }

        val schedule = data.schedules.firstOrNull { it.id == change.scheduleId }
        val intakes = intakesByMedication[change.medicationId]
        val perDay = schedule?.timesPerDay ?: 1
        if (change.kind == ChangeKind.START && intakes != null && daysBefore > 0) {
            val taken = sumOn(before) { intakes[it].toDouble() }
            val share = taken / (perDay.toDouble() * daysBefore)
            if (share >= TAKEN_BEFORE_SHARE) out += TherapyConfounder("TAKEN_BEFORE", null, value = Stats.round(share, 2))
        }
        val timesPerDay = schedule?.timesPerDay
        if (change.kind != ChangeKind.STOP && timesPerDay != null) {
            var planned = 0
            var taken = 0
            for (block in after) for (day in block) {
                if (day !in 0 until data.days || !anyIntake[day]) continue
                planned += timesPerDay
                taken += minOf(timesPerDay, intakes?.get(day) ?: 0)
            }
            if (planned > 0 && taken.toDouble() / planned < MIN_ADHERENCE) {
                out += TherapyConfounder("LOW_ADHERENCE", null, value = Stats.round(taken.toDouble() / planned, 2))
            }
        }
        return out
    }

    /** Σ over the routine days of [blocks]. */
    private inline fun sumOn(blocks: List<IntRange>, value: (Int) -> Double): Double {
        var sum = 0.0
        for (block in blocks) for (day in block) if (day in 0 until data.days && routine[day]) sum += value(day)
        return sum
    }

    /** Weekly means around the change for a small chart (weeks aligned to the change day). */
    private fun weekly(c: Int, rampUp: Int, spanEnd: Int): List<TherapyWeek> {
        val out = mutableListOf<TherapyWeek>()
        var start = c - BeforeAfter.WEEK * (weeks + CONTEXT_WEEKS)
        while (start <= spanEnd) {
            val segment = when {
                start + BeforeAfter.WEEK <= c - BeforeAfter.WEEK * weeks -> "EARLIER"
                start < c -> "BEFORE"
                start < c + rampUp -> "RAMP_UP"
                else -> "AFTER"
            }
            var burden = 0.0
            var reactions = 0.0
            var n = 0
            for (day in start until start + BeforeAfter.WEEK) {
                if (day !in 0 until data.days || !routine[day]) continue
                burden += burdenPerDay[day]
                reactions += reactionsPerDay[day]
                n++
            }
            if (start + BeforeAfter.WEEK > 0) {
                val enough = n >= BeforeAfter.MIN_BLOCK_DAYS
                out += TherapyWeek(
                    start,
                    segment,
                    if (enough) Stats.round(burden / n, 2) else null,
                    if (enough) Stats.round(REACTION_SCALE * reactions / n, 1) else null,
                )
            }
            start += BeforeAfter.WEEK
        }
        return out
    }

    companion object {
        const val WEEKS = 4
        const val MIN_SEVERITY = 2
        const val REACTION_SCALE = 30.0
        private const val CONTEXT_WEEKS = 8
        private const val HISTORY_DAYS = 84
        private const val MIN_COVERAGE = 0.6
        private const val MAX_COVERAGE_GAP = 0.2
        private const val TAKEN_BEFORE_SHARE = 0.5
        private const val MIN_ADHERENCE = 0.8
    }
}

/** Per-day adherence of one phase: planned intakes against the logged ones. */
data class AdherenceDay(val date: LocalDate, val planned: Int, val taken: Int, val logged: Boolean)

data class AdherenceWeek(val start: LocalDate, val planned: Int, val taken: Int) {
    val ratio: Double? get() = if (planned > 0) taken.toDouble() / planned else null
}

data class AdherenceResult(
    val days: List<AdherenceDay>,
    val weeks: List<AdherenceWeek>,
    val planned: Int,
    /** Taken intakes, capped at the plan per day. */
    val taken: Int,
    val extra: Int,
    val ratio: Double?,
    val last28Ratio: Double?,
) {
    val loggedDays: Int get() = days.count { it.logged }
    val unloggedDays: Int get() = days.count { !it.logged }
}

object Adherence {
    /**
     * A day without any medication entry counts as not logged rather than missed: only logged days
     * enter the ratios. Without [timesPerDay] nothing is planned and only intakes are counted.
     */
    fun compute(
        start: LocalDate,
        end: LocalDate?,
        timesPerDay: Int?,
        intakes: Map<LocalDate, Int>,
        logged: Set<LocalDate>,
        today: LocalDate,
    ): AdherenceResult {
        val last = minOf(end ?: today, today)
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.map { date ->
            val isLogged = date in logged
            AdherenceDay(date, if (isLogged) timesPerDay ?: 0 else 0, intakes[date] ?: 0, isLogged)
        }.toList()
        val weeks = days.chunked(BeforeAfter.WEEK).map { week ->
            AdherenceWeek(week.first().date, week.sumOf { it.planned }, week.sumOf { minOf(it.taken, it.planned) })
        }
        val planned = days.sumOf { it.planned }
        val taken = days.sumOf { minOf(it.taken, it.planned) }
        val extra = days.filter { it.logged && timesPerDay != null }.sumOf { maxOf(0, it.taken - it.planned) }
        val recent = days.takeLast(28)
        val recentPlanned = recent.sumOf { it.planned }
        return AdherenceResult(
            days = days,
            weeks = weeks,
            planned = planned,
            taken = taken,
            extra = extra,
            ratio = if (planned > 0) taken.toDouble() / planned else null,
            last28Ratio = if (recentPlanned > 0) recent.sumOf { minOf(it.taken, it.planned) }.toDouble() / recentPlanned else null,
        )
    }
}

object ChallengeExposures {
    /** Exposure times of all live challenges: a step's own time, otherwise its linked live meal. */
    fun load(conn: Sql): List<ChallengeExposure> {
        val rows = conn.query("SELECT id, steps FROM food_challenges WHERE deleted = 0") { it.string(1) to it.string(2) }
        if (rows.isEmpty()) return emptyList()
        val out = mutableListOf<ChallengeExposure>()
        for ((id, steps) in rows) {
            val parsed = runCatching { Json.parseToJsonElement(steps).jsonArray }.getOrNull() ?: continue
            for (element in parsed) {
                val step = element as? JsonObject ?: continue
                val time = step["time"]?.jsonPrimitive?.longOrNull
                    ?: step["mealEntryId"]?.jsonPrimitive?.takeIf { it.isString }?.content?.let { mealId ->
                        conn.query("SELECT timestamp FROM meal_entries WHERE id = ? AND deleted = 0", mealId) { it.getLong(1) }.firstOrNull()
                    }
                if (time != null) out += ChallengeExposure(id, time)
            }
        }
        return out
    }
}
