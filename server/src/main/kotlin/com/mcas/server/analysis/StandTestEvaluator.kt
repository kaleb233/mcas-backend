package com.mcas.server.analysis

import com.mcas.core.api.BloodPressureFindingDto
import com.mcas.core.api.HeartRateFindingDto
import com.mcas.core.api.StandTestBaselineDto
import com.mcas.core.api.StandTestConditionsDto
import com.mcas.core.api.StandTestDto
import com.mcas.core.api.StandTestEvaluationDto
import com.mcas.core.api.StandTestItemDto
import com.mcas.core.api.StandTestPointDto
import com.mcas.core.api.StandTestReadingDto
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Active stand test (NASA lean test or Schellong): pulse and blood pressure after lying against standing.
 * Two separate findings, as in the consensus statements, and an overall result built from both:
 *
 * - Pulse: an increase of at least 30/min over the supine baseline within 10 minutes of standing
 *   (Freeman 2011, HRS 2015, Vernino 2021), sustained – in at least two readings (CMAJ 2022).
 * - Blood pressure: a drop of at least 20 mmHg systolic or 10 mmHg diastolic; within 3 minutes it is
 *   orthostatic hypotension, later a delayed one (Freeman 2011, ESC 2018). Minute 0 is the initial
 *   response right after standing up and counts for neither.
 *
 * The pulse criterion only "corresponds to the consensus criterion" when the blood pressure was measured
 * and did not drop. POTS itself is a clinical diagnosis (symptoms for at least 3 months, other causes
 * excluded), so no result here is one; aborted or short tests are never "not met".
 */
object StandTestEvaluator {
    const val SUPINE = "SUPINE"
    const val STANDING = "STANDING"
    val PHASES = setOf(SUPINE, STANDING)
    val PROTOCOLS = setOf("NASA_LEAN", "SCHELLONG")
    val MODES = setOf("GUIDED", "MANUAL")
    val STATUSES = setOf("COMPLETED", "ABORTED")
    val ABORT_REASONS = setOf("SYMPTOMS", "OTHER")

    /** Fixed symptom codes, in display order. They live only in the test document, never as symptom entries. */
    val SYMPTOMS = listOf(
        "DIZZINESS", "VISION", "PALPITATIONS", "NAUSEA", "SWEATING", "TREMOR",
        "HEAD_PRESSURE", "WEAKNESS", "FLUSH", "ACROCYANOSIS", "CHEST_PAIN", "DYSPNEA",
    )

    const val HR_RISE = 30.0
    const val SYSTOLIC_DROP = 20.0
    const val DIASTOLIC_DROP = 10.0
    /** Standing minutes that count for the pulse criterion. */
    val HR_MINUTES = 1..10
    const val CLASSIC_OH_MINUTE = 3
    /** A test without a pulse rise counts as "not met" only with readings up to this minute. */
    const val COMPLETE_MINUTE = 9
    const val HIGH_HR = 120
    const val LOW_SYSTOLIC = 90
    const val UNSTABLE_BASELINE = 10
    const val MIN_REST_MINUTE = 5
    private const val MINUTE_MS = 60_000L

    // Pulse finding
    const val MET = "MET"
    const val UNCLEAR = "UNCLEAR"
    const val NOT_MET = "NOT_MET"
    const val INCOMPLETE = "INCOMPLETE"
    const val NOT_EVALUABLE = "NOT_EVALUABLE"

    // Blood pressure finding (UNCLEAR and NOT_EVALUABLE as above)
    const val ORTHOSTATIC_HYPOTENSION = "ORTHOSTATIC_HYPOTENSION"
    const val DELAYED = "DELAYED"
    const val NONE = "NONE"

    // Overall result (MET, UNCLEAR, NOT_MET, INCOMPLETE and NOT_EVALUABLE as above)
    const val HR_RISE_BP_INSUFFICIENT = "HR_RISE_BP_INSUFFICIENT"
    const val HR_RISE_WITH_BP_DROP = "HR_RISE_WITH_BP_DROP"
    const val BP_DROP = "BP_DROP"

    class Assessment(
        val baseline: StandTestBaselineDto,
        val heartRate: HeartRateFindingDto,
        val bloodPressure: BloodPressureFindingDto,
        val overall: String,
        val notes: List<String>,
        val doctorReasons: List<String>,
        val points: List<StandTestPointDto>,
    )

    fun evaluate(test: StandTestDto, conditions: StandTestConditionsDto): StandTestEvaluationDto {
        val result = assess(test)
        return StandTestEvaluationDto(
            test = test,
            baseline = result.baseline,
            heartRate = result.heartRate,
            bloodPressure = result.bloodPressure,
            overall = result.overall,
            notes = result.notes,
            doctorReasons = result.doctorReasons,
            points = result.points,
            conditions = conditions,
        )
    }

