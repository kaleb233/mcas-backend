package com.mcas.server.analysis

import com.mcas.core.analysis.AnalysisData
import com.mcas.core.analysis.ChangeKind
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Stats
import com.mcas.core.analysis.TherapyChange
import com.mcas.core.analysis.TherapyChanges
import com.mcas.core.analysis.TrialObs
import com.mcas.core.store.query
import com.mcas.core.store.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.mcas.core.store.Sql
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

data class TherapyWeek(val startDay: Int, val segment: String, val burden: Double?, val reactionsPer30: Double?, val energy: Double?)

data class ChangeEffect(
    val change: TherapyChange,
    val before: List<IntRange>,
    val after: List<IntRange>,
    val reactions: EffectResult,
    val burden: EffectResult,
    val energy: EffectResult,
    val confounders: List<TherapyConfounder>,
    val weeks: List<TherapyWeek>,
)

/** One exposure of a food challenge (a step's meal or manual time). */
data class ChallengeExposure(val challengeId: String, val time: Long)

/**
 * Before/after comparisons for recorded therapy phases (docs/analysis.md): reactions per 30 days and
 * the mean daily burden in [weeks] whole weeks before a change and the same after its ramp-up,
 * counted on routine days only, and the mean energy of all days that have a value. The decision rule
 * lives in [BeforeAfter].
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
    /** Every day with an energy value counts, whatever else was entered: there is one for quiet days, too. */
    private val energyKnown = BooleanArray(data.days) { data.logs[it]?.energy != null }
    private val energyPerDay = DoubleArray(data.days) { data.logs[it]?.energy?.toDouble() ?: 0.0 }
    private val intakesByMedication: Map<String, IntArray>
    private val rescuePerDay = IntArray(data.days)

    init {
        for (reaction in data.reactions(ReactionSource.entries.toSet(), MIN_SEVERITY)) {
            val day = data.dayOf(reaction.start)
            if (day in 0 until data.days) reactionsPerDay[day] += 1.0
        }
        for (day in 0 until data.days) if (reactionsPerDay[day] == 0.0 && data.untimedReactionDays[day]) reactionsPerDay[day] = 1.0
        val intakes = HashMap<String, IntArray>()
        for (med in data.meds) {
            if (med.day !in 0 until data.days) continue
            intakes.getOrPut(med.medicationId) { IntArray(data.days) }[med.day]++
            val info = data.medications[med.medicationId]
            if (info != null && (info.asNeeded || info.kind == "EMERGENCY")) rescuePerDay[med.day]++
        }
        intakesByMedication = intakes
    }

    /** Comparisons for recorded phases (estimated regimens only appear as confounders); trials have their own. */
    fun effects(): List<ChangeEffect> = changes.filter { !it.estimated && it.kind != ChangeKind.RAMPED && it.trial == null }.map(::effect)

    fun effect(change: TherapyChange): ChangeEffect {
        val c = change.day
        val leading = leadingTo(change)
        val usual = leading.minOfOrNull { it.startDay } ?: c
        // As long as one of them goes on, the medication is still taken as it is tried, not as it is planned now.
        val settled = maxOf(c, leading.maxOfOrNull { it.endDay + 1 } ?: c)
        val rampUp = change.rampUpDays.coerceAtLeast(0)
        val sameMedication = changes.filter { it.medicationId == change.medicationId && it.kind != ChangeKind.RAMPED && it !== change }
        val previous = sameMedication.filter { it.day < usual }.maxByOrNull { it.day }
        // Where such a trial ends after all, nothing changes any more: the person stayed with it.
        val next = sameMedication.filter { it.day > c && leading.none { tried -> tried.trial.id == it.trial?.id } }.minByOrNull { it.day }
        val floor = maxOf(0, previous?.let { it.day + it.rampUpDays } ?: 0)
        val afterEnd = minOf(settled + rampUp + BeforeAfter.WEEK * weeks - 1, next?.let { it.day - 1 } ?: Int.MAX_VALUE)
        val running = afterEnd > lastDay
        val before = BeforeAfter.weeksBefore(usual, weeks, floor)
        val after = BeforeAfter.weeksAfter(settled + rampUp, weeks, minOf(afterEnd, lastDay))

        val spanStart = before.firstOrNull()?.first ?: usual
        val spanEnd = minOf(afterEnd, lastDay)
        val sameEvenings = sameEvenings(before, after)
        val guesses = listOf(before, after).map { share(it, data.evening.guessed) }
        val sameGuesses = abs(guesses[1] - guesses[0]) <= BeforeAfter.MAX_FILLED_GAP
        val reactions = result(reactionsPerDay, before, after, REACTION_SCALE, counts = true, running = running, comparable = sameEvenings)
        val burden = result(burdenPerDay, before, after, 1.0, counts = false, running = running, comparable = sameEvenings && sameGuesses)
        val energy = energy(before, after, running)
        val answers = listOfNotNull(
            TherapyConfounder("EVENING_COVERAGE", null).takeIf { !sameEvenings },
            TherapyConfounder("BURDEN_GUESSED", null, value = guesses.max().let { Stats.round(it, 2) }).takeIf { !sameGuesses },
        )
        return ChangeEffect(
            change = change,
            before = before,
            after = after,
            reactions = reactions,
            burden = burden,
            energy = energy,
            confounders = answers + confounders(change, usual until settled, before, after, spanStart, spanEnd, reactions.comparison, energy.comparison),
            weeks = weekly(settled, usual, rampUp, spanEnd),
        )
    }

    /**
     * The trials with the same medication (ADR 0025) that lead right into the [change], or go on at that time: it was as usual
     * until the first of them began. Their days are neither what was before the change nor what came after: whoever keeps what
     * they have tried would compare it with itself.
     */
    private fun leadingTo(change: TherapyChange): List<TrialObs> {
        val leading = ArrayList<TrialObs>()
        var day = change.day
        while (true) {
            val tried = data.trials.filter { it.medicationId == change.medicationId && it.startDay < day && day - it.endDay <= TRIED_BEFORE_DAYS && it !in leading }
            if (tried.isEmpty()) return leading
            leading += tried
            day = tried.minOf { it.startDay }
        }
    }

    /** Share of the days of [blocks] that are [marked]. */
    private fun share(blocks: List<IntRange>, marked: BooleanArray): Double =
        blocks.sumOf { block -> block.count { it in marked.indices && marked[it] } }.toDouble() / blocks.sumOf { it.count() }.coerceAtLeast(1)

    /**
     * Whether the evening answers let the two windows be compared. They make quiet days count and tell of bad ones that
     * nobody wrote down, so there have to be about as many on both sides. And where there are any, both windows have to be
     * filled well: evenings without an answer are seldom missing by chance.
     */
    private fun sameEvenings(before: List<IntRange>, after: List<IntRange>): Boolean {
        val (was, now) = listOf(before, after).map { share(it, data.evening.answered) }
        if (was == 0.0 && now == 0.0 || before.isEmpty() || after.isEmpty()) return true
        if (abs(now - was) > BeforeAfter.MAX_FILLED_GAP) return false
        val filled = listOf(before, after).map { share(it, routine) }
        return filled.min() >= BeforeAfter.MIN_FILLED && filled.max() - filled.min() <= BeforeAfter.MAX_FILLED_GAP
    }

    private fun result(
        values: DoubleArray,
        before: List<IntRange>,
        after: List<IntRange>,
        scale: Double,
        counts: Boolean,
        running: Boolean,
        comparable: Boolean,
    ): EffectResult {
        val history = before.firstOrNull()?.let { maxOf(0, it.first - HISTORY_DAYS) until it.first }
        val main = BeforeAfter.compare(values, routine, before, after, scale, counts, running, history)
        if (!comparable && main.low != null) {
            return EffectResult(main.copy(category = EffectCategory.NOT_COMPARABLE, low = null, high = null), beforeAboveUsual = false, daySelectionSensitive = false)
        }
        val alternative = BeforeAfter.compare(values, data.observed, before, after, scale, counts, running, history)
        val decided = setOf(EffectCategory.LOWER, EffectCategory.HIGHER, EffectCategory.NO_CLEAR_DIFFERENCE)
        val sensitive = main.category in decided && alternative.category in decided && main.category != alternative.category
        val aboveUsual = before.isNotEmpty() && BeforeAfter.aboveUsual(values, routine, before.first().first, main.before.rate, scale) {
            sameEvenings(listOf(it), before)
        }
        return EffectResult(main, aboveUsual, sensitive)
    }

    /**
     * The mean energy before and after. Unlike the routine days of the other two, the days that have a value may
     * themselves depend on how the person felt: someone who writes less when they feel well looks better as soon as they
     * write every day. So there is no verdict unless both windows are filled in about equally well.
     */
    private fun energy(before: List<IntRange>, after: List<IntRange>, running: Boolean): EffectResult {
        val history = before.firstOrNull()?.let { maxOf(0, it.first - HISTORY_DAYS) until it.first }
        val result = BeforeAfter.compare(energyPerDay, energyKnown, before, after, 1.0, counts = false, running = running, history = history)
        val comparable = result.low == null || BeforeAfter.equallyFilled(result.before, result.after)
        // Worse than usual means less energy.
        val worse = DoubleArray(data.days) { -energyPerDay[it] }
        val filled = share(before, energyKnown)
        val aboveUsual = before.isNotEmpty() && BeforeAfter.aboveUsual(worse, energyKnown, before.first().first, result.before.rate?.let { -it }, 1.0) {
            abs(share(listOf(it), energyKnown) - filled) <= BeforeAfter.MAX_FILLED_GAP
        }
        return EffectResult(if (comparable) result else result.copy(category = EffectCategory.NOT_COMPARABLE, low = null, high = null), aboveUsual, daySelectionSensitive = false)
    }

    private fun confounders(
        change: TherapyChange,
        /** The days on which it was tried right before, or still. */
        tryOut: IntRange,
        before: List<IntRange>,
        after: List<IntRange>,
        spanStart: Int,
        spanEnd: Int,
        reactions: Comparison,
        energy: Comparison,
    ): List<TherapyConfounder> {
        val out = mutableListOf<TherapyConfounder>()
        val span = spanStart..spanEnd
        for (other in changes) {
            if (other.medicationId == change.medicationId || other.kind == ChangeKind.RAMPED || other.trial != null) continue
            val rampOverlaps = other.kind != ChangeKind.STOP && other.rampUpDays > 0 &&
                other.day <= spanEnd && other.day + other.rampUpDays > spanStart
            if (other.day in span || rampOverlaps) {
                out += TherapyConfounder("OTHER_CHANGE", other.day, other.medicationId, other.kind.name)
            }
        }
        challengeExposures.filter { data.dayOf(it.time) in span }.groupBy { it.challengeId }.forEach { (id, list) ->
            out += TherapyConfounder("CHALLENGE", list.minOf { data.dayOf(it.time) }, id)
        }
        for (tried in data.trials) {
            if (tried.startDay > spanEnd || tried.endDay < spanStart || tried.medicationId == change.medicationId && tried.startDay !in tryOut) continue
            val trial = tried.trial
            out += TherapyConfounder("TRIAL", tried.startDay, trial.foodItemId ?: trial.medicationDefId, trial.stored.data["title"] as String? ?: trial.kind)
        }
        data.firstSymptomEntryDay?.let { if (it > spanStart && it <= spanEnd) out += TherapyConfounder("MEASUREMENT_CHANGE", it) }

        val coverageBefore = reactions.before.includedDays.toDouble() / reactions.before.calendarDays.coerceAtLeast(1)
        val coverageAfter = reactions.after.includedDays.toDouble() / reactions.after.calendarDays.coerceAtLeast(1)
        if (before.isNotEmpty() && coverageBefore < MIN_COVERAGE) out += TherapyConfounder("LOW_COVERAGE", null, detail = "BEFORE", value = Stats.round(coverageBefore, 2))
        if (after.isNotEmpty() && coverageAfter < MIN_COVERAGE) out += TherapyConfounder("LOW_COVERAGE", null, detail = "AFTER", value = Stats.round(coverageAfter, 2))
        if (before.isNotEmpty() && after.isNotEmpty() && abs(coverageAfter - coverageBefore) > MAX_COVERAGE_GAP) {
            out += TherapyConfounder("COVERAGE_GAP", null, value = Stats.round(coverageAfter - coverageBefore, 2))
        }

        if (energy.before.includedDays > 0 && energy.after.includedDays > 0 && !BeforeAfter.equallyFilled(energy.before, energy.after)) {
            out += TherapyConfounder("ENERGY_COVERAGE", null)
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
        if (change.kind == ChangeKind.START && intakes != null && daysBefore > 0) {
            val taken = sumOn(before) { intakes[it].toDouble() }
            val share = taken / ((schedule?.dailyIntakes ?: 1.0) * daysBefore)
            if (share >= TAKEN_BEFORE_SHARE) out += TherapyConfounder("TAKEN_BEFORE", null, value = Stats.round(share, 2))
        }
        if (change.kind != ChangeKind.STOP && schedule != null) {
            val days = after.flatMap { it }.filter { it in 0 until data.days }.map { data.intakes.day(schedule.medicationId, schedule.phase, data.date(it)) }
            val planned = days.sumOf { it.planned }
            val taken = days.sumOf { minOf(it.taken, it.planned) }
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

    /** Weekly means around day [c], since when it is taken as planned now, for a small chart (weeks aligned to it); from [usual] on it was tried. */
    private fun weekly(c: Int, usual: Int, rampUp: Int, spanEnd: Int): List<TherapyWeek> {
        val out = mutableListOf<TherapyWeek>()
        var start = c - BeforeAfter.WEEK * (weeks + CONTEXT_WEEKS)
        while (start <= spanEnd) {
            val segment = when {
                start + BeforeAfter.WEEK <= usual - BeforeAfter.WEEK * weeks -> "EARLIER"
                start + BeforeAfter.WEEK <= usual -> "BEFORE"
                start < c -> "TRIAL"
                start < c + rampUp -> "RAMP_UP"
                else -> "AFTER"
            }
            var burden = 0.0
            var reactions = 0.0
            var n = 0
            val energy = (start until start + BeforeAfter.WEEK).filter { it in 0 until data.days && energyKnown[it] }.map { energyPerDay[it] }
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
                    if (energy.size >= BeforeAfter.MIN_BLOCK_DAYS) Stats.round(energy.average(), 2) else null,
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

        /** With at most one day between them, a trial and the change after it belong together. */
        private const val TRIED_BEFORE_DAYS = 2
        private const val MIN_COVERAGE = 0.6
        private const val MAX_COVERAGE_GAP = 0.2
        private const val TAKEN_BEFORE_SHARE = 0.5
        private const val MIN_ADHERENCE = 0.8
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
