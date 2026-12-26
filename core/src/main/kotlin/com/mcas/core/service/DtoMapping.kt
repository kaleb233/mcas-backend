package com.mcas.core.service

import com.mcas.core.api.McasJson
import com.mcas.core.store.Stored
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import com.mcas.core.api.AttachmentDto
import com.mcas.core.api.ChallengeDto
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.ContainerDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayTagDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.FoodDto
import com.mcas.core.api.LabResultDto
import com.mcas.core.api.LabTestDto
import com.mcas.core.api.MealDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationEntryDto
import com.mcas.core.api.NightEntryDto
import com.mcas.core.api.IntakeExceptionDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.SymptomEntryDto
import com.mcas.core.api.TagDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.UsualMealDto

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
    steps = McasJson.decodeFromJsonElement(ListSerializer(ChallengeStepDto.serializer()), data["steps"] as JsonElement),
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
    times = clockTimes(),
    everyDays = int("everyDays"),
    countsFrom = long("countsFrom"),
    countsUntil = long("countsUntil"),
    paused = bool("paused"),
)

fun Stored.toIntakeExceptionDto() = IntakeExceptionDto(
    id, str("medicationDefId"), str("date"), str("time"), bool("taken"), doubleOrNull("dose"), rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toDrinkDto() = DrinkDto(
    id, str("date"), long("timestamp"), strOrNull("containerId"), int("volumeMl"), bool("isNight"), strOrNull("comment"),
    rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toMealDto() = MealDto(
    id, str("date"), long("timestamp"), str("size"), strOrNull("preparation"), strOrNull("comment"), foodIds.orEmpty(),
    rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toUsualMealDto() = UsualMealDto(
    id, str("name"), str("time"), (data["foodIds"] as List<*>).map { it.toString() }, str("size"), strOrNull("preparation"),
    rev, long("createdAt"), long("updatedAt"),
)

fun Stored.toTrialDto() = TrialDto(
    id, str("kind"), strOrNull("foodItemId"), strOrNull("medicationDefId"), strOrNull("title"), doubleOrNull("dose"), clockTimes(), int("everyDays"),
    str("startDate"), str("endDate"), longOrNull("beginsAt"), longOrNull("endsAt"), strOrNull("amount"), strOrNull("time"),
    (data["skippedDates"] as List<*>).map { it.toString() }.filter { it in str("startDate")..str("endDate") },
    strOrNull("verdict"), longOrNull("safetyConfirmedAt"), bool("held"), strOrNull("comment"),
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
    thirst = intOrNull("thirst"),
    nightRating = intOrNull("nightRating"),
    complaints = intOrNull("complaints"),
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
