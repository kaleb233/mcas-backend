package com.mcas.server.analysis

import com.mcas.core.analysis.AnalysisData
import com.mcas.core.analysis.ChangeKind
import com.mcas.core.analysis.MealObs
import com.mcas.core.analysis.Outcomes
import com.mcas.core.analysis.ReactionShifter
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reaction
import com.mcas.core.analysis.Reactions
import com.mcas.core.analysis.Safety
import com.mcas.core.analysis.Stats
import com.mcas.core.analysis.TherapyChanges
import com.mcas.core.api.ChallengeCheckDto
import com.mcas.core.api.ChallengeConfounderDto
import com.mcas.core.api.ChallengeDto
import com.mcas.core.api.ChallengeMealDto
import com.mcas.core.api.ChallengeReactionDto
import com.mcas.core.api.ChallengeStepEvalDto
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** What the evaluator needs besides the analysis data around the challenge. */
class ChallengeContext(
    /** First live meal with each food (epoch ms). */
    val firstEaten: Map<String, Long>,
    /** Candidate keys that reach "watch" in a single analysis pass (cheap, without the shift test). */
    val watch: Set<String>,
    /** Other live challenges. */
    val others: List<ChallengeDto>,
    /** Linked meals that are alive, also outside the loaded range. */
    val linkedMeals: Map<String, MealObs>,
)

/**
 * Evaluates one food challenge (docs/analysis.md, "Austesten"): finds each step's exposure, proposes
 * an outcome from the reactions in its window, lists confounders and checks the preconditions.
 * Everything is a proposal – the user confirms outcomes and sets the verdict. Never writes.
 */
