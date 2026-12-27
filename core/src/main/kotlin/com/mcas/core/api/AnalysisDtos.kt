package com.mcas.core.api

import kotlinx.serialization.Serializable

@Serializable
data class LatencyBinDto(val window: String, val n: Int, val observed: Int, val expected: Double)

@Serializable
data class CoExposureDto(val key: String, val count: Int, val share: Double)

@Serializable
data class WithoutDto(val key: String, val n: Int, val observed: Int, val expected: Double, val ratio: Double?)

/** One trigger candidate: a food, a food property, a preparation or a timed tag. */
@Serializable
data class TriggerCandidateDto(
    val key: String,
    /** FOOD, FLAG, PREPARATION or TAG. */
    val kind: String,
    /** Food/tag id, flag name (histamine, liberator, dao) or preparation. */
    val refId: String,
    /** All exposures in the range. */
    val exposures: Int,
    /** Exposures that could be assessed (observed window, outside reactions, with comparisons). */
    val n: Int,
    val notAssessable: Int,
    val observed: Int,
    val expected: Double,
    val ratio: Double?,
    val ratioLow: Double?,
    val ratioHigh: Double?,
    val z: Double,
    /** SUSPICIOUS, WATCH, NO_SIGNAL, NOT_ASSESSABLE or TOO_LITTLE_DATA. */
    val category: String,
    /** Extra reaction risk per exposure that the data cannot rule out (one-sided 95 %). */
    val excessRiskUpper: Double?,
    val latency: List<LatencyBinDto>,
    val sameMeal: List<CoExposureDto>,
    val before: List<CoExposureDto>,
    val without: WithoutDto?,
    /** Grade ≥ 3 or airway/circulation symptoms after it: re-test only with a doctor. */
    val severe: Boolean,
    /** Exposures within 2 h of an as-needed medication (a reaction may have been suppressed). */
    val masked: Int,
    val lastSeen: String?,
    val medianLatencyMin: Int?,
)

@Serializable
data class AnalysisBlockDto(val from: String, val to: String, val reason: String, val refId: String?)

@Serializable
data class TriggerReportDto(
    val from: String,
    val to: String,
    val days: Int,
    val observedDays: Int,
    val window: String,
    val sources: List<String>,
    val minSeverity: Int,
    val reactions: Int,
    val approximateReactions: Int,
    /** Candidates with enough data to be tested. */
    val tested: Int,
    val threshold: Double?,
    val shifts: Int,
    val chanceWatch: Double,
    val blocks: List<AnalysisBlockDto>,
    val candidates: List<TriggerCandidateDto>,
)

@Serializable
data class TriggerOccurrenceDto(
    val time: Long,
    val date: String,
    val mealId: String?,
    val dayTagId: String?,
    val foodIds: List<String>,
    /** COUNTED, DURING_REACTION, UNOBSERVED or NO_COMPARISON. */
    val status: String,
    val recent: Boolean,
    val expected: Double?,
    val reactionStart: Long?,
    val reactionDate: String?,
    val delayMin: Int?,
    val severity: Int?,
    val grade: Int?,
    val organSystems: List<String>,
    val approximate: Boolean,
    val episodeId: String?,
)

@Serializable
data class TriggerDetailDto(
    val candidate: TriggerCandidateDto,
    val window: String,
    val threshold: Double?,
    val occurrences: List<TriggerOccurrenceDto>,
)

@Serializable
data class DayFeatureDto(
    val key: String,
    /** FOOD, PREPARATION, TAG, NIGHT_WAKES, LATE_BEDTIME or LOW_FLUID. */
    val kind: String,
    val refId: String,
    /** 0 = same day (before the first reaction), 1 = the day before. */
    val lag: Int,
    val n: Int,
    val notAssessable: Int,
    val observed: Int,
    val expected: Double,
    val ratio: Double?,
    val ratioLow: Double?,
    val ratioHigh: Double?,
    val z: Double,
    val category: String,
    val excessRiskUpper: Double?,
    /**
     * Re-test only with a doctor: airway/circulation symptoms came within 24 h after it, or a reaction with any of them began by then, or one of
     * grade ≥ 3 was there until the end of the next day. Never for nights, bedtimes and fluids. Servers before [API_REVISION] 7 do not send it.
     */
    val severe: Boolean = false,
)

@Serializable
data class DayReportDto(
    val from: String,
    val to: String,
    /** REACTION or ENERGY. */
    val outcome: String,
    val sources: List<String>,
    val minSeverity: Int,
    val days: Int,
    val badDays: Int,
    val tested: Int,
    val threshold: Double?,
    val shifts: Int,
    val chanceWatch: Double,
    val features: List<DayFeatureDto>,
)

