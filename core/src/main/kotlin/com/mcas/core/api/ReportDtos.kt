package com.mcas.core.api

import kotlinx.serialization.Serializable

// Names carry the "Report" prefix: the TypeScript generator merges DTOs with the same simple name.

/** Everything the printed doctor's report shows; the browser only picks sections and photos. */
@Serializable
data class DoctorReportDto(
    val from: String,
    val to: String,
    val generatedAt: Long,
    val profile: ProfileDto,
    /** Regular medication: therapy phases running on the last day of the period. */
    val runningPhases: List<ScheduleDto>,
    val summary: ReportSummaryDto,
    val weeks: List<ReportWeekDto>,
    val symptoms: List<ReportSymptomDto>,
    val reactions: List<ReportReactionDto>,
    val medications: List<ReportMedicationUseDto>,
    val phases: List<ReportPhaseDto>,
    val labs: List<ReportLabDto>,
    /** Rules of the acute tryptase values in the period. */
    val tryptase: List<TryptaseRuleDto>,
    val triggers: ReportTriggersDto,
    /** Every challenge that was started; only the verdict the person set, never a suggestion. */
    val challenges: List<ChallengeDto>,
    /** What the person has tried and judged at least once, the latest first; each trial has its own verdict. */
    val trials: List<TrialGroupDto>,
    /** Those with a medication that took place in the period, judged or not: on their days it was not taken as its phase says. */
    val medicationTrials: List<TrialDto>,
    val foods: ReportFoodsDto,
    val standTests: List<ReportStandTestDto>,
    /** Photos of the period that can be printed (JPEG/PNG, file present); the browser shows thumbnails. */
    val photos: List<AttachmentDto>,
)

@Serializable
data class ReportSummaryDto(
    val days: Int,
    val observedDays: Int,
    /** Days with at least one reaction (untimed SYMPTOM tags count by day). */
    val reactionDays: Int,
    val reactions: Int,
    /** Reactions only known by the time of logging. */
    val approximateReactions: Int,
    /** Episodes per grade 1–4 (index 0 = grade 1). */
    val episodesByGrade: List<Int>,
    /** Mean symptom burden per observed day. */
    val avgBurden: Double?,
    val avgEnergy: Double?,
    val avgFluidMl: Double?,
    val symptomFreeDays: Int,
    val resting: ReportRestingDto?,
    /** Days on which the person said how their complaints compared with a usual day, and those with more than usual. */
    val answeredEvenings: Int = 0,
    val worseDays: Int = 0,
)

/** Resting values of the primary position: medians over the days with a resting value. */
@Serializable
data class ReportRestingDto(
    val position: String,
    val days: Int,
    val heartRate: Double?,
    val systolic: Double?,
    val diastolic: Double?,
)

@Serializable
data class ReportWeekDto(
    /** Monday of the week (the first week may start before the period). */
    val weekStart: String,
    val reactions: Int,
    val avgBurden: Double?,
    val avgEnergy: Double?,
)

/** How often a symptom was logged: entries of any severity plus SYMPTOM tags (severity 2). */
@Serializable
data class ReportSymptomDto(
    val organSystem: String,
    val symptomDefId: String?,
    /** A SYMPTOM tag without a linked symptom. */
    val tagId: String?,
    val days: Int,
    val entries: Int,
    val maxSeverity: Int,
)

@Serializable
data class ReportIntakeDto(val medicationDefId: String, val timestamp: Long, val dose: Double?)

/** An episode, or a critical reaction without one (grade ≥ 3 or airway/circulation symptoms). */
@Serializable
data class ReportReactionDto(
    val start: Long,
    val date: String,
    val end: Long?,
    val episodeId: String?,
    val grade: Int?,
    val maxSeverity: Int,
    val organSystems: List<String>,
    val symptomDefIds: List<String>,
    val critical: Boolean,
    /** Marked by the person in the reaction. */
    val suspectedFoodIds: List<String>,
    val suspectedTagIds: List<String>,
    /** As-needed or emergency medication from 30 min before the start to 2 h after the end. */
    val acuteMedications: List<ReportIntakeDto>,
    /** Linked acute tryptase values; their rule is in [DoctorReportDto.tryptase]. */
    val tryptaseResultIds: List<String>,
    val photos: Int,
    val comment: String?,
)

/** Intakes of one medication in the period – with or without a therapy phase. */
@Serializable
data class ReportMedicationUseDto(
    val medicationDefId: String,
    val intakes: Int,
    val days: Int,
    val asNeeded: Boolean,
    /** As-needed intakes per 30 days of the period. */
    val per30Days: Double?,
    /** How many of the [intakes] count without an entry because they are planned (ADR 0023). */
    val assumed: Int = 0,
)

/** A therapy phase overlapping the period with its adherence inside the period. */
@Serializable
data class ReportPhaseDto(
    val schedule: ScheduleDto,
    val planned: Int,
    val taken: Int,
    /** Days that count for the adherence: those with any medication entry, or all where intakes count without one. */
    val loggedDays: Int,
    val days: Int,
    val ratio: Double?,
    /** Intakes that count without an entry, and planned ones that were left out. */
    val assumed: Int = 0,
    val skipped: Int = 0,
)

@Serializable
data class ReportLabDto(val labTestId: String, val values: List<LabResultDto>)

@Serializable
data class ReportTriggersDto(
    /** False without data or when the analysis could not be run; then the section says so. */
    val available: Boolean,
    /** Analysis range (the default of the analysis page, up to two years), not the report period. */
    val from: String?,
    val to: String?,
    val window: String,
    val sources: List<String>,
    val minSeverity: Int,
    val observedDays: Int,
    val reactions: Int,
    val tested: Int,
    /** Candidates expected in "watch" by chance alone. */
    val chanceWatch: Double,
    val suspicious: List<TriggerCandidateDto>,
    val watch: List<TriggerCandidateDto>,
)

/** Food ids by the tolerance the person set (current catalogue). */
@Serializable
data class ReportFoodsDto(val safe: List<String>, val doseDependent: List<String>, val avoid: List<String>)

@Serializable
data class ReportStandTestDto(
    val test: StandTestDto,
    val overall: String,
    val baseline: StandTestBaselineDto,
    val heartRate: HeartRateFindingDto,
    val bloodPressure: BloodPressureFindingDto,
    val doctorReasons: List<String>,
)
