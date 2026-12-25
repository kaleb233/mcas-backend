package com.mcas.server

import com.mcas.core.analysis.StandTestEvaluator
import com.mcas.core.analysis.StandTestEvaluator.BP_DROP
import com.mcas.core.analysis.StandTestEvaluator.DELAYED
import com.mcas.core.analysis.StandTestEvaluator.HR_RISE_BP_INSUFFICIENT
import com.mcas.core.analysis.StandTestEvaluator.HR_RISE_WITH_BP_DROP
import com.mcas.core.analysis.StandTestEvaluator.INCOMPLETE
import com.mcas.core.analysis.StandTestEvaluator.MET
import com.mcas.core.analysis.StandTestEvaluator.NONE
import com.mcas.core.analysis.StandTestEvaluator.NOT_EVALUABLE
import com.mcas.core.analysis.StandTestEvaluator.NOT_MET
import com.mcas.core.analysis.StandTestEvaluator.ORTHOSTATIC_HYPOTENSION
import com.mcas.core.analysis.StandTestEvaluator.UNCLEAR
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.StandTestDto
import com.mcas.core.api.StandTestEvaluationDto
import com.mcas.core.api.StandTestInput
import com.mcas.core.api.StandTestItemDto
import com.mcas.core.api.StandTestPrecheckDto
import com.mcas.core.api.StandTestReadingDto
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StandTestTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()
    private val start = at("2026-11-20", "09:00")

    private fun lying(minute: Int, hr: Int? = null, bp: Pair<Int, Int>? = null) = StandTestReadingDto("SUPINE", minute, hr, bp?.first, bp?.second)
    private fun standing(minute: Int, hr: Int? = null, bp: Pair<Int, Int>? = null, vararg symptoms: String) =
        StandTestReadingDto("STANDING", minute, hr, bp?.first, bp?.second, symptoms = symptoms.toList())

    /** Supine baseline: pulse 71.5 (70, 73 in minutes 9 and 10), blood pressure 119/79 (minutes 8 and 10). */
    private val baseline = listOf(lying(8, 68, 120 to 80), lying(9, 70), lying(10, 73, 118 to 78))

    /** Standing pulse per minute 1..n and blood pressure in the given minutes. */
    private fun standingPhase(pulse: List<Int?>, bp: Map<Int, Pair<Int, Int>> = BP_STABLE, symptoms: Map<Int, List<String>> = emptyMap()) =
        (pulse.indices.map { it + 1 } + bp.keys).distinct().sorted().map { minute ->
            standing(minute, pulse.getOrNull(minute - 1), bp[minute], *symptoms[minute].orEmpty().toTypedArray())
        }

    private fun test(readings: List<StandTestReadingDto>, status: String = "COMPLETED", abortedAt: Int? = null, reason: String? = null) =
        StandTestDto("t", "2026-11-20", start, "NASA_LEAN", "MANUAL", status, abortedAt, reason, readings, null, 1, 0, 0)

    private fun assess(readings: List<StandTestReadingDto>, status: String = "COMPLETED", abortedAt: Int? = null, reason: String? = null) =
        StandTestEvaluator.assess(test(readings, status, abortedAt, reason))

    private companion object {
        val BP_STABLE = mapOf(1 to (116 to 80), 3 to (114 to 82), 5 to (115 to 81), 10 to (113 to 82))
        val NO_RISE = listOf(80, 84, 86, 88, 90, 89, 91, 92, 93, 94)
        val RISE = listOf(88, 92, 96, 100, 102, 104, 105, 106, 104, 107)
    }

    @Test
    fun `the baseline is the mean of the last two supine readings`() {
        val result = assess(baseline + standingPhase(NO_RISE))
        assertEquals(71.5, result.baseline.heartRate)
        assertEquals(119.0, result.baseline.systolic)
        assertEquals(79.0, result.baseline.diastolic)
        assertEquals(listOf(9, 10), result.baseline.heartRateMinutes)
        assertEquals(listOf(8, 10), result.baseline.bloodPressureMinutes)
        assertTrue(result.notes.isEmpty(), result.notes.toString())

        val single = assess(listOf(lying(10, 72, 118 to 78)) + standingPhase(NO_RISE))
        assertEquals(72.0, single.baseline.heartRate)
        assertTrue("BASELINE_SINGLE_HR" in single.notes && "BASELINE_SINGLE_BP" in single.notes)

        val unstable = assess(listOf(lying(9, 70), lying(10, 84, 118 to 78)) + standingPhase(NO_RISE))
        assertTrue("BASELINE_UNSTABLE" in unstable.notes)
        val short = assess(listOf(lying(2, 70), lying(3, 72, 118 to 78)) + standingPhase(NO_RISE))
        assertTrue("SHORT_REST" in short.notes)
        val high = assess(listOf(lying(9, 70, 150 to 95), lying(10, 72, 146 to 92)) + standingPhase(NO_RISE, mapOf(1 to (140 to 90), 3 to (138 to 90), 10 to (139 to 91))))
        assertTrue("BASELINE_HIGH_BP" in high.notes)

        val none = assess(listOf(lying(10, bp = 118 to 78)) + standingPhase(RISE))
        assertEquals(NOT_EVALUABLE, none.heartRate.outcome, "no supine pulse")
        assertEquals(NOT_EVALUABLE, none.overall)
    }

    @Test
    fun `pulse finding`() {
        data class Case(val name: String, val pulse: List<Int?>, val expected: String, val met: Int, val status: String = "COMPLETED", val abortedAt: Int? = null)
        val cases = listOf(
            Case("two readings at least 30 above", RISE, MET, met = 6),
            Case("29.5 is below, 30.5 counts", listOf(90, 95, 101, 102, 99, 98, 97, 96, 95, 102), MET, met = 2),
            Case("only one reading", listOf(90, 95, 101, 103, 99, 98, 97, 96, 95, 94), UNCLEAR, met = 1),
            Case("no rise, readings up to minute 10", NO_RISE, NOT_MET, met = 0),
            Case("no rise, readings up to minute 9", NO_RISE.take(9), NOT_MET, met = 0),
            Case("no rise, readings only up to minute 6", NO_RISE.take(6), INCOMPLETE, met = 0),
            Case("aborted in minute 4 is never not met", NO_RISE.take(4), INCOMPLETE, met = 0, status = "ABORTED", abortedAt = 4),
            Case("aborted in minute 9 is never not met either", NO_RISE.take(9), INCOMPLETE, met = 0, status = "ABORTED", abortedAt = 9),
            Case("aborted after two readings above stays met", RISE.take(6), MET, met = 2, status = "ABORTED", abortedAt = 6),
            Case("no standing pulse at all", emptyList(), NOT_EVALUABLE, met = 0),
        )
        for (case in cases) {
            val result = assess(baseline + standingPhase(case.pulse), case.status, case.abortedAt, if (case.status == "ABORTED") "OTHER" else null)
            assertEquals(case.expected, result.heartRate.outcome, case.name)
            assertEquals(case.met, result.heartRate.readingsMet, case.name)
        }

        val exact = assess(listOf(lying(9, 70), lying(10, 72, 118 to 78)) + standingPhase(listOf(90, 95, 101, 101, 99, 98, 97, 96, 95, 94)))
        assertEquals(MET, exact.heartRate.outcome, "an increase of exactly 30 counts")

        val rise = assess(baseline + standingPhase(RISE))
        assertEquals(10, rise.heartRate.readings)
        assertEquals(35.5, rise.heartRate.maxIncrease)
        assertEquals(10, rise.heartRate.maxIncreaseMinute)
        assertEquals(107, rise.heartRate.maxHeartRate)
        assertEquals(10, rise.heartRate.lastMinute)
    }

    @Test
    fun `minute 0 and readings after minute 10 do not count for the pulse criterion`() {
        val zero = assess(baseline + standing(0, 110, 90 to 60) + standingPhase(listOf(90, 92, 94, 96, 103, 95, 94, 93, 92, 91)))
        assertEquals(UNCLEAR, zero.heartRate.outcome)
        assertEquals(1, zero.heartRate.readingsMet)
        assertFalse(zero.points.first { it.phase == "STANDING" && it.minute == 0 }.bpDrop, "the initial response right after standing up")
        assertEquals(NONE, zero.bloodPressure.outcome)

        val late = assess(baseline + standingPhase(NO_RISE) + standing(12, 108) + standing(15, 110))
        assertEquals(NOT_MET, late.heartRate.outcome)
        assertTrue("HR_OVER_120" !in late.notes)
        val high = assess(baseline + standingPhase(RISE) + standing(12, 124))
        assertTrue("HR_OVER_120" in high.notes)
    }

    @Test
    fun `blood pressure finding`() {
        data class Case(val name: String, val bp: Map<Int, Pair<Int, Int>>, val expected: String, val dropMinute: Int? = null)
        val cases = listOf(
            Case("stable", BP_STABLE, NONE),
            Case("systolic drop in minute 3", BP_STABLE + (3 to (98 to 76)), ORTHOSTATIC_HYPOTENSION, 3),
            Case("diastolic drop alone counts", BP_STABLE + (3 to (112 to 69)), ORTHOSTATIC_HYPOTENSION, 3),
            Case("minute 1 confirmed by minute 2", mapOf(1 to (96 to 70), 2 to (97 to 70), 5 to (115 to 80), 10 to (114 to 80)), ORTHOSTATIC_HYPOTENSION, 1),
            Case("minute 1 not confirmed is a short dip", BP_STABLE + (1 to (96 to 70)), NONE),
            Case("drop in minute 2 without a later reading", mapOf(1 to (116 to 80), 2 to (96 to 70)), UNCLEAR, 2),
            Case("two late drops are delayed", BP_STABLE + (5 to (97 to 75)) + (10 to (95 to 74)), DELAYED, 5),
            Case("one late drop in the last reading", BP_STABLE + (10 to (95 to 74)), UNCLEAR, 10),
            Case("one late drop that recovers", BP_STABLE + (5 to (97 to 75)), NONE),
            Case("only up to minute 3", mapOf(1 to (116 to 80), 3 to (114 to 82)), NOT_EVALUABLE),
            Case("only after minute 3", mapOf(5 to (116 to 80), 10 to (114 to 82)), NOT_EVALUABLE),
            Case("no blood pressure while standing", emptyMap(), NOT_EVALUABLE),
        )
        for (case in cases) {
            val result = assess(baseline + standingPhase(NO_RISE, case.bp))
            assertEquals(case.expected, result.bloodPressure.outcome, case.name)
            assertEquals(case.dropMinute, result.bloodPressure.dropMinute, case.name)
        }
        val withoutBaseline = assess(listOf(lying(9, 70), lying(10, 73)) + standingPhase(NO_RISE))
        assertEquals(NOT_EVALUABLE, withoutBaseline.bloodPressure.outcome)

        val low = assess(baseline + standingPhase(NO_RISE, mapOf(1 to (100 to 70), 3 to (88 to 66), 5 to (86 to 64), 10 to (95 to 70))))
        assertTrue("SYSTOLIC_BELOW_90" in low.notes)
        assertEquals(33.0, low.bloodPressure.maxSystolicDrop)
        val dip = assess(baseline + standingPhase(NO_RISE, mapOf(1 to (100 to 70), 3 to (88 to 66), 5 to (96 to 64), 10 to (95 to 70))))
        assertTrue("SYSTOLIC_BELOW_90" !in dip.notes, "a single reading is no sustained low pressure")
        val point = low.points.single { it.phase == "STANDING" && it.minute == 3 }
        assertEquals(22, point.pulsePressure)
        assertEquals(31.0, point.systolicDrop)
    }

    @Test
    fun `overall result for every combination of the findings`() {
        val hr = listOf(MET, UNCLEAR, NOT_MET, INCOMPLETE, NOT_EVALUABLE)
        val bp = listOf(ORTHOSTATIC_HYPOTENSION, DELAYED, UNCLEAR, NONE, NOT_EVALUABLE)
        val expected = mapOf(
            MET to listOf(HR_RISE_WITH_BP_DROP, HR_RISE_WITH_BP_DROP, HR_RISE_BP_INSUFFICIENT, MET, HR_RISE_BP_INSUFFICIENT),
            UNCLEAR to listOf(BP_DROP, BP_DROP, UNCLEAR, UNCLEAR, UNCLEAR),
            NOT_MET to listOf(BP_DROP, BP_DROP, NOT_MET, NOT_MET, NOT_MET),
            INCOMPLETE to listOf(BP_DROP, BP_DROP, INCOMPLETE, INCOMPLETE, INCOMPLETE),
            NOT_EVALUABLE to listOf(BP_DROP, BP_DROP, NOT_EVALUABLE, NOT_EVALUABLE, NOT_EVALUABLE),
        )
        for (h in hr) for ((i, b) in bp.withIndex()) {
            assertEquals(expected.getValue(h)[i], StandTestEvaluator.overall(h, b), "$h + $b")
        }
        // "Corresponds to the pulse criterion" only with blood pressure readings that show no drop.
        assertEquals(MET, assess(baseline + standingPhase(RISE)).overall)
        assertEquals(HR_RISE_BP_INSUFFICIENT, assess(listOf(lying(9, 70), lying(10, 73)) + standingPhase(RISE, emptyMap())).overall)
        assertEquals(HR_RISE_WITH_BP_DROP, assess(baseline + standingPhase(RISE, BP_STABLE + (3 to (95 to 70)))).overall)
    }

    @Test
    fun `reasons to talk to a doctor`() {
        assertTrue(assess(baseline + standingPhase(RISE)).doctorReasons.isEmpty())
        assertEquals(listOf("BP_DROP"), assess(baseline + standingPhase(NO_RISE, BP_STABLE + (3 to (95 to 70)))).doctorReasons)
        val aborted = assess(baseline + standingPhase(NO_RISE.take(4), mapOf(1 to (116 to 80), 3 to (114 to 82))), "ABORTED", 4, "SYMPTOMS")
        assertEquals(listOf("ABORTED_SYMPTOMS"), aborted.doctorReasons)
        assertTrue("ABORTED" in aborted.notes)
        val symptoms = assess(baseline + standingPhase(NO_RISE, symptoms = mapOf(4 to listOf("DIZZINESS", "CHEST_PAIN"), 6 to listOf("DYSPNEA"))))
        assertEquals(listOf("CHEST_PAIN", "DYSPNEA"), symptoms.doctorReasons)
        val item = StandTestEvaluator.item(test(baseline + standingPhase(NO_RISE, symptoms = mapOf(4 to listOf("CHEST_PAIN")))))
        assertTrue(item.discussWithDoctor)
        assertEquals(NOT_MET, item.overall)
    }

    private fun input(readings: List<StandTestReadingDto>, status: String = "COMPLETED", abortedAt: Int? = null, reason: String? = null) =
        StandTestInput("2026-11-20", start, "NASA_LEAN", "GUIDED", status, abortedAt, reason, readings)

    @Test
    fun `validation of the test document`() = withServices { services, _ ->
        fun invalid(input: StandTestInput) = assertApiError(400, "validation") { services.standTests.create(input) }
        invalid(input(emptyList()))
        invalid(input(listOf(lying(0, 70))))
        invalid(input(listOf(standing(31, 90))))
        invalid(input(listOf(standing(3, 90), standing(3, 92))))
        invalid(input(listOf(StandTestReadingDto("SITTING", 3, 90))))
        invalid(input(listOf(standing(3, 90, null, "FAINTING"))))
        invalid(input(listOf(StandTestReadingDto("STANDING", 3, systolic = 120))))
        invalid(input(listOf(standing(3, 90, 80 to 85))))
        invalid(input(listOf(standing(3, 300))))
        invalid(input(listOf(standing(3))))
        invalid(input(baseline, status = "ABORTED"))
        invalid(input(baseline).copy(protocol = "TILT"))

        val symptomsOnly = services.standTests.create(input(listOf(standing(4, null, null, "NAUSEA", "DIZZINESS")) + baseline))
        assertEquals(listOf("SUPINE", "SUPINE", "SUPINE", "STANDING"), symptomsOnly.readings.map { it.phase }, "sorted, supine first")
        assertEquals(listOf("DIZZINESS", "NAUSEA"), symptomsOnly.readings.last().symptoms, "codes in display order")

        val cleared = services.standTests.create(input(baseline, abortedAt = 4, reason = "SYMPTOMS"))
        assertNull(cleared.abortedAtMinute, "a completed test has no abort data")
        assertNull(cleared.abortReason)
        val aborted = services.standTests.create(input(baseline + standing(0, 90), "ABORTED", 0, "SYMPTOMS"))
        assertEquals(0, aborted.abortedAtMinute)
    }

    @Test
    fun `conditions are read from the journal`() = withServices { services, _ ->
        val date = "2026-11-20"
        val med = services.entries.createMedicationDef(MedicationDefInput(name = "Cetirizin", unit = "mg", kind = "H1"))
        val stabilizer = services.entries.createMedicationDef(MedicationDefInput(name = "Cromoglicinsäure", unit = "mg", kind = "STABILIZER"))
        services.schedules.create(ScheduleInput(stabilizer.id, "2026-11-01", dose = 200.0, timesPerDay = 4))
        services.schedules.create(ScheduleInput(med.id, "2026-10-01", "2026-10-31", dose = 10.0))
        services.entries.createMedicationEntry(MedicationEntryInput("2026-11-19", at("2026-11-19", "21:00"), med.id, 10.0))
        services.entries.createMedicationEntry(MedicationEntryInput("2026-11-19", at("2026-11-19", "08:00"), med.id, 10.0))
        services.entries.createMeal(MealInput(date = date, timestamp = at(date, "07:40")))
        services.entries.createMeal(MealInput(date = date, timestamp = at(date, "06:30")))
        services.entries.createDrink(DrinkInput(date, at(date, "08:15"), volumeMl = 500))
        services.entries.createDrink(DrinkInput(date, at(date, "06:00"), volumeMl = 300))
        services.entries.createEpisode(EpisodeInput("2026-11-19", at("2026-11-19", "18:00"), at("2026-11-19", "19:30"), grade = 2))
        val test = services.standTests.create(input(baseline + standingPhase(RISE)))

        // Standing medication: the evening counts without an entry, the morning was left out.
        val standing = services.entries.createMedicationDef(MedicationDefInput(name = "Famotidin", unit = "mg", kind = "H2")).id
        val phase = services.schedules.create(ScheduleInput(standing, "2026-11-01", dose = 20.0, times = listOf("07:00", "22:00"), countsFrom = at("2026-11-10", "00:00")))
        services.schedules.note(IntakeExceptionInput(standing, date, "07:00", taken = false, baseRev = 0))

        val evaluation = services.standTests.evaluation(test.id)
        val conditions = evaluation.conditions
        assertEquals(
            listOf(Triple(at("2026-11-19", "21:00"), med.id, false), Triple(at("2026-11-19", "22:00"), standing, true)),
            conditions.medications.map { Triple(it.timestamp, it.medicationDefId, it.assumed) },
        )
        assertEquals(listOf(stabilizer.id, standing), conditions.schedules.map { it.medicationDefId })
        services.schedules.delete(phase.id, phase.rev)
        assertEquals(1, conditions.mealsBefore)
        assertEquals(at(date, "07:40"), conditions.lastMealTime)
        assertEquals(500, conditions.fluidBeforeMl)
        assertTrue(conditions.reactionBefore)
        assertFalse(conditions.reactionDuring)
        assertEquals(MET, evaluation.overall)
        assertEquals(test.id, evaluation.test.id)

        services.entries.createEpisode(EpisodeInput(date, at(date, "09:15"), grade = 1))
        assertTrue(services.standTests.evaluation(test.id).conditions.reactionDuring)
    }

    @Test
    fun `precheck looks at reactions of the last 24 and 72 hours`() {
        val clock = TestClock(at("2026-11-20", "08:00"))
        withServices(clock) { services, _ ->
            assertEquals(StandTestPrecheckDto(false, null, false), services.standTests.precheck())
            services.entries.createEpisode(EpisodeInput("2026-11-17", at("2026-11-17", "12:00"), at("2026-11-17", "14:00"), grade = 3))
            assertEquals(StandTestPrecheckDto(false, null, true), services.standTests.precheck())
            val recent = at("2026-11-19", "20:00")
            services.entries.createEpisode(EpisodeInput("2026-11-19", recent, at("2026-11-19", "21:00"), grade = 2))
            assertEquals(StandTestPrecheckDto(true, recent, true), services.standTests.precheck())
            clock.advance(4L * 24 * 3600 * 1000)
            assertEquals(StandTestPrecheckDto(false, null, false), services.standTests.precheck())
        }
    }

    @Test
    fun `stand test api over http`() = apiTest { client, _ ->
        val created: StandTestDto = client.post("/api/stand-tests") {
            contentType(ContentType.Application.Json)
            setBody(input(baseline + standingPhase(RISE)))
        }.body()
        val invalid = client.post("/api/stand-tests") {
            contentType(ContentType.Application.Json)
            setBody(input(listOf(standing(3, 90), standing(3, 91))))
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        val list: List<StandTestItemDto> = client.get("/api/stand-tests").body()
        assertEquals(MET, list.single().overall)
        assertEquals(35.5, list.single().maxHrIncrease)
        val evaluation: StandTestEvaluationDto = client.get("/api/stand-tests/${created.id}/evaluation").body()
        assertEquals(MET, evaluation.heartRate.outcome)
        assertEquals(NONE, evaluation.bloodPressure.outcome)
        val precheck: StandTestPrecheckDto = client.get("/api/stand-tests/precheck").body()
        assertFalse(precheck.recentReaction)

        val updated: StandTestDto = client.put("/api/stand-tests/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(input(baseline + standingPhase(NO_RISE)).copy(baseRev = created.rev, comment = "Praxis"))
        }.body()
        assertEquals("Praxis", updated.comment)
        val stale = client.put("/api/stand-tests/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(input(baseline).copy(baseRev = created.rev))
        }
        assertEquals(HttpStatusCode.Conflict, stale.status)
        val again: List<StandTestItemDto> = client.get("/api/stand-tests?from=2026-11-01&to=2026-11-30").body()
        assertEquals(NOT_MET, again.single().overall)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/stand-tests/${created.id}?baseRev=${updated.rev}").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/stand-tests/${created.id}/evaluation").status)
    }
}