class ChallengeEvaluator(
    private val challenge: ChallengeDto,
    private val data: AnalysisData,
    private val context: ChallengeContext,
    private val now: Long,
) {
    private val zone = data.zone
    private val food = challenge.foodItemId
    private val start = LocalDate.parse(challenge.startDate)
    private val startDay = dayIndex(start)
    private val startTime = dayStartOf(start)
    private val windowMs = challenge.observationHours * Reactions.HOUR
    private val today = dateOf(now)
    private val sources = ReactionSource.entries.toSet()
    private val reactions = data.reactions(sources, MIN_SEVERITY)
    private val activeLengths = LongArray(reactions.size) { ReactionShifter.activeLength(data, reactions[it]) }
    private val outcomes = Outcomes.of(LongArray(reactions.size) { reactions[it].start }, activeLengths)
    private val allReactions = data.reactions(sources, 1)
    private val mealsById: Map<String, MealObs> = data.meals.associateBy { it.id } + context.linkedMeals
    private val foodMeals = data.meals.filter { food in it.foods }.sortedBy { it.time }

    /** Days on which the food was eaten in a trial (ADR 0025) without a clock time: known is the day, nothing more. */
    private val triedDays = data.untimedFoods.filter { it.second == food }.map { it.first }.distinct().sorted()

    /** Those of the journal: a step can only be one of them, never a portion that belongs to a trial. */
    private val journalMeals = foodMeals.filter { it.entered && food !in it.tried }
    private val changes = TherapyChanges.compute(data)

    private class Exposure(val time: Long?, val source: String?, val mealId: String?, val problem: String?)

    private val exposures: List<Exposure> = resolveExposures()
    private val windowEnds: List<Long?> = challenge.steps.indices.map(::windowEnd)

    val observationEnd: Long? = challenge.steps.lastIndex.takeIf { it >= 0 }?.let { last ->
        windowEnds[last] ?: (dayStartOf(start.plusDays(challenge.steps[last].dayOffset.toLong())) + 12 * Reactions.HOUR + windowMs)
    }

    class Result(
        val stage: String,
        val nextStepIndex: Int?,
        val observationEnd: Long?,
        val steps: List<ChallengeStepEvalDto>,
        val preconditions: List<ChallengeCheckDto>,
        val confounders: List<ChallengeConfounderDto>,
        val abortRecommended: Boolean,
        val suggestedVerdict: String?,
        val suggestionReasons: List<String>,
        val foodMeals: List<ChallengeMealDto>,
    )

    fun evaluate(): Result {
        val steps = challenge.steps.indices.map(::evaluateStep)
        val nextStep = exposures.indexOfFirst { it.time == null }.takeIf { it >= 0 }
        val stage = when (challenge.status) {
            "PLANNED" -> "PLANNED"
            "ACTIVE" -> when {
                nextStep != null -> "RUNNING"
                (observationEnd ?: 0) > now -> "OBSERVING"
                else -> "READY"
            }
            else -> "FINISHED"
        }
        val abort = steps.any { step ->
            step.proposal in POSITIVE || challenge.steps[step.index].outcome in POSITIVE
        }
        val (verdict, reasons) = suggestion(steps)
        val confounders = (steps.indices.flatMap { stepConfounders(it) } + challengeConfounders()).distinctBy {
            listOf(it.kind, it.refId, it.stepIndex, it.time, it.date)
        }
        val mealsFrom = startTime - 3 * DAY
        val mealsTo = (observationEnd ?: startTime) + 2 * DAY
        return Result(
            stage = stage,
            nextStepIndex = nextStep,
            observationEnd = observationEnd,
            steps = steps,
            preconditions = preconditions(),
            confounders = confounders,
            abortRecommended = abort,
            suggestedVerdict = verdict,
            suggestionReasons = reasons,
            foodMeals = journalMeals.filter { it.time in mealsFrom..mealsTo }
                .map { ChallengeMealDto(it.id, it.time, dateOf(it.time).toString(), it.foods) },
        )
    }

    // ---- Exposures and windows -------------------------------------------------------------

    private fun resolveExposures(): List<Exposure> {
        val used = challenge.steps.mapNotNull { it.mealEntryId }.toHashSet()
        var previous: Long? = null
        return challenge.steps.map { step ->
            val planned = start.plusDays(step.dayOffset.toLong())
            val linkedId = step.mealEntryId
            val exposure = when {
                linkedId != null -> {
                    val meal = mealsById[linkedId]
                    if (meal != null && food in meal.foods) {
                        Exposure(meal.time, "LINKED", meal.id, null)
                    } else {
                        val replacement = step.time?.let { time -> journalMeals.firstOrNull { it.id !in used && abs(it.time - time) <= REPLACEMENT_MS } }
                        when {
                            replacement != null -> {
                                used += replacement.id
                                Exposure(replacement.time, "REPLACEMENT", replacement.id, "LINK_BROKEN")
                            }
                            step.time != null -> Exposure(step.time, "MANUAL", null, "LINK_BROKEN")
                            else -> Exposure(null, null, null, "LINK_BROKEN")
                        }
                    }
                }
                step.time != null -> Exposure(step.time, "MANUAL", null, null)
                else -> suggest(planned, previous, used)
            }
            exposure.time?.let { previous = it }
            exposure
        }
    }

    /** A live meal with the food on the planned day (else a day earlier or later) that no other step uses. */
    private fun suggest(planned: LocalDate, after: Long?, used: MutableSet<String>): Exposure {
        fun on(date: LocalDate) = journalMeals.filter { it.id !in used && dateOf(it.time) == date && (after == null || it.time > after) }
        val sameDay = on(planned)
        val (meal, problem) = if (sameDay.isNotEmpty()) {
            sameDay.first() to if (sameDay.size > 1) "MULTIPLE" else null
        } else {
            (on(planned.minusDays(1)) + on(planned.plusDays(1))).minByOrNull { it.time }?.let { it to "SHIFTED" }
                ?: return Exposure(null, null, null, null)
        }
        used += meal.id
        return Exposure(meal.time, "SUGGESTED", meal.id, problem)
    }

    /** Until the next step's exposure (or the start of its day, once that has begun), at most the observation time. */
    private fun windowEnd(index: Int): Long? {
        val time = exposures[index].time ?: return null
        val cap = time + windowMs
        val next = exposures.getOrNull(index + 1)?.time?.takeIf { it > time }
        return when {
            next != null -> minOf(next, cap)
            index + 1 < challenge.steps.size -> {
                val nextDay = dayStartOf(start.plusDays(challenge.steps[index + 1].dayOffset.toLong()))
                if (nextDay > time && nextDay <= now) minOf(nextDay, cap) else cap
            }
            else -> cap
        }
    }

    // ---- Steps -----------------------------------------------------------------------------

    private fun evaluateStep(index: Int): ChallengeStepEvalDto {
        val step = challenge.steps[index]
        val exposure = exposures[index]
        val planned = start.plusDays(step.dayOffset.toLong())
        val time = exposure.time
        val end = windowEnds[index]
        if (time == null || end == null) {
            return stepDto(index, planned, exposure, end, if (planned.isAfter(today)) "PLANNED" else "NOT_LOGGED")
        }
        val upTo = minOf(end, now)
        val chance = chance(time, end)
        val shown = allReactions.filter { reaction ->
            reaction.start >= time && reaction.start < upTo && (reaction.maxSeverity >= MIN_SEVERITY || reaction.episodeId != null || Safety.critical(reaction))
        }.map { reactionDto(it, time) }
        fun dto(proposal: String, reason: String? = null, dates: List<Int> = emptyList(), mild: Int = 0) =
            stepDto(index, planned, exposure, end, proposal, reason, dates, shown, mild, chance)

        val critical = data.events.any { Safety.critical(it) && it.time >= time && it.time < upTo } ||
            data.episodes.any { it.grade >= 3 && it.start >= time && it.start < upTo }
        if (critical) return dto("SEVERE")
        val active = reactions.indices.firstOrNull { reactions[it].start < time && time < reactions[it].start + activeLengths[it] }
        if (active != null) return dto("UNCLEAR", "ACTIVE_REACTION", listOf(dayOfTime(reactions[active].start)))
        if (reactions.any { it.start >= time && it.start < upTo }) return dto("REACTION")
        val firstDay = dayOfTime(time)
        val lastDay = dayOfTime(upTo - 1)
        val untimedLater = (firstDay + 1..lastDay).filter(::untimed)
        if (untimedLater.isNotEmpty()) return dto("REACTION", "UNTIMED_LATER", untimedLater)
        if (untimed(firstDay)) return dto("UNCLEAR", "UNTIMED_SAME_DAY", listOf(firstDay))
        if (end > now) return dto("RUNNING")
        val missing = (firstDay..dayOfTime(end - 1)).filter { !data.isObserved(it) }
        if (missing.isNotEmpty()) return dto("UNCLEAR", "UNOBSERVED", missing)
        if (masked(time, end)) return dto("UNCLEAR", "MASKED")
        val mild = data.events.count { it.source == ReactionSource.SYMPTOM && it.severity == 1 && it.time >= time && it.time < end }
        if (mild > 0) return dto("MILD", mild = mild)
        return dto("NONE")
    }

    private fun stepDto(
        index: Int,
        planned: LocalDate,
        exposure: Exposure,
        end: Long?,
        proposal: String,
        reason: String? = null,
        reasonDays: List<Int> = emptyList(),
        reactions: List<ChallengeReactionDto> = emptyList(),
        mild: Int = 0,
        chance: Chance? = null,
    ): ChallengeStepEvalDto {
        val confirmed = challenge.steps[index].outcome
        return ChallengeStepEvalDto(
            index = index,
            plannedDate = planned.toString(),
            exposureTime = exposure.time,
            exposureSource = exposure.source,
            mealId = exposure.mealId,
            linkProblem = exposure.problem,
            windowEnd = end,
            windowComplete = end != null && end <= now,
            proposal = proposal,
            reason = reason,
            reasonDates = reasonDays.map { data.date(it).toString() },
            reactions = reactions,
            mildSymptoms = mild,
            chance8h = chance?.within8h?.let { Stats.round(it, 2) },
            chanceWindow = chance?.withinWindow?.let { Stats.round(it, 2) },
            chanceComparisons = chance?.comparisons ?: 0,
            confirmedDiffers = confirmed != null && proposal in DEFINITE && proposal != confirmed,
        )
    }

    private fun reactionDto(reaction: Reaction, exposure: Long): ChallengeReactionDto {
        val delay = reaction.start - exposure
        return ChallengeReactionDto(
            start = reaction.start,
            delayMin = (delay / 60_000).toInt(),
            band = when {
                delay < 2 * Reactions.HOUR -> "0-2"
                delay < 8 * Reactions.HOUR -> "2-8"
                else -> "8+"
            },
            maxSeverity = reaction.maxSeverity,
            grade = reaction.grade,
            organSystems = reaction.organSystems.sorted(),
            approximate = reaction.approximate,
            critical = Safety.critical(reaction),
            episodeId = reaction.episodeId,
            competing = competing(reaction.start),
        )
    }

    /** As-needed or emergency medication, a newly started medication or an extra dose could hide a reaction. */
    private fun masked(time: Long, end: Long): Boolean {
        if (data.meds.any { isRescue(it.medicationId) && it.time >= time - RESCUE_BEFORE_MS && it.time < end && !outcomes.active(it.time) }) return true
        val firstDay = dayOfTime(time)
        val lastDay = dayOfTime(end - 1)
        if (changes.any { it.kind == ChangeKind.START && it.day in (firstDay - 7)..lastDay }) return true
        return data.schedules.any { schedule ->
            (maxOf(firstDay, schedule.startDay)..minOf(lastDay, schedule.endDay ?: lastDay)).any { data.intakes.beyondPlan(schedule.medicationId, schedule.phase, data.date(it)) }
        }
    }

    private class Chance(val within8h: Double, val withinWindow: Double, val comparisons: Int)

    /**
     * How often a reaction starts anyway: the same clock time (±1 h) on observed days in the 56 days
     * before the start, outside active reactions, with every day of the comparison window observed.
     * Only days of a time in which about as many days count as now (see [Stretches]): where quiet days
     * are missing, reactions look more frequent than they are. A bad day without a clock time counts as
     * one that may have begun in the window, just as it does for a step.
     */
    private fun chance(time: Long, end: Long): Chance? {
        val offset = time - dayStartOf(dateOf(time))
        val length = end - time
        val level = data.stretches.level(dayOfTime(time).coerceIn(0, data.days - 1))
        fun reacted(from: Long, to: Long) = outcomes.any(from, to) || (data.dayOf(from)..data.dayOf(to)).any { day -> data.untimedFrom(day)?.let { to > it } == true }
        var n = 0
        var within8h = 0
        var withinWindow = 0
        for (day in startDay - CHANCE_DAYS until startDay) {
            if (!data.isObserved(day) || data.stretches.level(day) != level) continue
            for (jitter in JITTER) {
                val at = data.dayStart[day] + offset + jitter
                if (at + length > startTime || outcomes.active(at)) continue
                if ((data.dayOf(at)..data.dayOf(at + length)).any { !data.isObserved(it) }) continue
                n++
                if (reacted(at, at + minOf(length, 8 * Reactions.HOUR))) within8h++
                if (reacted(at, at + length)) withinWindow++
            }
        }
        return if (n >= MIN_COMPARISONS) Chance(within8h.toDouble() / n, withinWindow.toDouble() / n, n) else null
    }

    // ---- Verdict suggestion ----------------------------------------------------------------

    private fun suggestion(steps: List<ChallengeStepEvalDto>): Pair<String?, List<String>> {
        val effective = steps.map { challenge.steps[it.index].outcome ?: it.proposal }
        if ("SEVERE" in effective) return "NOT_TOLERATED" to listOf("SEVERE")
        val first = effective.indexOf("REACTION")
        if (first >= 0) {
            val step = steps[first]
            if (effective.count { it == "REACTION" } == 1) {
                val reaction = step.reactions.minByOrNull { it.start }
                val late = reaction == null || reaction.band == "8+"
                if (late) return "UNCLEAR" to listOf("LATE_REACTION")
                if ((step.chance8h ?: 0.0) >= HIGH_CHANCE) return "UNCLEAR" to listOf("HIGH_CHANCE")
            }
            if (first == 0) return "NOT_TOLERATED" to listOf("FIRST_STEP")
            val earlier = steps.subList(0, first)
            if (earlier.all { it.windowComplete } && effective.subList(0, first).all { it == "NONE" || it == "MILD" }) {
                val consecutive = challenge.steps[first].dayOffset - challenge.steps[first - 1].dayOffset <= 1
                return "DOSE_DEPENDENT" to listOfNotNull("LATER_STEP", if (consecutive) "CUMULATIVE_POSSIBLE" else null)
            }
            return "UNCLEAR" to listOf("UNCLEAR_STEPS")
        }
        if (challenge.status == "ABORTED") return null to listOf("ABORTED")
        val complete = steps.isNotEmpty() && steps.all { it.exposureTime != null && it.windowComplete }
        if (complete && effective.all { it == "NONE" || it == "MILD" }) return "TOLERATED" to emptyList()
        return "UNCLEAR" to listOf(if (complete) "UNCLEAR_STEPS" else "INCOMPLETE")
    }

    // ---- Confounders -----------------------------------------------------------------------

    private fun stepConfounders(index: Int): List<ChallengeConfounderDto> {
        val time = exposures[index].time ?: return emptyList()
        val end = windowEnds[index] ?: return emptyList()
        val stepMeal = exposures[index].mealId
        val out = mutableListOf<ChallengeConfounderDto>()
        for (meal in data.meals) {
            if (meal.time < time - DAY || meal.time >= end) continue
            for (other in meal.foods) {
                if (other == food) continue
                val kind = when {
                    isNew(other) -> "NEW_FOOD"
                    isSuspect(other) -> "SUSPECT_FOOD"
                    else -> continue
                }
                out += confounder(kind, meal.time, other, index, inStepMeal = meal.id == stepMeal)
            }
        }
        val firstDay = dayOfTime(time)
        val lastDay = dayOfTime(end - 1)
        for (tag in data.tagObs) {
            val info = data.tags[tag.tagId] ?: continue
            val at = tag.time
            if (isRiskTag(tag.tagId, info.category)) {
                if (at != null && at >= time - DAY && at < end) out += confounder("TRIGGER_TAG", at, tag.tagId, index)
                if (at == null && tag.day in firstDay - 1..lastDay) out += confounder("TRIGGER_TAG", null, tag.tagId, index, day = tag.day)
            }
            if (info.category == "ACTIVITY" && at != null && at >= time && at <= time + ACTIVITY_MS) {
                out += confounder("ACTIVITY", at, tag.tagId, index)
            }
        }
        for (med in data.meds) {
            if (isRescue(med.medicationId) && med.time >= time - RESCUE_BEFORE_MS && med.time < end) {
                out += confounder("RESCUE_MEDICATION", med.time, med.medicationId, index)
            }
        }
        for (reaction in reactions) {
            if (reaction.start >= time - DAY && reaction.start < time) out += confounder("RECENT_REACTION", reaction.start, reaction.episodeId, index)
        }
        return out
    }

    /** New or suspect foods and trigger tags in the 8 h before a reaction onset. */
    private fun competing(onset: Long): List<ChallengeConfounderDto> {
        val out = mutableListOf<ChallengeConfounderDto>()
        for (meal in data.meals) {
            if (meal.time < onset - COMPETING_MS || meal.time >= onset) continue
            for (other in meal.foods) {
                if (other == food) continue
                if (isNew(other)) out += confounder("NEW_FOOD", meal.time, other, null)
                else if (isSuspect(other)) out += confounder("SUSPECT_FOOD", meal.time, other, null)
            }
        }
        for (tag in data.tagObs) {
            val at = tag.time ?: continue
            val info = data.tags[tag.tagId] ?: continue
            if (isRiskTag(tag.tagId, info.category) && at >= onset - COMPETING_MS && at < onset) out += confounder("TRIGGER_TAG", at, tag.tagId, null)
        }
        return out.distinctBy { it.kind to it.refId }
    }

    private fun challengeConfounders(): List<ChallengeConfounderDto> {
        val end = observationEnd ?: return emptyList()
        val endDay = dayOfTime(end - 1)
        val out = mutableListOf<ChallengeConfounderDto>()
        for (change in changes) {
            if (change.kind == ChangeKind.RAMPED || change.trial != null || change.day !in startDay - 7..endDay) continue
            out += confounder("MEDICATION_CHANGE", null, change.medicationId, stepAt(dayStartOfIndex(change.day)), day = change.day)
        }
        val used = exposures.mapNotNull { it.mealId }.toSet()
        for (meal in foodMeals) {
            if (meal.id !in used && meal.time >= startTime && meal.time < end) out += confounder("EXTRA_EXPOSURE", meal.time, meal.id, stepAt(meal.time))
        }
        for (day in triedDays) if (day in startDay..endDay) out += confounder("EXTRA_EXPOSURE", null, null, stepAt(dayStartOfIndex(day) + 12 * Reactions.HOUR), day = day)
        for (other in context.others) {
            if (other.id == challenge.id) continue
            val otherStart = LocalDate.parse(other.startDate)
            val otherEnd = otherStart.plusDays((other.steps.maxOfOrNull { it.dayOffset } ?: 0) + other.observationHours / 24L + 1)
            if (!otherStart.isAfter(dateOf(end)) && !otherEnd.isBefore(start)) out += confounder("OTHER_CHALLENGE", null, other.id, null, day = dayIndex(otherStart))
        }
        for (other in data.trials) {
            if (other.startDay > endDay || other.endDay < startDay || other.trial.foodItemId == food) continue
            out += confounder("TRIAL", null, other.trial.foodItemId ?: other.trial.medicationDefId, null, day = other.startDay)
        }
        for (day in startDay..minOf(endDay, dayOfTime(now) - 1)) {
            if (!data.isObserved(day)) out += confounder("MISSING_DATA", null, null, stepAt(dayStartOfIndex(day) + 12 * Reactions.HOUR), day = day)
        }
        return out
    }

    private fun stepAt(time: Long): Int? = exposures.indices.firstOrNull { index ->
        val from = exposures[index].time
        val to = windowEnds[index]
        from != null && to != null && time >= from && time < to
    }

    private fun confounder(kind: String, time: Long?, refId: String?, stepIndex: Int?, inStepMeal: Boolean = false, day: Int? = null) =
        ChallengeConfounderDto(
            kind = kind,
            time = time,
            date = (day?.let { data.date(it) } ?: time?.let(::dateOf))?.toString(),
            refId = refId,
            stepIndex = stepIndex,
            inStepMeal = inStepMeal,
        )

    // ---- Preconditions ---------------------------------------------------------------------

    fun preconditions(): List<ChallengeCheckDto> = listOf(stableDays(), medication(), washout(), knownFoods(), otherChallenge())

    private val firstExposure: Long get() = exposures.firstNotNullOfOrNull { it.time } ?: startTime
    private val daysBefore: IntRange get() = startDay - STABLE_DAYS until startDay
    private val beforeIsPast: Boolean get() = start.minusDays(1).isBefore(today)

    private fun stableDays(): ChallengeCheckDto {
        if (!beforeIsPast) return ChallengeCheckDto("STABLE_DAYS", "UNKNOWN", listOf("FUTURE"))
        val reasons = mutableListOf<String>()
        val dates = sortedSetOf<String>()
        val reactionDays = daysBefore.filter { day -> untimed(day) || reactions.any { dayOfTime(it.start) == day } }
        if (reactionDays.isNotEmpty()) {
            reasons += "REACTION"
            reactionDays.forEach { dates += data.date(it).toString() }
        }
        val openEpisodes = data.episodes.filter { it.end == null && it.start >= startTime - 7 * DAY && it.start < firstExposure }
        if (openEpisodes.isNotEmpty()) {
            reasons += "OPEN_EPISODE"
            openEpisodes.forEach { dates += it.date }
        }
        val beforeFirstStep = reactions.filter { it.start >= startTime && it.start < firstExposure }
        if (beforeFirstStep.isNotEmpty()) {
            reasons += "REACTION_BEFORE_FIRST_STEP"
            beforeFirstStep.forEach { dates += it.date }
        }
        if (reasons.isNotEmpty()) return ChallengeCheckDto("STABLE_DAYS", "WARN", reasons, dates.toList())
        val unobserved = daysBefore.filter { !data.isObserved(it) }
        if (unobserved.isNotEmpty()) return ChallengeCheckDto("STABLE_DAYS", "UNKNOWN", listOf("UNOBSERVED"), unobserved.map { data.date(it).toString() })
        return ChallengeCheckDto("STABLE_DAYS", "OK")
    }

    private fun medication(): ChallengeCheckDto {
        val recent = changes.filter { it.kind != ChangeKind.RAMPED && it.day in startDay - 7..startDay }
        val ramping = changes.filter {
            (it.kind == ChangeKind.START || it.kind == ChangeKind.DOSE_CHANGE) && it.rampUpDays > 0 &&
                it.day < startDay - 7 && startDay < it.day + it.rampUpDays
        }
        if (recent.isNotEmpty() || ramping.isNotEmpty()) {
            return ChallengeCheckDto(
                "MEDICATION",
                "WARN",
                listOfNotNull(if (recent.isNotEmpty()) "CHANGE" else null, if (ramping.isNotEmpty()) "RAMP_UP" else null),
                (recent + ramping).map { data.date(it.day).toString() }.distinct(),
                (recent + ramping).map { it.medicationId }.distinct(),
            )
        }
        val unscheduled = changes.filter { it.estimated && it.kind == ChangeKind.START && it.day < startDay }
            .filter { regimenStart ->
                changes.none { it.estimated && it.kind == ChangeKind.STOP && it.medicationId == regimenStart.medicationId && it.day in regimenStart.day + 1..startDay }
            }
            .map { it.medicationId }.distinct()
        if (unscheduled.isNotEmpty()) return ChallengeCheckDto("MEDICATION", "UNKNOWN", listOf("PHASES_MISSING"), refIds = unscheduled)
        return ChallengeCheckDto("MEDICATION", "OK")
    }

    private fun washout(): ChallengeCheckDto {
        val stepMeals = exposures.mapNotNull { it.mealId }.toSet()
        val eaten = foodMeals.filter { it.id !in stepMeals && it.time >= startTime - STABLE_DAYS * DAY && it.time < firstExposure }.map { dayOfTime(it.time) } +
            triedDays.filter { it in startDay - STABLE_DAYS..dayOfTime(firstExposure) }
        if (eaten.isNotEmpty()) return ChallengeCheckDto("WASHOUT", "WARN", listOf("EATEN"), eaten.distinct().sorted().map { data.date(it).toString() })
        return unverifiedDaysBefore("WASHOUT") ?: ChallengeCheckDto("WASHOUT", "OK")
    }

    private fun knownFoods(): ChallengeCheckDto {
        val stepMeals = exposures.mapNotNull { it.mealId }.toSet()
        val considered = data.meals.filter { it.day in daysBefore || it.id in stepMeals }.flatMap { it.foods }.filter { it != food }.distinct()
        val counts = HashMap<String, Int>()
        for (meal in data.meals) {
            if (meal.time < startTime - KNOWN_DAYS * DAY || meal.time >= startTime) continue
            meal.foods.forEach { counts.merge(it, 1, Int::plus) }
        }
        val doubtful = considered.filter { (counts[it] ?: 0) < KNOWN_MIN_MEALS || isSuspect(it) }
        if (doubtful.isNotEmpty()) return ChallengeCheckDto("KNOWN_FOODS", "WARN", listOf("UNKNOWN_OR_SUSPECT"), refIds = doubtful.sorted())
        if (considered.isEmpty()) unverifiedDaysBefore("KNOWN_FOODS")?.let { return it }
        return ChallengeCheckDto("KNOWN_FOODS", "OK")
    }

    /** UNKNOWN when the days before the start lie in the future or are not fully logged (with the dates). */
    private fun unverifiedDaysBefore(key: String): ChallengeCheckDto? {
        if (!beforeIsPast) return ChallengeCheckDto(key, "UNKNOWN", listOf("FUTURE"))
        val unobserved = daysBefore.filter { !data.isObserved(it) }
        if (unobserved.isEmpty()) return null
        return ChallengeCheckDto(key, "UNKNOWN", listOf("UNOBSERVED"), unobserved.map { data.date(it).toString() })
    }

    private fun otherChallenge(): ChallengeCheckDto {
        val active = context.others.filter { it.id != challenge.id && it.status == "ACTIVE" }
        val trial = data.trials.any { startDay in it.startDay..it.endDay }
        return if (active.isEmpty() && !trial) ChallengeCheckDto("OTHER_CHALLENGE", "OK")
        else ChallengeCheckDto("OTHER_CHALLENGE", "WARN", listOfNotNull("ACTIVE".takeIf { active.isNotEmpty() }, "TRIAL".takeIf { trial }), refIds = active.map { it.id })
    }

    // ---- Helpers ---------------------------------------------------------------------------

    private fun isNew(foodId: String) = (context.firstEaten[foodId] ?: Long.MAX_VALUE) >= startTime

    private fun isSuspect(foodId: String) = data.foods[foodId]?.tolerance in SUSPECT_TOLERANCES || "food:$foodId" in context.watch

    private fun isRiskTag(tagId: String, category: String) = category in RISK_TAG_CATEGORIES || "tag:$tagId" in context.watch

    private fun isRescue(medicationId: String) = data.medications[medicationId]?.let { it.asNeeded || it.kind == "EMERGENCY" } == true

    private fun untimed(day: Int) = day in 0 until data.days && data.untimedReactionDays[day]

    private fun dayIndex(date: LocalDate) = ChronoUnit.DAYS.between(data.from, date).toInt()

    private fun dateOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    private fun dayOfTime(time: Long) = dayIndex(dateOf(time))

    private fun dayStartOf(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun dayStartOfIndex(day: Int) = dayStartOf(data.date(day))

    companion object {
        const val MIN_SEVERITY = 2
        const val DAY = 24 * Reactions.HOUR
        private const val REPLACEMENT_MS = 3 * Reactions.HOUR
        private const val RESCUE_BEFORE_MS = 12 * Reactions.HOUR
        private const val ACTIVITY_MS = 4 * Reactions.HOUR
        private const val COMPETING_MS = 8 * Reactions.HOUR
        private const val CHANCE_DAYS = 56
        private const val MIN_COMPARISONS = 10
        private const val HIGH_CHANCE = 0.5
        const val STABLE_DAYS = 3
        private const val KNOWN_DAYS = 90
        private const val KNOWN_MIN_MEALS = 3
        private val JITTER = longArrayOf(-Reactions.HOUR, 0, Reactions.HOUR)
        private val POSITIVE = setOf("REACTION", "SEVERE")
        private val DEFINITE = setOf("SEVERE", "UNCLEAR", "REACTION", "MILD", "NONE")
        val SUSPECT_TOLERANCES = setOf("AVOID", "DOSE_DEPENDENT", "TESTING")
        val RISK_TAG_CATEGORIES = setOf("TRIGGER", "ENVIRONMENT")
    }
}