@Serializable
data class CorrelationDto(
    val x: String,
    val y: String,
    val lag: Int,
    val n: Int,
    val nEff: Double,
    val rho: Double,
    val low: Double,
    val high: Double,
    val robust: Boolean,
)

@Serializable
data class CorrelationReportDto(
    val from: String,
    val to: String,
    val series: List<String>,
    val outcomes: List<String>,
    val pairs: List<CorrelationDto>,
    /** Body position of the restingHr and systolic series (the one with the most measurement days). */
    val vitalsPosition: String?,
)

@Serializable
data class FoodStatDto(
    val foodId: String,
    val eaten: Int,
    val lastEaten: String?,
    val n: Int,
    val observed: Int,
    val expected: Double,
    val ratio: Double?,
    val category: String,
    val severe: Boolean,
)

@Serializable
data class FoodStatsDto(val from: String, val to: String, val window: String, val foods: List<FoodStatDto>)

@Serializable
data class KpiDto(
    val key: String,
    /** "avg" (per day with a value) or "sum". */
    val aggregate: String,
    val last7: Double?,
    val previous7: Double?,
    val last30: Double?,
)

@Serializable
data class RecentReactionDto(
    val start: Long,
    val date: String,
    val episodeId: String?,
    val grade: Int?,
    val maxSeverity: Int,
    val organSystems: List<String>,
    val approximate: Boolean,
    val events: Int,
)

@Serializable
data class OverviewDto(
    val today: String,
    val kpis: List<KpiDto>,
    val sparkDates: List<String>,
    val spark: Map<String, List<Double?>>,
    val recentReactions: List<RecentReactionDto>,
    val hints: List<TriggerCandidateDto>,
    val hintsFrom: String?,
    val hintsTo: String?,
    val hintsTested: Int,
    val hasData: Boolean,
    val activeChallenge: ActiveChallengeDto? = null,
)

// ---- Therapy phases ----------------------------------------------------------------------

@Serializable
data class AdherenceWeekDto(val weekStart: String, val planned: Int, val taken: Int, val ratio: Double?)

@Serializable
data class AdherenceDayDto(val date: String, val planned: Int, val taken: Int, val logged: Boolean)

/**
 * Planned against taken intakes. Where they count without an entry, what is planned was taken unless it was left out
 * (ADR 0023); otherwise entries count, and days without any medication entry are not logged, not missed.
 */
@Serializable
data class AdherenceDto(
    val scheduleId: String,
    val planned: Int,
    /** Intakes up to the plan per day. */
    val taken: Int,
    /** Intakes beyond the plan. */
    val extra: Int,
    val loggedDays: Int,
    val unloggedDays: Int,
    val ratio: Double?,
    val last28Ratio: Double?,
    val weeks: List<AdherenceWeekDto>,
    val days: List<AdherenceDayDto>,
    /** Intakes that count without an entry, and planned ones that were left out. */
    val assumed: Int = 0,
    val skipped: Int = 0,
)

@Serializable
data class TherapyEffectDto(
    /** REACTIONS (per 30 days), BURDEN or ENERGY (means per day); less is better except for the energy. */
    val metric: String,
    val before: Double?,
    val after: Double?,
    val beforeTotal: Double,
    val afterTotal: Double,
    /** after − before with its 95 % range. */
    val diff: Double?,
    val low: Double?,
    val high: Double?,
    /** LOWER, HIGHER, NO_CLEAR_DIFFERENCE, COUNTS_ONLY, TOO_LITTLE_DATA, NOT_COMPARABLE or RUNNING. */
    val category: String,
    /** The before window was worse than usual: an improvement afterwards is expected anyway. */
    val beforeAboveUsual: Boolean,
    /** Counting all observed days instead of routine days gives another category. */
    val daySelectionSensitive: Boolean,
)

@Serializable
data class TherapyConfounderDto(
    /**
     * OTHER_CHANGE, CHALLENGE, TRIAL (detail: its kind, or the title of a habit), MEASUREMENT_CHANGE, EVENING_COVERAGE,
     * BURDEN_GUESSED, LOW_COVERAGE, COVERAGE_GAP, ENERGY_COVERAGE, RESCUE_CHANGE, TAKEN_BEFORE or LOW_ADHERENCE.
     */
    val kind: String,
    val date: String?,
    val refId: String?,
    val detail: String?,
    val value: Double?,
)

@Serializable
data class TherapyWeekDto(
    val weekStart: String,
    /** EARLIER, BEFORE, RAMP_UP or AFTER. */
    val segment: String,
    val burden: Double?,
    val reactionsPer30: Double?,
    val energy: Double? = null,
)

