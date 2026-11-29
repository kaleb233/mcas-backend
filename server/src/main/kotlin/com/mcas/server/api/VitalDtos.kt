package com.mcas.server.api

import com.mcas.server.AppJson
import com.mcas.server.db.Stored
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement

// ---- Vital signs ---------------------------------------------------------------------------

@Serializable
data class VitalDto(
    val id: String,
    val date: String,
    val timestamp: Long,
    /** SUPINE, SITTING or STANDING. */
    val position: String,
    val heartRate: Int?,
    val systolic: Int?,
    val diastolic: Int?,
    val spo2: Int?,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class VitalInput(
    val date: String,
    val timestamp: Long,
    val position: String,
    val heartRate: Int? = null,
    val systolic: Int? = null,
    val diastolic: Int? = null,
    val spo2: Int? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
)

/** Resting values of one position on one day: medians of the measurements taken outside reactions. */
@Serializable
data class DayVitalsDto(
    val position: String,
    val heartRate: Double?,
    val systolic: Double?,
    val diastolic: Double?,
    val spo2: Double?,
    /** Measurements in the medians. */
    val count: Int,
    /** Measurements left out because they were taken during a reaction. */
    val duringReaction: Int,
)

@Serializable
data class VitalDayDto(val date: String, val positions: List<DayVitalsDto>)

/** The vitals page: single measurements and daily resting values of a range. */
@Serializable
data class VitalsReportDto(
    val from: String,
    val to: String,
    /** Position with the most days of resting values (tie: sitting); null without measurements. */
    val primaryPosition: String?,
    /** Newest first. */
    val entries: List<VitalDto>,
    /** Entries taken during a reaction: shown, but not part of the resting values. */
    val duringReactionIds: List<String>,
    /** Ascending. */
    val days: List<VitalDayDto>,
)

// ---- Stand tests ---------------------------------------------------------------------------

@Serializable
data class StandTestReadingDto(
    /** SUPINE or STANDING. */
    val phase: String,
    /** Minute within the phase: supine 1–30, standing 0–30 (0 = right after standing up). */
    val minute: Int,
    val heartRate: Int? = null,
    val systolic: Int? = null,
    val diastolic: Int? = null,
    val spo2: Int? = null,
    /** Fixed codes (StandTestEvaluator.SYMPTOMS) – deliberately no symptom entries, so they never count as reactions. */
    val symptoms: List<String> = emptyList(),
)

@Serializable
data class StandTestDto(
    val id: String,
    val date: String,
    /** Start of the supine phase. */
    val startTime: Long,
    /** NASA_LEAN or SCHELLONG. */
    val protocol: String,
    /** GUIDED (timer in the browser) or MANUAL (entered afterwards). */
    val mode: String,
    /** COMPLETED or ABORTED. */
    val status: String,
    /** Standing minute when the test was stopped; null when it was stopped while lying. */
    val abortedAtMinute: Int?,
    /** SYMPTOMS or OTHER. */
    val abortReason: String?,
    val readings: List<StandTestReadingDto>,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class StandTestInput(
    val date: String,
    val startTime: Long,
    val protocol: String,
    val mode: String = "MANUAL",
    val status: String = "COMPLETED",
    val abortedAtMinute: Int? = null,
    val abortReason: String? = null,
    val readings: List<StandTestReadingDto>,
    val comment: String? = null,
    val baseRev: Long? = null,
)

/** A stand test with its overall result, for lists and the journal. */
@Serializable
data class StandTestItemDto(
    val test: StandTestDto,
    /** See [StandTestEvaluationDto.overall]. */
    val overall: String,
    /** Highest pulse increase over the supine baseline in standing minutes 1–10. */
    val maxHrIncrease: Double?,
    val discussWithDoctor: Boolean,
)

@Serializable
data class StandTestBaselineDto(
    /** Mean of the last two supine readings (pulse and blood pressure separately). */
    val heartRate: Double?,
    val systolic: Double?,
    val diastolic: Double?,
    /** Supine minutes the baseline values came from. */
    val heartRateMinutes: List<Int>,
    val bloodPressureMinutes: List<Int>,
)

@Serializable
data class StandTestPointDto(
    val phase: String,
    val minute: Int,
    val heartRate: Int?,
    val systolic: Int?,
    val diastolic: Int?,
    val spo2: Int?,
    /** Systolic minus diastolic – only shown, never judged. */
    val pulsePressure: Int?,
    /** Standing readings against the supine baseline. */
    val hrIncrease: Double?,
    val systolicDrop: Double?,
    val diastolicDrop: Double?,
    /** Counts for the pulse criterion: increase ≥ 30/min in standing minutes 1–10. */
    val hrCriterion: Boolean,
    /** Systolic ≥ 20 or diastolic ≥ 10 mmHg below the baseline. */
    val bpDrop: Boolean,
    val symptoms: List<String>,
)

@Serializable
data class HeartRateFindingDto(
    /** MET, UNCLEAR, NOT_MET, INCOMPLETE or NOT_EVALUABLE. */
    val outcome: String,
    /** Standing pulse readings in minutes 1–10, and how many of them were ≥ 30 above the baseline. */
    val readings: Int,
    val readingsMet: Int,
    val maxIncrease: Double?,
    val maxIncreaseMinute: Int?,
    val maxHeartRate: Int?,
    /** Last standing minute with a pulse reading. */
    val lastMinute: Int?,
)

@Serializable
data class BloodPressureFindingDto(
    /** ORTHOSTATIC_HYPOTENSION, DELAYED, UNCLEAR, NONE or NOT_EVALUABLE. */
    val outcome: String,
    /** Standing blood pressure readings from minute 1 on. */
    val readings: Int,
    val maxSystolicDrop: Double?,
    val maxDiastolicDrop: Double?,
    /** First standing minute with a drop that counted for the outcome. */
    val dropMinute: Int?,
)

@Serializable
data class ConditionMedicationDto(val medicationDefId: String, val timestamp: Long, val dose: Double?)

@Serializable
data class ConditionScheduleDto(val medicationDefId: String, val startDate: String, val dose: Double?, val timesPerDay: Int?)

/** What else was going on, read from the journal – nothing of it is stored with the test. */
@Serializable
data class StandTestConditionsDto(
    /** Intakes in the 24 h before the start. */
    val medications: List<ConditionMedicationDto>,
    /** Therapy phases running on the test day. */
    val schedules: List<ConditionScheduleDto>,
    /** Meals and fluid in the 2 h before the start. */
    val mealsBefore: Int,
    val lastMealTime: Long?,
    val fluidBeforeMl: Int,
    /** A reaction in the 24 h before the start, or one during the test. */
    val reactionBefore: Boolean,
    val reactionDuring: Boolean,
)

@Serializable
data class StandTestEvaluationDto(
    val test: StandTestDto,
    val baseline: StandTestBaselineDto,
    val heartRate: HeartRateFindingDto,
    val bloodPressure: BloodPressureFindingDto,
    /**
     * MET (pulse criterion met without a blood pressure drop), UNCLEAR, HR_RISE_BP_INSUFFICIENT,
     * HR_RISE_WITH_BP_DROP, BP_DROP, NOT_MET, INCOMPLETE or NOT_EVALUABLE.
     */
    val overall: String,
    /** See StandTestEvaluator for the codes. */
    val notes: List<String>,
    /** Why to discuss the test with a doctor: BP_DROP, ABORTED_SYMPTOMS, CHEST_PAIN, DYSPNEA. */
    val doctorReasons: List<String>,
    val points: List<StandTestPointDto>,
    val conditions: StandTestConditionsDto,
)

/** Before a guided test: recent reactions make the result hard to read and the test riskier. */
@Serializable
data class StandTestPrecheckDto(
    /** A reaction in the last 24 h. */
    val recentReaction: Boolean,
    val lastReactionStart: Long?,
    /** A reaction of grade ≥ 3 or with airway/circulation symptoms in the last 72 h. */
    val severeReaction: Boolean,
)

private fun Stored.str(key: String) = data[key] as String
private fun Stored.strOrNull(key: String) = data[key] as String?
private fun Stored.long(key: String) = (data[key] as Number).toLong()
private fun Stored.intOrNull(key: String) = (data[key] as Number?)?.toInt()

fun Stored.toVitalDto() = VitalDto(
    id = id,
    date = str("date"),
    timestamp = long("timestamp"),
    position = str("position"),
    heartRate = intOrNull("heartRate"),
    systolic = intOrNull("systolic"),
    diastolic = intOrNull("diastolic"),
    spo2 = intOrNull("spo2"),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toStandTestDto() = StandTestDto(
    id = id,
    date = str("date"),
    startTime = long("startTime"),
    protocol = str("protocol"),
    mode = str("mode"),
    status = str("status"),
    abortedAtMinute = intOrNull("abortedAtMinute"),
    abortReason = strOrNull("abortReason"),
    readings = AppJson.decodeFromJsonElement(ListSerializer(StandTestReadingDto.serializer()), data["readings"] as JsonElement),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)
