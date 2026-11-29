package com.mcas.server.api

import com.mcas.server.AppJson
import com.mcas.server.db.Stored
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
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
)

@Serializable
data class ContainerInput(
    val name: String,
    val volumeMl: Int,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val baseRev: Long? = null,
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
)

@Serializable
data class SymptomDefInput(
    /** Null keeps the localized name of a built-in symptom; required for own symptoms. */
    val name: String? = null,
    val organSystem: String = "OTHER",
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val baseRev: Long? = null,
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
)

/** Ends a phase the day before [date] and starts a new one with the new dose from [date]. */
@Serializable
data class ScheduleChangeInput(
    val date: String,
    val dose: Double? = null,
    val timesPerDay: Int? = null,
    val rampUpDays: Int? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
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
    val safetyConfirmed: Boolean = false,
    val comment: String? = null,
    val baseRev: Long? = null,
)

@Serializable
data class ApplyVerdictInput(val foodBaseRev: Long)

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
)

@Serializable
data class MedicationEntryInput(
    val date: String,
    val timestamp: Long,
    val medicationDefId: String,
    val dose: Double? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
)

@Serializable
data class DayTagInput(
    val date: String,
    val tagId: String,
    val timestamp: Long? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
)

@Serializable
data class NightEntryInput(
    val date: String,
    val wakeTime: Long,
    val drinkVolumeMl: Int? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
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
)