@Serializable
data class TherapyChangeDto(
    val scheduleId: String,
    val medicationDefId: String,
    /** START, DOSE_CHANGE or STOP. */
    val kind: String,
    val date: String,
    val rampUpDays: Int,
    val beforeFrom: String?,
    val beforeTo: String?,
    val afterFrom: String?,
    val afterTo: String?,
    val beforeDays: Int,
    val beforeIncluded: Int,
    val afterDays: Int,
    val afterIncluded: Int,
    val reactions: TherapyEffectDto,
    val burden: TherapyEffectDto,
    val confounders: List<TherapyConfounderDto>,
    val weeks: List<TherapyWeekDto>,
    /** The energy on every day that has a value, whatever else was entered; null from servers before API revision 4. */
    val energy: TherapyEffectDto? = null,
    /** Days with an energy value before and after the change. */
    val energyDaysBefore: Int = 0,
    val energyDaysAfter: Int = 0,
)

@Serializable
data class TherapyReportDto(
    val from: String,
    val to: String,
    val windowDays: Int,
    /** Comparisons with a range: about 5 % of them look different by chance alone. */
    val comparisons: Int,
    val adherence: List<AdherenceDto>,
    val changes: List<TherapyChangeDto>,
)

// ---- Food challenges -----------------------------------------------------------------------

@Serializable
data class ChallengeCheckDto(
    /** STABLE_DAYS, MEDICATION, WASHOUT, KNOWN_FOODS or OTHER_CHALLENGE. */
    val key: String,
    /** OK, WARN or UNKNOWN. */
    val status: String,
    /** Why: OPEN_EPISODE, RAMP_UP, PHASES_MISSING, FUTURE, … (empty when OK). */
    val reasons: List<String> = emptyList(),
    val dates: List<String> = emptyList(),
    val refIds: List<String> = emptyList(),
)

@Serializable
data class ChallengeConfounderDto(
    /**
     * NEW_FOOD, SUSPECT_FOOD, TRIGGER_TAG, ACTIVITY, RESCUE_MEDICATION, RECENT_REACTION, MEDICATION_CHANGE,
     * EXTRA_EXPOSURE, OTHER_CHALLENGE, TRIAL (refId: the food or medication, null for a habit) or MISSING_DATA.
     */
    val kind: String,
    val time: Long?,
    val date: String?,
    val refId: String?,
    /** Step whose window it falls into; null for the whole challenge. */
    val stepIndex: Int?,
    /** A suspect food in the step meal itself – the strongest confounder. */
    val inStepMeal: Boolean = false,
)

@Serializable
data class ChallengeReactionDto(
    val start: Long,
    val delayMin: Int,
    /** 0-2, 2-8 or 8+ hours after the exposure. */
    val band: String,
    val maxSeverity: Int,
    val grade: Int?,
    val organSystems: List<String>,
    val approximate: Boolean,
    /** Grade ≥ 3 or airway/circulation symptoms. */
    val critical: Boolean,
    val episodeId: String?,
    /** New or suspect foods and trigger tags in the 8 h before the onset. */
    val competing: List<ChallengeConfounderDto>,
)

@Serializable
data class ChallengeStepEvalDto(
    val index: Int,
    val plannedDate: String,
    val exposureTime: Long?,
    /** LINKED, SUGGESTED, REPLACEMENT or MANUAL. */
    val exposureSource: String?,
    val mealId: String?,
    /** LINK_BROKEN, MULTIPLE or SHIFTED. */
    val linkProblem: String?,
    val windowEnd: Long?,
    val windowComplete: Boolean,
    /** NOT_LOGGED, PLANNED, SEVERE, UNCLEAR, REACTION, RUNNING, MILD or NONE. */
    val proposal: String,
    /** ACTIVE_REACTION, UNTIMED_LATER, UNTIMED_SAME_DAY, UNOBSERVED or MASKED. */
    val reason: String?,
    val reasonDates: List<String>,
    val reactions: List<ChallengeReactionDto>,
    val mildSymptoms: Int,
    /** Share of comparable times before the challenge with a reaction onset within 8 h / within this window. */
    val chance8h: Double?,
    val chanceWindow: Double?,
    val chanceComparisons: Int,
    /** The proposal no longer matches the confirmed outcome (e.g. after a later import). */
    val confirmedDiffers: Boolean,
)

@Serializable
data class SafetyReasonDto(
    /** SEVERE_REACTION, CRITICAL_SYMPTOM, CRITICAL_UNTIMED, LINKED_EPISODE, CHALLENGE_SEVERE or TRIAL_REACTION (while it was tried). */
    val kind: String,
    val time: Long,
    val date: String,
    val grade: Int?,
    val organSystems: List<String>,
    val delayMin: Int?,
    val episodeId: String?,
    val challengeId: String?,
    val trialId: String? = null,
)