    fun item(test: StandTestDto): StandTestItemDto {
        val result = assess(test)
        return StandTestItemDto(test, result.overall, result.heartRate.maxIncrease, result.doctorReasons.isNotEmpty())
    }

    /** Approximate end of the test: the supine phase (10 min if unknown) plus the last standing minute. */
    fun endTime(test: StandTestDto): Long {
        val supine = test.readings.filter { it.phase == SUPINE }.maxOfOrNull { it.minute } ?: 10
        val standing = maxOf(test.readings.filter { it.phase == STANDING }.maxOfOrNull { it.minute } ?: 0, test.abortedAtMinute ?: 0)
        return test.startTime + (supine + standing + 1) * MINUTE_MS
    }

    fun assess(test: StandTestDto): Assessment {
        val supine = test.readings.filter { it.phase == SUPINE }.sortedBy { it.minute }
        val standing = test.readings.filter { it.phase == STANDING }.sortedBy { it.minute }
        val aborted = test.status == "ABORTED"
        val notes = mutableListOf<String>()

        val hrBase = supine.filter { it.heartRate != null }.takeLast(2)
        val bpBase = supine.filter { it.systolic != null && it.diastolic != null }.takeLast(2)
        val baseHr = hrBase.takeIf { it.isNotEmpty() }?.map { it.heartRate!! }?.average()
        val baseSys = bpBase.takeIf { it.isNotEmpty() }?.map { it.systolic!! }?.average()
        val baseDia = bpBase.takeIf { it.isNotEmpty() }?.map { it.diastolic!! }?.average()
        if (hrBase.size == 1) notes += "BASELINE_SINGLE_HR"
        if (bpBase.size == 1) notes += "BASELINE_SINGLE_BP"
        if (hrBase.size == 2 && abs(hrBase[0].heartRate!! - hrBase[1].heartRate!!) > UNSTABLE_BASELINE) notes += "BASELINE_UNSTABLE"
        val restMinute = (hrBase + bpBase).maxOfOrNull { it.minute }
        if (restMinute != null && restMinute < MIN_REST_MINUTE) notes += "SHORT_REST"
        if ((baseSys != null && baseSys >= 140) || (baseDia != null && baseDia >= 90)) notes += "BASELINE_HIGH_BP"

        val points = (supine + standing).map { reading -> point(reading, baseHr, baseSys, baseDia) }
        val standingPoints = points.filter { it.phase == STANDING }

        // Pulse
        val hrWindow = standingPoints.filter { it.hrIncrease != null && it.minute in HR_MINUTES }
        val hrMet = hrWindow.count { it.hrCriterion }
        val highest = hrWindow.maxByOrNull { it.hrIncrease!! }
        val lastHrMinute = standingPoints.filter { it.heartRate != null }.maxOfOrNull { it.minute }
        val hrOutcome = when {
            baseHr == null -> NOT_EVALUABLE
            hrMet >= 2 -> MET
            hrMet == 1 -> UNCLEAR
            !aborted && (hrWindow.maxOfOrNull { it.minute } ?: 0) >= COMPLETE_MINUTE -> NOT_MET
            !aborted && hrWindow.isEmpty() -> NOT_EVALUABLE
            else -> INCOMPLETE
        }
        if (standing.any { (it.heartRate ?: 0) > HIGH_HR }) notes += "HR_OVER_120"
        val heartRate = HeartRateFindingDto(
            outcome = hrOutcome,
            readings = hrWindow.size,
            readingsMet = hrMet,
            maxIncrease = highest?.hrIncrease,
            maxIncreaseMinute = highest?.minute,
            maxHeartRate = standing.mapNotNull { it.heartRate }.maxOrNull(),
            lastMinute = lastHrMinute,
        )

        // Blood pressure
        val bpPoints = standingPoints.filter { it.systolicDrop != null && it.minute >= 1 }
        var dropMinute: Int? = null
        val bpOutcome = if (bpPoints.isEmpty()) {
            NOT_EVALUABLE
        } else {
            val classic = bpPoints.indices.firstOrNull { i ->
                val p = bpPoints[i]
                p.bpDrop && (p.minute == CLASSIC_OH_MINUTE || (p.minute < CLASSIC_OH_MINUTE && bpPoints.getOrNull(i + 1)?.bpDrop == true))
            }
            val late = bpPoints.filter { it.minute > CLASSIC_OH_MINUTE && it.bpDrop }
            val last = bpPoints.last()
            when {
                classic != null -> ORTHOSTATIC_HYPOTENSION.also { dropMinute = bpPoints[classic].minute }
                late.size >= 2 -> DELAYED.also { dropMinute = late.first().minute }
                // A drop without a later reading cannot be told apart from a short dip.
                last.bpDrop -> UNCLEAR.also { dropMinute = last.minute }
                bpPoints.any { it.minute <= CLASSIC_OH_MINUTE } && bpPoints.any { it.minute > CLASSIC_OH_MINUTE } -> NONE
                else -> NOT_EVALUABLE
            }
        }
        if (bpPoints.zipWithNext().any { (a, b) -> a.systolic!! < LOW_SYSTOLIC && b.systolic!! < LOW_SYSTOLIC }) notes += "SYSTOLIC_BELOW_90"
        val bloodPressure = BloodPressureFindingDto(
            outcome = bpOutcome,
            readings = bpPoints.size,
            maxSystolicDrop = bpPoints.mapNotNull { it.systolicDrop }.maxOrNull(),
            maxDiastolicDrop = bpPoints.mapNotNull { it.diastolicDrop }.maxOrNull(),
            dropMinute = dropMinute,
        )

        val bpDropped = dropped(bpOutcome)
        if (aborted) notes += "ABORTED"

        val symptoms = test.readings.flatMap { it.symptoms }.toSet()
        val doctorReasons = buildList {
            if (bpDropped) add("BP_DROP")
            if (aborted && test.abortReason == "SYMPTOMS") add("ABORTED_SYMPTOMS")
            if ("CHEST_PAIN" in symptoms) add("CHEST_PAIN")
            if ("DYSPNEA" in symptoms) add("DYSPNEA")
        }
        return Assessment(
            baseline = StandTestBaselineDto(
                heartRate = baseHr?.let(::round1),
                systolic = baseSys?.let(::round1),
                diastolic = baseDia?.let(::round1),
                heartRateMinutes = hrBase.map { it.minute },
                bloodPressureMinutes = bpBase.map { it.minute },
            ),
            heartRate = heartRate,
            bloodPressure = bloodPressure,
            overall = overall(hrOutcome, bpOutcome),
            notes = notes,
            doctorReasons = doctorReasons,
            points = points,
        )
    }