@Serializable
data class EpisodeSummaryDto(
    val episode: EpisodeDto,
    val symptomEntryIds: List<String>,
    val symptomDefIds: List<String>,
    val medicationEntryIds: List<String>,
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

// ---- Mappers -----------------------------------------------------------------------------

private fun Stored.str(key: String) = data[key] as String
private fun Stored.strOrNull(key: String) = data[key] as String?
private fun Stored.long(key: String) = (data[key] as Number).toLong()
private fun Stored.longOrNull(key: String) = (data[key] as Number?)?.toLong()
private fun Stored.int(key: String) = (data[key] as Number).toInt()
private fun Stored.intOrNull(key: String) = (data[key] as Number?)?.toInt()
private fun Stored.doubleOrNull(key: String) = (data[key] as Number?)?.toDouble()
private fun Stored.bool(key: String) = data[key] as Boolean

fun Stored.toContainerDto() = ContainerDto(
    id, str("name"), int("volumeMl"), int("sortOrder"), bool("isActive"), rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toFoodDto() = FoodDto(
    id = id,
    name = str("name"),
    category = str("category"),
    isProteinRich = bool("isProteinRich"),
    isHistamineRich = bool("isHistamineRich"),
    isActive = bool("isActive"),
    histamineLevel = intOrNull("histamineLevel"),
    isLiberator = bool("isLiberator"),
    isDaoBlocker = bool("isDaoBlocker"),
    tolerance = str("tolerance"),
    notes = strOrNull("notes"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toTagDto() = TagDto(
    id, str("name"), str("category"), strOrNull("color"), int("sortOrder"), bool("isActive"), strOrNull("symptomDefId"),
    rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toSymptomDefDto() = SymptomDefDto(
    id, strOrNull("seedKey"), strOrNull("name"), str("organSystem"), int("sortOrder"), bool("isActive"),
    rev, long("createdAt"), long("updatedAt"),
)

@Suppress("UNCHECKED_CAST")
private fun Stored.list(key: String) = (data[key] as? List<String>).orEmpty()

fun Stored.toSymptomEntryDto() = SymptomEntryDto(
    id = id,
    date = str("date"),
    timestamp = long("timestamp"),
    timeApprox = bool("timeApprox"),
    symptomDefId = str("symptomDefId"),
    severity = int("severity"),
    durationMin = intOrNull("durationMin"),
    episodeId = strOrNull("episodeId"),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toEpisodeDto() = EpisodeDto(
    id = id,
    date = str("date"),
    startTime = long("startTime"),
    endTime = longOrNull("endTime"),
    grade = int("grade"),
    suspectedFoodIds = list("suspectedFoodIds"),
    suspectedTagIds = list("suspectedTagIds"),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toMedicationDefDto() = MedicationDefDto(
    id = id,
    name = str("name"),
    unit = str("unit"),
    defaultDose = doubleOrNull("defaultDose"),
    sortOrder = int("sortOrder"),
    isActive = bool("isActive"),
    kind = strOrNull("kind"),
    asNeeded = bool("asNeeded"),
    brand = strOrNull("brand"),
    excipients = strOrNull("excipients"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toChallengeDto() = ChallengeDto(
    id = id,
    foodItemId = str("foodItemId"),
    startDate = str("startDate"),
    status = str("status"),
    observationHours = int("observationHours"),
    steps = AppJson.decodeFromJsonElement(ListSerializer(ChallengeStepDto.serializer()), data["steps"] as JsonElement),
    verdict = strOrNull("verdict"),
    safetyConfirmedAt = longOrNull("safetyConfirmedAt"),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toScheduleDto() = ScheduleDto(
    id = id,
    medicationDefId = str("medicationDefId"),
    startDate = str("startDate"),
    endDate = strOrNull("endDate"),
    dose = doubleOrNull("dose"),
    timesPerDay = intOrNull("timesPerDay"),
    rampUpDays = intOrNull("rampUpDays"),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toDrinkDto() = DrinkDto(
    id, str("date"), long("timestamp"), strOrNull("containerId"), int("volumeMl"), bool("isNight"), strOrNull("comment"),
    rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toMealDto() = MealDto(
    id, str("date"), long("timestamp"), str("size"), strOrNull("preparation"), strOrNull("comment"), foodIds.orEmpty(),
    rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toMedicationEntryDto() = MedicationEntryDto(
    id, str("date"), long("timestamp"), str("medicationDefId"), doubleOrNull("dose"), strOrNull("comment"),
    rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toDayTagDto() = DayTagDto(
    id, str("date"), str("tagId"), longOrNull("timestamp"), strOrNull("comment"), rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toNightEntryDto() = NightEntryDto(
    id, str("date"), long("wakeTime"), intOrNull("drinkVolumeMl"), strOrNull("comment"), rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toDailyLogDto() = DailyLogDto(
    id = id,
    date = str("date"),
    weightMorningKg = doubleOrNull("weightMorningKg"),
    weightEveningKg = doubleOrNull("weightEveningKg"),
    energyLevel = intOrNull("energyLevel"),
    sleepStartTime = longOrNull("sleepStartTime"),
    firstDrinkTime = longOrNull("firstDrinkTime"),
    urinVolumeMl = intOrNull("urinVolumeMl"),
    urinSG = doubleOrNull("urinSG"),
    comment = strOrNull("comment"),
    symptomFree = data["symptomFree"] as Boolean?,
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toLabTestDto() = LabTestDto(
    id = id,
    seedKey = strOrNull("seedKey"),
    name = strOrNull("name"),
    category = str("category"),
    specimen = str("specimen"),
    unit = strOrNull("unit"),
    sortOrder = int("sortOrder"),
    isActive = bool("isActive"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toLabResultDto() = LabResultDto(
    id = id,
    labTestId = str("labTestId"),
    date = str("date"),
    timestamp = longOrNull("timestamp"),
    value = doubleOrNull("value"),
    comparator = strOrNull("comparator"),
    valueText = strOrNull("valueText"),
    unit = strOrNull("unit"),
    refLow = doubleOrNull("refLow"),
    refHigh = doubleOrNull("refHigh"),
    refText = strOrNull("refText"),
    context = str("context"),
    episodeId = strOrNull("episodeId"),
    attachmentId = strOrNull("attachmentId"),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toAttachmentDto(available: Boolean = true) = AttachmentDto(
    id = id,
    kind = str("kind"),
    mime = str("mime"),
    sizeBytes = long("sizeBytes"),
    sha256 = str("sha256"),
    fileName = str("fileName"),
    title = strOrNull("title"),
    docType = strOrNull("docType"),
    date = str("date"),
    timestamp = longOrNull("timestamp"),
    episodeId = strOrNull("episodeId"),
    challengeId = strOrNull("challengeId"),
    comment = strOrNull("comment"),
    available = available,
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)