@Serializable
data class ChallengeSafetyDto(
    /** Only after medical consultation: starting needs an explicit confirmation. */
    val required: Boolean,
    /** The person has confirmed that a doctor knows, and that covers every reason. */
    val confirmed: Boolean,
    val reasons: List<SafetyReasonDto>,
    /** The entries behind the reasons, as `<entry>:<severity>`. Whoever confirms sends back what they have seen (`safetyConfirmedFor`). */
    val known: List<String> = emptyList(),
)

@Serializable
data class ChallengeMealDto(val id: String, val time: Long, val date: String, val foodIds: List<String>)

@Serializable
data class ChallengeEvaluationDto(
    val challenge: ChallengeDto,
    /** PLANNED, RUNNING, OBSERVING, READY or FINISHED. */
    val stage: String,
    val nextStepIndex: Int?,
    val observationEnd: Long?,
    val steps: List<ChallengeStepEvalDto>,
    val preconditions: List<ChallengeCheckDto>,
    val confounders: List<ChallengeConfounderDto>,
    val safety: ChallengeSafetyDto,
    /** A step had a reaction from severity 2 or a critical symptom. */
    val abortRecommended: Boolean,
    /** Only a suggestion; the verdict is always set by the user. */
    val suggestedVerdict: String?,
    val suggestionReasons: List<String>,
    /** Meals with the food around the challenge, to link steps. */
    val foodMeals: List<ChallengeMealDto>,
)

@Serializable
data class ChallengePrecheckDto(
    val preconditions: List<ChallengeCheckDto>,
    val safety: ChallengeSafetyDto,
    val activeChallengeId: String?,
)

@Serializable
data class ActiveChallengeDto(
    val id: String,
    val foodItemId: String,
    val stage: String,
    val nextStepIndex: Int?,
    val nextStepDate: String?,
    val nextStepAmount: String?,
    val observationEnd: Long?,
    val abortRecommended: Boolean,
    val safetyRequired: Boolean,
    val confounders: Int,
)

// ---- Lab report ----------------------------------------------------------------------------

@Serializable
data class LabReportDto(
    /** Tests that have at least one value. */
    val tests: List<LabTestReportDto>,
    /** One entry per acute tryptase value, newest first. */
    val tryptase: List<TryptaseRuleDto>,
)

@Serializable
data class LabTestReportDto(
    val labTestId: String,
    val count: Int,
    val latest: LabResultDto?,
    /** HIGH or LOW: the latest value against its own reference. */
    val latestFlag: String?,
    /** One series per group of comparable units; values are only converted within a group. */
    val series: List<LabSeriesDto>,
)

@Serializable
data class LabSeriesDto(
    /** Display unit (the test's unit when comparable); null for values without unit. */
    val unit: String?,
    val points: List<LabPointDto>,
)

@Serializable
data class LabPointDto(
    val resultId: String,
    val date: String,
    /** Sampling time, or noon of the date when unknown (only for plotting). */
    val time: Long,
    val timed: Boolean,
    val value: Double,
    val comparator: String?,
    /** The number differs from the report because it was converted to the series unit (e.g. mg/dl → mg/l). */
    val converted: Boolean,
    val refLow: Double?,
    val refHigh: Double?,
    val context: String,
    /** HIGH or LOW against the value's own reference. */
    val flag: String?,
)

@Serializable
data class TryptaseRuleDto(
    val resultId: String,
    val date: String,
    val timestamp: Long?,
    val episodeId: String?,
    /** Unit of every number in this entry. */
    val unit: String,
    val value: Double?,
    val comparator: String?,
    /** MET, NOT_MET, UNCLEAR, NO_BASELINE, UNIT_NOT_COMPARABLE or NO_VALUE. */
    val outcome: String,
    val baseline: TryptaseBaselineDto?,
    /** Other usable baselines with their own threshold and outcome, nearest first. */
    val alternatives: List<TryptaseBaselineDto>,
    /** EARLY (< 30 min), OPTIMAL (30 min–2 h), WINDOW (2–4 h), LATE (> 4 h), BEFORE_ONSET or UNKNOWN. */
    val timing: String,
    /** Minutes from the start of the linked reaction to the draw. */
    val latencyMin: Int?,
    /** OUTSIDE_WINDOW, LOW_INFORMATIVE, BASELINE_AFTER_REACTION, DEPENDS_ON_BASELINE. */
    val notes: List<String>,
)

@Serializable
data class TryptaseBaselineDto(
    val resultId: String,
    val date: String,
    val timestamp: Long?,
    val value: Double,
    val comparator: String?,
    /** 1.2 × baseline + 2 ng/ml; for a baseline like "< 1.0" this is a bound in the same direction. */
    val threshold: Double,
    val thresholdComparator: String?,
    val outcome: String,
    /** Drawn during a reaction or less than 24 h after its end (consensus: at least 24 h symptom-free). */
    val afterReaction: Boolean,
    /** Hours after the end of that reaction; 0 = during it; null = only known by day. */
    val hoursAfterReaction: Double?,
)