    /** "Corresponds to the pulse criterion" needs a measured blood pressure without a drop; a drop always shows. */
    fun overall(hrOutcome: String, bpOutcome: String): String = when {
        hrOutcome == MET && bpOutcome == NONE -> MET
        hrOutcome == MET && dropped(bpOutcome) -> HR_RISE_WITH_BP_DROP
        hrOutcome == MET -> HR_RISE_BP_INSUFFICIENT
        dropped(bpOutcome) -> BP_DROP
        hrOutcome == UNCLEAR -> UNCLEAR
        hrOutcome == NOT_MET -> NOT_MET
        hrOutcome == INCOMPLETE -> INCOMPLETE
        else -> NOT_EVALUABLE
    }

    private fun dropped(bpOutcome: String) = bpOutcome == ORTHOSTATIC_HYPOTENSION || bpOutcome == DELAYED

    private fun point(reading: StandTestReadingDto, baseHr: Double?, baseSys: Double?, baseDia: Double?): StandTestPointDto {
        val standing = reading.phase == STANDING
        val heartRate = reading.heartRate
        val hrIncrease = if (standing && heartRate != null && baseHr != null) heartRate - baseHr else null
        val hasBp = reading.systolic != null && reading.diastolic != null
        val systolicDrop = if (standing && hasBp && baseSys != null) baseSys - reading.systolic!! else null
        val diastolicDrop = if (standing && hasBp && baseDia != null) baseDia - reading.diastolic!! else null
        return StandTestPointDto(
            phase = reading.phase,
            minute = reading.minute,
            heartRate = reading.heartRate,
            systolic = reading.systolic,
            diastolic = reading.diastolic,
            spo2 = reading.spo2,
            pulsePressure = if (hasBp) reading.systolic!! - reading.diastolic!! else null,
            hrIncrease = hrIncrease?.let(::round1),
            systolicDrop = systolicDrop?.let(::round1),
            diastolicDrop = diastolicDrop?.let(::round1),
            hrCriterion = hrIncrease != null && hrIncrease >= HR_RISE && reading.minute in HR_MINUTES,
            bpDrop = reading.minute >= 1 && ((systolicDrop ?: 0.0) >= SYSTOLIC_DROP || (diastolicDrop ?: 0.0) >= DIASTOLIC_DROP),
            symptoms = reading.symptoms,
        )
    }

    private fun round1(value: Double): Double = (value * 10).roundToLong() / 10.0
}
