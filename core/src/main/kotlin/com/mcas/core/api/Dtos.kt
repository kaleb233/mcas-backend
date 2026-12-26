package com.mcas.core.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// ---- Catalogs ----------------------------------------------------------------------------

@Serializable
data class ContainerDto(
    val id: String,
    val name: String,
    val volumeMl: Int,
    val sortOrder: Int,
    val isActive: Boolean,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class FoodDto(
    val id: String,
    val name: String,
    val category: String,
    val isProteinRich: Boolean,
    val isHistamineRich: Boolean,
    val isActive: Boolean,
    val histamineLevel: Int?,
    val isLiberator: Boolean,
    val isDaoBlocker: Boolean,
    val tolerance: String,
    val notes: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class TagDto(
    val id: String,
    val name: String,
    val category: String,
    val color: String?,
    val sortOrder: Int,
    val isActive: Boolean,
    val symptomDefId: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class MedicationDefDto(
    val id: String,
    val name: String,
    val unit: String,
    val defaultDose: Double?,
    val sortOrder: Int,
    val isActive: Boolean,
    val kind: String?,
    val asNeeded: Boolean,
    val brand: String?,
    val excipients: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class SymptomDefDto(
    val id: String,
    /** Set for built-in symptoms; the web app shows a localized name while [name] is null. */
    val seedKey: String?,
    val name: String?,
    val organSystem: String,
    val sortOrder: Int,
    val isActive: Boolean,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class CatalogDto(
    val containers: List<ContainerDto>,
    val foods: List<FoodDto>,
    val tags: List<TagDto>,
    val medications: List<MedicationDefDto>,
    val symptoms: List<SymptomDefDto>,
    val labTests: List<LabTestDto>,
    /** By time of day. */
    val usualMeals: List<UsualMealDto> = emptyList(),
)

@Serializable
data class ContainerInput(
    val name: String,
    val volumeMl: Int,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class FoodInput(
    val name: String,
    val category: String = "OTHER",
    val isProteinRich: Boolean = false,
    val isHistamineRich: Boolean = false,
    val isActive: Boolean = true,
    val histamineLevel: Int? = null,
    val isLiberator: Boolean = false,
    val isDaoBlocker: Boolean = false,
    val tolerance: String = "UNKNOWN",
    val notes: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class TagInput(
    val name: String,
    val category: String = "OTHER",
    val color: String? = null,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val symptomDefId: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class SymptomDefInput(
    /** Null keeps the localized name of a built-in symptom; required for own symptoms. */
    val name: String? = null,
    val organSystem: String = "OTHER",
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class MedicationDefInput(
    val name: String,
    val unit: String = "mg",
    val defaultDose: Double? = null,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val kind: String? = null,
    val asNeeded: Boolean = false,
    val brand: String? = null,
    val excipients: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

// ---- Therapy phases ----------------------------------------------------------------------

@Serializable
data class ScheduleDto(
    val id: String,
    val medicationDefId: String,
    val startDate: String,
    /** Last day of the phase (inclusive); null while it is ongoing. */
    val endDate: String?,
    val dose: Double?,
    val timesPerDay: Int?,
    /** Days the therapy needs to take effect; the before/after comparison starts after them. */
    val rampUpDays: Int?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
    /** Clock times of a day, sorted, as `HH:mm`. With them [timesPerDay] is their number. */
    val times: List<String> = emptyList(),
    /** 1: every day; n: every n-th day from [startDate]. */
    val everyDays: Int = 1,
    /** From this moment on (epoch ms) every planned intake counts without an entry (ADR 0023); 0: never. */
    val countsFrom: Long = 0,
    /** Switched off at this moment (epoch ms): later intakes of the last day do not count; 0: not switched off. */
    val countsUntil: Long = 0,
    /** Switched off until further notice; false for a phase that has ended. */
    val paused: Boolean = false,
)

@Serializable
data class ScheduleInput(
    val medicationDefId: String,
    val startDate: String,
    val endDate: String? = null,
    val dose: Double? = null,
    val timesPerDay: Int? = null,
    val rampUpDays: Int? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
    /** As in [ScheduleDto]. When updating, a field that is left out (or null) keeps its value; `[]` and 0 clear it. */
    val times: List<String>? = null,
    val everyDays: Int? = null,
    val countsFrom: Long? = null,
    val countsUntil: Long? = null,
    val paused: Boolean? = null,
)

/**
 * Another dose, other times or another rhythm from [date] on: ends the phase the day before and starts a new one. With
 * [until] the phase goes on as it was on the day after.
 */
@Serializable
data class ScheduleChangeInput(
    val date: String,
    val dose: Double? = null,
    val timesPerDay: Int? = null,
    val rampUpDays: Int? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of the new phase; repeating the change returns that phase. */
    val newId: String? = null,
    /** Last day of the change; without it the change stays. */
    val until: String? = null,
    /** Clock times of the new phase; left out they stay. */
    val times: List<String>? = null,
    val everyDays: Int? = null,
    /** Client-generated UUID of the phase after [until]. */
    val returnId: String? = null,
)

/** Switches a medication off: from this moment on nothing counts any more. */
@Serializable
data class ScheduleStopInput(
    /** The highest `rev` of the medication's phases as the person saw them. */
    val baseRev: Long? = null,
    /** First day on which it is taken again; without it, it stays off until it is switched on. */
    val resumeOn: String? = null,
    /** Ended for good, not only switched off. */
    val ended: Boolean = false,
    /** When the person did it (epoch ms); default: now. Repeating the call with the same moment changes nothing. */
    val at: Long? = null,
    /** Client-generated UUID of the phase that starts on [resumeOn]. */
    val newId: String? = null,
)

/** Switches a medication on again, with the dose and times it had. */
@Serializable
data class ScheduleResumeInput(
    /** The highest `rev` of the medication's phases as the person saw them. */
    val baseRev: Long? = null,
    /** When the person did it (epoch ms); default: now. */
    val at: Long? = null,
    /** Client-generated UUID of the new phase; not needed where the last one goes on. */
    val newId: String? = null,
)

/** A regular regimen recognised in the intake history, offered as a phase to adopt. */
@Serializable
data class ScheduleSuggestionDto(
    val medicationDefId: String,
    val startDate: String,
    val endDate: String?,
    val timesPerDay: Int?,
    val dose: Double?,
    val intakeDays: Int,
    /** Usual clock times (`HH:mm`), one per intake of a day; empty where they vary too much. */
    val times: List<String> = emptyList(),
)

/**
 * One planned intake of the standing medication. It counts without an entry, unless the person noted that it went
 * differently: left out ([taken] false) or with another dose.
 */
@Serializable
data class StandingIntakeDto(
    val medicationDefId: String,
    /** The phase it follows from; of a new medication that is only tried, the trial. */
    val scheduleId: String,
    val date: String,
    /** `HH:mm` */
    val time: String,
    val timestamp: Long,
    val taken: Boolean,
    /** The dose that counts, and the planned one. */
    val dose: Double?,
    val plannedDose: Double?,
    /** The time under which the person's note is kept, to be sent when changing it; [time] unless the plan was corrected since. */
    val notedTime: String,
    /** `rev` of the note, the baseRev for changing it; 0: there is none. */
    val rev: Long,
    /** The trial (ADR 0025) that says so: a new medication, or another dose than the usual one. */
    val trialId: String? = null,
)

/** What the person noted about one planned intake (ADR 0023). */
@Serializable
data class IntakeExceptionDto(
    val id: String,
    val medicationDefId: String,
    val date: String,
    val time: String,
    val taken: Boolean,
    /** Another dose than planned; null: the planned one. */
    val dose: Double?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

/** One planned intake that went differently, or as planned after all ([taken] without [dose]). */
@Serializable
data class IntakeExceptionInput(
    val medicationDefId: String,
    val date: String,
    /** The planned time or, where there is a note already, [StandingIntakeDto.notedTime]; `HH:mm`. */
    val time: String,
    val taken: Boolean,
    val dose: Double? = null,
    /** 0: nothing noted yet. */
    val baseRev: Long,
)

// ---- Food challenges -----------------------------------------------------------------------

@Serializable
data class ChallengeStepDto(
    /** Days after the challenge start. */
    val dayOffset: Int,
    val amount: String,
    val mealEntryId: String? = null,
    /** Exposure time: taken from the linked meal or entered by hand; survives a deleted meal. */
    val time: Long? = null,
    /** What the user confirmed: NONE, MILD, REACTION, SEVERE or UNCLEAR. */
    val outcome: String? = null,
    val note: String? = null,
)

@Serializable
data class ChallengeDto(
    val id: String,
    val foodItemId: String,
    val startDate: String,
    /** PLANNED, ACTIVE, DONE or ABORTED. */
    val status: String,
    val observationHours: Int,
    val steps: List<ChallengeStepDto>,
    /** TOLERATED, DOSE_DEPENDENT, NOT_TOLERATED or UNCLEAR – only ever set by the user. */
    val verdict: String?,
    /** When the user confirmed "discussed with a doctor, supervised" (needed to start after severe reactions). */
    val safetyConfirmedAt: Long?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class ChallengeInput(
    val foodItemId: String,
    val startDate: String,
    val status: String = "PLANNED",
    val observationHours: Int = 72,
    val steps: List<ChallengeStepDto> = emptyList(),
    val verdict: String? = null,
    /** The person confirms right now that a doctor knows of everything severe about this food. False: what they said before stays. */
    val safetyConfirmed: Boolean = false,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
    /** With [safetyConfirmed], what they were shown ([ChallengeSafetyDto.known]): if there is more by now, they are asked once more. Left out: whatever there is. */
    val safetyConfirmedFor: List<String>? = null,
)

@Serializable
data class ApplyVerdictInput(val foodBaseRev: Long)

// ---- Usual meals and the evening answer (ADR 0024) -----------------------------------------

/** A meal the person eats much the same most days: entered with one tap, never by itself. */
@Serializable
data class UsualMealDto(
    val id: String,
    val name: String,
    /** When it is usually eaten, `HH:mm`. */
    val time: String,
    val foodIds: List<String>,
    val size: String,
    val preparation: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class UsualMealInput(
    val name: String,
    /** `HH:mm` */
    val time: String,
    val foodIds: List<String> = emptyList(),
    val size: String = "LARGE",
    val preparation: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

/** A usual meal on one day. */
@Serializable
data class DayUsualMealDto(
    val meal: UsualMealDto,
    /** The entry that stands for it: made from it, or another meal around its time. Null: nothing entered (yet). */
    val mealEntryId: String?,
    /** The person deleted its entry from this day, so it was not eaten: the evening answer leaves it out. */
    val removed: Boolean = false,
)

/** Enters a usual meal on a day. */
@Serializable
data class UsualMealEntryInput(
    val date: String,
    /** When it was eaten (epoch ms); left out: at its usual time. */
    val timestamp: Long? = null,
    /** Id of the entry if the one of this day was deleted before (client-generated UUID): that one stays deleted. */
    val newId: String? = null,
)

/** A usual meal as the person saw it: [rev] says which version. Left out, or not known: as it is now. */
@Serializable
data class SeenUsualMealInput(val id: String, val rev: Long? = null)

/** What the person says about a day in the evening: how it compares with their usual days, and which usual meals they had. */
@Serializable
data class EveningInput(
    /** -1 less, 0 as usual, 1 more. */
    val thirst: Int,
    /** The night before the day: -1 better, 0 as usual, 1 worse. */
    val nightRating: Int,
    val complaints: Int,
    /** The usual meals to enter. One that has an entry already, or whose entry was deleted, is left as it is. */
    val usualMeals: List<SeenUsualMealInput> = emptyList(),
    /** Rev of the daily log the person saw (0: none yet). Somebody else's answer since then is not replaced (409 `stale`). */
    val baseRev: Long? = null,
)

@Serializable
data class EveningDto(
    val dailyLog: DailyLogDto,
    /** The entries that stand for the usual meals of the answer, new or there before. */
    val meals: List<MealDto>,
)

// ---- Entries -----------------------------------------------------------------------------

@Serializable
data class DrinkDto(
    val id: String,
    val date: String,
    val timestamp: Long,
    val containerId: String?,
    val volumeMl: Int,
    val isNight: Boolean,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class MealDto(
    val id: String,
    val date: String,
    val timestamp: Long,
    val size: String,
    val preparation: String?,
    val comment: String?,
    val foodIds: List<String>,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class MedicationEntryDto(
    val id: String,
    val date: String,
    val timestamp: Long,
    val medicationDefId: String,
    val dose: Double?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class DayTagDto(
    val id: String,
    val date: String,
    val tagId: String,
    val timestamp: Long?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class NightEntryDto(
    val id: String,
    val date: String,
    val wakeTime: Long,
    val drinkVolumeMl: Int?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class DailyLogDto(
    val id: String,
    val date: String,
    val weightMorningKg: Double?,
    val weightEveningKg: Double?,
    val energyLevel: Int?,
    val sleepStartTime: Long?,
    val firstDrinkTime: Long?,
    val urinVolumeMl: Int?,
    val urinSG: Double?,
    val comment: String?,
    val symptomFree: Boolean?,
    /** The evening answer, against a usual day: -1 less, 0 as usual, 1 more; null: not answered. */
    val thirst: Int? = null,
    /** The night before the day: -1 better, 0 as usual, 1 worse. */
    val nightRating: Int? = null,
    val complaints: Int? = null,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class SymptomEntryDto(
    val id: String,
    val date: String,
    /** Onset as entered by the user. */
    val timestamp: Long,
    val timeApprox: Boolean,
    val symptomDefId: String,
    val severity: Int,
    val durationMin: Int?,
    val episodeId: String?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class EpisodeDto(
    val id: String,
    val date: String,
    val startTime: Long,
    val endTime: Long?,
    val grade: Int,
    val suspectedFoodIds: List<String>,
    val suspectedTagIds: List<String>,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class DrinkInput(
    val date: String,
    val timestamp: Long,
    val containerId: String? = null,
    val volumeMl: Int,
    val isNight: Boolean = false,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class MealInput(
    val date: String,
    val timestamp: Long,
    val size: String = "LARGE",
    val preparation: String? = null,
    val comment: String? = null,
    val foodIds: List<String> = emptyList(),
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class MedicationEntryInput(
    val date: String,
    val timestamp: Long,
    val medicationDefId: String,
    val dose: Double? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class DayTagInput(
    val date: String,
    val tagId: String,
    val timestamp: Long? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class NightEntryInput(
    val date: String,
    val wakeTime: Long,
    val drinkVolumeMl: Int? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class SymptomEntryInput(
    val date: String,
    val timestamp: Long,
    val timeApprox: Boolean = false,
    val symptomDefId: String,
    val severity: Int = 2,
    val durationMin: Int? = null,
    val episodeId: String? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class EpisodeInput(
    val date: String,
    val startTime: Long,
    val endTime: Long? = null,
    val grade: Int = 1,
    val suspectedFoodIds: List<String> = emptyList(),
    val suspectedTagIds: List<String> = emptyList(),
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

// ---- Days --------------------------------------------------------------------------------

@Serializable
data class DayDetailDto(
    val date: String,
    val dailyLog: DailyLogDto?,
    val drinks: List<DrinkDto>,
    val meals: List<MealDto>,
    val medications: List<MedicationEntryDto>,
    val dayTags: List<DayTagDto>,
    val nightEntries: List<NightEntryDto>,
    val symptoms: List<SymptomEntryDto>,
    val episodes: List<EpisodeDto>,
    val labResults: List<LabResultDto>,
    val attachments: List<AttachmentDto>,
    val vitals: List<VitalDto>,
    val standTests: List<StandTestItemDto>,
    /** Standing medication of the whole day by time, also what is still to come today. */
    val standing: List<StandingIntakeDto> = emptyList(),
    /** The person's usual meals by time, and which of them are in the journal of this day. */
    val usualMeals: List<DayUsualMealDto> = emptyList(),
    /** What is tried on this day. */
    val trials: List<TrialDayDto> = emptyList(),
)

@Serializable
data class DayMedicationDto(
    val medicationDefId: String,
    val dose: Double?,
)

@Serializable
data class DaySummaryDto(
    val date: String,
    val dailyLog: DailyLogDto?,
    /** Drinks logged as day drinks. */
    val fluidDayMl: Int,
    /** Night drinks: drinks flagged isNight plus drink volumes of night wake entries. */
    val fluidNightMl: Int,
    val mealCount: Int,
    val foodIds: List<String>,
    val medications: List<DayMedicationDto>,
    val tagIds: List<String>,
    val nightWakeCount: Int,
    /** Sum over organ systems of the highest symptom severity that day (SYMPTOM tags count as 2). */
    val symptomBurden: Int,
    /** Separate reactions that day after clustering (see analysis/Reactions.kt). */
    val reactionCount: Int,
    val maxEpisodeGrade: Int?,
    /** Resting values per body position (medians outside reactions); only positions measured that day. */
    val vitals: List<DayVitalsDto>,
    /** Medications of the standing medication that were left out that day, once per intake. */
    val skippedMedicationIds: List<String> = emptyList(),
)

@Serializable
data class EpisodeSummaryDto(
    val episode: EpisodeDto,
    val symptomEntryIds: List<String>,
    val symptomDefIds: List<String>,
    val medicationEntryIds: List<String>,
    /**
     * "Discuss with a doctor" (ADR 0008, [com.mcas.core.Rules.discussWithDoctor]) for the reaction as the analysis
     * clusters it. Servers before [API_REVISION] 2 do not send it.
     */
    val critical: Boolean = false,
)

@Serializable
data class TimelineDto(
    val fromTs: Long,
    val toTs: Long,
    val meals: List<MealDto>,
    val drinks: List<DrinkDto>,
    val medications: List<MedicationEntryDto>,
    val dayTags: List<DayTagDto>,
    val nightEntries: List<NightEntryDto>,
    val symptoms: List<SymptomEntryDto>,
    val episodes: List<EpisodeDto>,
    val dailyLogs: List<DailyLogDto>,
    /** Night entries whose wake time was shifted by +24 h (legacy app bug, see DayService). */
    val shiftedNightIds: List<String>,
    val vitals: List<VitalDto>,
    /** Standing medication whose time has come, by time. */
    val standing: List<StandingIntakeDto> = emptyList(),
    /** Trials on the days in between, by day. */
    val trials: List<TrialDayDto> = emptyList(),
)

// ---- History, info, auth -----------------------------------------------------------------

@Serializable
data class ChangeLogDto(
    val rev: Long,
    val op: String,
    val source: String,
    val at: Long,
    val snapshot: JsonObject,
)

@Serializable
data class InfoDto(
    val name: String,
    val version: String,
    val schemaVersion: String,
    val timeZone: String,
    val needsSetup: Boolean,
    val serverTime: Long,
    /** Upload limit for one photo or document. */
    val maxFileBytes: Long,
    /** Level of the client API ([API_VERSION]); clients check it before they pair. */
    val apiVersion: Int,
    /** Additions within the level ([API_REVISION]); servers before it report nothing, read as 1. */
    val apiRevision: Int = 1,
)

@Serializable
data class CredentialsInput(
    val username: String,
    val password: String,
)

@Serializable
data class PasswordChangeInput(
    val currentPassword: String,
    val newPassword: String,
)

@Serializable
data class UserDto(
    val id: String,
    val username: String,
)

// ---- Backups, import ---------------------------------------------------------------------

@Serializable
data class BackupDto(
    val name: String,
    val kind: String,
    val sizeBytes: Long,
    val createdAt: Long,
)

@Serializable
data class TableImportStatsDto(
    val table: String,
    val inserted: Int,
    val updated: Int,
    val unchanged: Int,
    val deleted: Int,
    val skipped: Int,
)

@Serializable
data class ImportConflictDto(
    val table: String,
    val id: String,
    val kind: String,
    val fields: List<String>,
)

@Serializable
data class ImportReportDto(
    val format: String,
    val mode: String,
    val backupTime: Long,
    val tables: List<TableImportStatsDto>,
    val conflicts: List<ImportConflictDto>,
    val warnings: List<String>,
    val preImportBackup: String?,
)

// ---- Lab values, documents and photos -------------------------------------------------------

@Serializable
data class LabTestDto(
    val id: String,
    /** Set for built-in tests; the web app shows a localized name while [name] is null. */
    val seedKey: String?,
    val name: String?,
    val category: String,
    val specimen: String,
    /** Pre-fills new values; each value keeps the unit of its report. */
    val unit: String?,
    val sortOrder: Int,
    val isActive: Boolean,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class LabTestInput(
    /** Null keeps the localized name of a built-in test; required for own tests. */
    val name: String? = null,
    val category: String = "OTHER",
    val specimen: String = "OTHER",
    val unit: String? = null,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

@Serializable
data class LabResultDto(
    val id: String,
    val labTestId: String,
    val date: String,
    /** Sampling time, if known. */
    val timestamp: Long?,
    val value: Double?,
    /** "<", "<=", ">" or ">=" for values reported at a limit ("< 1,0"). */
    val comparator: String?,
    /** Qualitative result ("negativ") when there is no number. */
    val valueText: String?,
    val unit: String?,
    val refLow: Double?,
    val refHigh: Double?,
    val refText: String?,
    /** BASELINE, ACUTE or ROUTINE. */
    val context: String,
    val episodeId: String?,
    /** The report this value comes from. */
    val attachmentId: String?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class LabResultInput(
    val labTestId: String,
    val date: String,
    val timestamp: Long? = null,
    val value: Double? = null,
    val comparator: String? = null,
    val valueText: String? = null,
    val unit: String? = null,
    val refLow: Double? = null,
    val refHigh: Double? = null,
    val refText: String? = null,
    val context: String = "ROUTINE",
    val episodeId: String? = null,
    val attachmentId: String? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. */
    val createdAt: Long? = null,
)

/** All values of one report, saved together or not at all. */
@Serializable
data class LabResultBatchInput(
    val results: List<LabResultInput>,
)

@Serializable
data class AttachmentDto(
    val id: String,
    /** PHOTO or DOCUMENT. */
    val kind: String,
    /** Detected by the server from the content. */
    val mime: String,
    val sizeBytes: Long,
    val sha256: String,
    val fileName: String,
    val title: String?,
    /** LETTER, LAB_REPORT, FINDING, PRESCRIPTION or OTHER (documents). */
    val docType: String?,
    val date: String,
    /** Capture or document time, if known. */
    val timestamp: Long?,
    val episodeId: String?,
    val challengeId: String?,
    val comment: String?,
    /** False when the file is no longer on disk (deleted while an older backup was restored). */
    val available: Boolean = true,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class AttachmentInput(
    val kind: String = "DOCUMENT",
    val title: String? = null,
    val docType: String? = null,
    val date: String,
    val timestamp: Long? = null,
    val episodeId: String? = null,
    val challengeId: String? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
)

@Serializable
data class FileStatsDto(
    val files: Int,
    val bytes: Long,
    /** Files that neither a live attachment nor a kept backup refers to. */
    val unusedFiles: Int,
    val unusedBytes: Long,
    /** Live attachments whose file is missing. */
    val missingFiles: Int,
)

@Serializable
data class FileCleanupDto(
    val removedFiles: Int,
    val removedBytes: Long,
)
