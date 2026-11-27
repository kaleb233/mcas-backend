package com.mcas.server.api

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
)
