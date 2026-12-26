package com.mcas.server

import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.StandTestInput
import com.mcas.core.api.StandTestReadingDto
import com.mcas.core.api.TherapyReportDto
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import com.mcas.server.analysis.AnalysisData
import com.mcas.server.analysis.Blocks
import com.mcas.server.analysis.ChangeKind
import com.mcas.server.analysis.DayEngine
import com.mcas.server.analysis.DayFeature
import com.mcas.server.analysis.DayOutcome
import com.mcas.server.analysis.TherapyChanges
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** What trials (ADR 0025) mean for everything else that is worked out: they are exposures and changes, but no logged days. */
class TrialAnalysisTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 20)

    private fun day(back: Int) = today.minusDays(back.toLong()).toString()

    private fun at(back: Int, time: String) = today.minusDays(back.toLong()).atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()

    private fun scene(block: (Services, TestClock) -> Unit) {
        val clock = TestClock(at(0, "20:00"))
        withServices(clock) { services, _ -> block(services, clock) }
    }

    private fun Services.load(from: Int = 60, to: Int = 0): AnalysisData = db.read { AnalysisData.load(it, zone, today.minusDays(from.toLong()), today.minusDays(to.toLong()), at(0, "20:00")) }

    private fun Services.food(name: String) = entries.createFood(FoodInput(name)).id

    private fun Services.tryFood(food: String, from: Int, to: Int, time: String?) =
        trials.create(TrialInput("FOOD", foodItemId = food, startDate = day(from), endDate = day(to), time = time, start = TrialStartInput()))

    @Test
    fun `a food that is tried is eaten with the meal around that time or by itself, and makes no day a logged one`() = scene { services, _ ->
        val (rice, oats) = listOf("Reis", "Hafer").map { services.food(it) }
        services.entries.createMeal(MealInput(day(3), at(3, "08:30"), foodIds = listOf(rice)))
        services.entries.createMeal(MealInput(day(2), at(2, "12:00"), foodIds = listOf(oats)))
        services.entries.createMeal(MealInput(day(1), at(1, "19:00"), foodIds = listOf(rice)))
        services.entries.patchDailyLog(day(1), buildJsonObject { put("energyLevel", JsonPrimitive(1)) })
        services.tryFood(oats, 4, 0, "08:00")
        val data = services.load(5)
        val eaten = data.meals.map { Triple(data.date(it.day).dayOfMonth, it.foods.map { id -> if (id == oats) "Hafer" else "Reis" }.sorted(), it.entered) }
        assertEquals(
            listOf(
                Triple(16, listOf("Hafer"), false), Triple(17, listOf("Hafer", "Reis"), true), Triple(18, listOf("Hafer"), true),
                Triple(19, listOf("Hafer"), false), Triple(19, listOf("Reis"), true), Triple(20, listOf("Hafer"), false),
            ),
            eaten,
        )
        // One meal, a check-in and a trial: that is no day with two meals.
        assertFalse(data.isObserved(4) || data.routineDays()[4])
        val stats = services.analysis.foods().foods.associateBy { it.foodId }
        assertEquals(5 to day(0), stats.getValue(oats).let { it.eaten to it.lastEaten })
        assertEquals(2 to day(1), stats.getValue(rice).let { it.eaten to it.lastEaten })
    }

    @Test
    fun `without a time it is only known that it was eaten on that day`() = scene { services, _ ->
        val oats = services.food("Hafer")
        services.entries.createMeal(MealInput(day(5), at(5, "08:00"), foodIds = listOf(oats)))
        services.tryFood(oats, 4, 3, null)
        val data = services.load(6)
        assertEquals(1, data.meals.size)
        val feature = DayEngine(data, DayOutcome.ENERGY, emptySet(), 2).features.single { it.key == "food:$oats" && it.lag == 0 }
        assertEquals(listOf(DayFeature.ABSENT, 8 * 3_600_000L, DayFeature.UNTIMED, DayFeature.UNTIMED, DayFeature.ABSENT), feature.exposure.take(5))
    }

    private fun Services.famotidine(): String = entries.createMedicationDef(MedicationDefInput("Famotidin", "mg")).id

    private fun Services.regularly(medication: String, from: Int = 200, dose: Double = 20.0): ScheduleDto =
        schedules.create(ScheduleInput(medication, day(from), dose = dose, times = listOf("08:00"), countsFrom = at(from, "00:00")))

    private fun Services.tryMedication(kind: String, medication: String, from: Int, to: Int, dose: Double? = null) = trials.create(
        TrialInput(kind, medicationDefId = medication, dose = dose, times = listOf("08:00").takeIf { kind == "MEDICATION" }, startDate = day(from), endDate = day(to), start = TrialStartInput()),
    )

    private fun TherapyReportDto.kinds() = changes.map { it.kind to it.date }

    @Test
    fun `another dose for a while and the return from it are no change of the therapy`() = scene { services, _ ->
        val famotidine = services.famotidine()
        services.regularly(famotidine)
        services.tryMedication("DOSE", famotidine, 20, 11, 40.0)
        assertEquals(listOf("START" to day(200)), services.analysis.therapy().kinds())
        // For the days around it, it still is one.
        assertEquals(listOf(ChangeKind.START to false, ChangeKind.DOSE_CHANGE to true, ChangeKind.DOSE_CHANGE to true), TherapyChanges.compute(services.load(210)).map { it.kind to (it.trial != null) })
        // Left out for some days: the same.
        services.tryMedication("OMIT", famotidine, 6, 2)
        assertEquals(listOf("START" to day(200)), services.analysis.therapy().kinds())
        assertEquals(listOf(ChangeKind.STOP, ChangeKind.START), TherapyChanges.compute(services.load(210)).sortedBy { it.day }.takeLast(2).map { it.kind })
    }

    @Test
    fun `a dose the person keeps after the trial is a change like any other`() = scene { services, _ ->
        val famotidine = services.famotidine()
        val phase = services.regularly(famotidine)
        for (back in 0..120) services.entries.patchDailyLog(day(back), buildJsonObject { put("energyLevel", JsonPrimitive(1)) })
        services.tryMedication("DOSE", famotidine, 40, 31, 40.0)
        services.schedules.change(phase.id, ScheduleChangeInput(day(30), dose = 40.0, baseRev = phase.rev))
        val report = services.analysis.therapy()
        assertEquals(listOf("START" to day(200), "DOSE_CHANGE" to day(30)), report.kinds())
        assertEquals(listOf(40, 30), TherapyChanges.compute(services.load(210)).filter { it.trial != null }.map { 210 - it.day })
        // The four weeks before it are those before the trial: on its days it was the other dose already.
        val change = report.changes.last()
        assertEquals(day(40 + 28) to day(41), change.beforeFrom to change.beforeTo)
        assertEquals(listOf(day(40)), change.confounders.filter { it.kind == "TRIAL" }.map { it.date })
    }

    @Test
    fun `whoever goes on with what they have tried does not compare it with itself`() = scene { services, _ ->
        val famotidine = services.famotidine()
        for (back in 0..150) services.entries.patchDailyLog(day(back), buildJsonObject { put("energyLevel", JsonPrimitive(if (back > 60) if (back % 3 == 0) -2 else -1 else if (back % 3 == 0) 2 else 1)) })
        // Tried for four weeks in two trials, and taken regularly from the day after on.
        services.tryMedication("MEDICATION", famotidine, 60, 47, 20.0)
        services.tryMedication("MEDICATION", famotidine, 46, 33, 20.0)
        services.regularly(famotidine, from = 32)
        val start = services.analysis.therapy().changes.single()
        assertEquals(day(61) to "HIGHER", start.beforeTo to start.energy!!.category)
        assertEquals(setOf("BEFORE", "TRIAL", "AFTER"), start.weeks.map { it.segment }.toSet() - "EARLIER")
        assertEquals(2, start.confounders.count { it.kind == "TRIAL" })
    }

    @Test
    fun `set up as regular on the last day of the trial, or before it is over, it is the same change`() {
        for ((name, last) in mapOf("the day before" to 33, "the same day" to 32, "still tried" to 28)) scene { services, _ ->
            val famotidine = services.famotidine()
            for (back in 0..150) services.entries.patchDailyLog(day(back), buildJsonObject { put("energyLevel", JsonPrimitive(if (back > 46) if (back % 3 == 0) -2 else -1 else if (back % 3 == 0) 2 else 1)) })
            services.tryMedication("MEDICATION", famotidine, 46, last, 20.0)
            // Set up by the other device, which did not know of the trial.
            services.schedules.create(ScheduleInput(famotidine, day(32), dose = 20.0, times = listOf("08:00"), countsFrom = at(32, "00:00")))
            val start = services.analysis.therapy().changes.single()
            assertEquals(day(47) to "HIGHER", start.beforeTo to start.energy!!.category, name)
            // Its own days are not what came after, either.
            val settled = minOf(32, last - 1)
            assertEquals(day(settled) to day(settled - 27), start.afterFrom to start.afterTo, name)
        }
    }

    @Test
    fun `as long as another dose is tried, nothing is known about the one that is planned now`() = scene { services, _ ->
        val famotidine = services.famotidine()
        val phase = services.regularly(famotidine)
        for (back in 0..150) services.entries.patchDailyLog(day(back), buildJsonObject { put("energyLevel", JsonPrimitive(if (back in 23..50) if (back % 3 == 0) -2 else -1 else if (back % 3 == 0) 2 else 1)) })
        services.tryMedication("DOSE", famotidine, 50, 23, 40.0)
        // Set for good to a third dose while the other is still tried for more than three weeks.
        services.schedules.change(phase.id, ScheduleChangeInput(day(45), dose = 30.0, baseRev = phase.rev))
        val change = services.analysis.therapy().changes.last()
        assertEquals("DOSE_CHANGE" to day(45), change.kind to change.date)
        assertEquals(listOf(day(51), day(22)), listOf(change.beforeTo, change.afterFrom))
        assertTrue(change.energy!!.category != "LOWER", change.energy!!.category)
    }

    @Test
    fun `a trial that is long enough is a block of its own, a short one none`() = scene { services, _ ->
        val famotidine = services.famotidine()
        services.regularly(famotidine)
        for (back in 0..100) {
            services.entries.patchDailyLog(day(back), buildJsonObject { put("energyLevel", JsonPrimitive(1)) })
            services.evenings.answer(day(back), EveningInput(0, 0, 0))
        }
        val short = services.tryMedication("OMIT", famotidine, 60, 56)
        fun cuts() = Blocks.compute(services.load(100)).filter { it.reason != "SPLIT" }.map { it.reason to 100 - it.start }
        assertEquals(listOf("START" to 100), cuts())
        services.trials.delete(short.id, short.rev)
        services.tryMedication("OMIT", famotidine, 60, 51)
        assertEquals(listOf("START" to 100, "TRIAL_START" to 60, "TRIAL_END" to 50), cuts())
    }

    @Test
    fun `a new medication that was only tried has no before and after, but is named by that of others`() = scene { services, _ ->
        val (famotidine, ketotifen) = services.famotidine() to services.entries.createMedicationDef(MedicationDefInput("Ketotifen", "mg")).id
        for (back in 0..100) services.entries.patchDailyLog(day(back), buildJsonObject { put("energyLevel", JsonPrimitive(1)) })
        services.regularly(ketotifen, from = 30, dose = 1.0)
        services.tryMedication("MEDICATION", famotidine, 20, 14, 20.0)
        val oats = services.food("Hafer")
        services.tryFood(oats, 40, 38, "08:00")
        services.trials.create(TrialInput("HABIT", title = "Spazieren", startDate = day(10), endDate = day(8), start = TrialStartInput()))
        services.tryFood(oats, 90, 85, "08:00")
        val report = services.analysis.therapy()
        assertEquals(listOf("START" to day(30)), report.kinds())
        val named = report.changes.single().confounders.filter { it.kind == "TRIAL" || it.kind == "OTHER_CHANGE" }
        assertEquals(
            setOf(Triple(day(40), oats, "FOOD"), Triple(day(20), famotidine, "MEDICATION"), Triple(day(10), null, "Spazieren")),
            named.map { Triple(it.date, it.refId, it.detail) }.toSet(),
        )
    }

    @Test
    fun `a food challenge says that something was tried at the same time`() = scene { services, _ ->
        val (oats, tomato) = listOf("Hafer", "Tomate").map { services.food(it) }
        services.tryFood(oats, 6, 2, "08:00")
        val steps = listOf(ChallengeStepDto(0, "1 TL", time = at(4, "12:00")))
        val challenge = services.challenges.create(ChallengeInput(tomato, day(4), "ACTIVE", steps = steps))
        val evaluation = services.challenges.evaluation(challenge.id)
        assertEquals(oats to day(6), evaluation.confounders.single { it.kind == "TRIAL" }.let { it.refId to it.date })
        assertEquals("WARN" to listOf("TRIAL"), evaluation.preconditions.single { it.key == "OTHER_CHALLENGE" }.let { it.status to it.reasons })
        assertTrue(services.trials.check("HABIT", null, null, "Spazieren", null, day(0), day(0)).challenge)
    }

    @Test
    fun `eaten in a trial at no known time, it was eaten all the same for a challenge`() = scene { services, _ ->
        val oats = services.food("Hafer")
        services.tryFood(oats, 8, 3, null)
        val challenge = services.challenges.create(ChallengeInput(oats, day(4), "ACTIVE", steps = listOf(ChallengeStepDto(0, "1 TL", time = at(4, "12:00")))))
        val evaluation = services.challenges.evaluation(challenge.id)
        assertEquals("WARN" to listOf(day(7), day(6), day(5), day(4)), evaluation.preconditions.single { it.key == "WASHOUT" }.let { it.status to it.dates })
        assertEquals(listOf(day(4), day(3)), evaluation.confounders.filter { it.kind == "EXTRA_EXPOSURE" }.map { it.date })
    }

    @Test
    fun `a stand test names what is taken, not what is planned`() = scene { services, _ ->
        val famotidine = services.famotidine()
        services.regularly(famotidine)
        fun regular(back: Int): List<Pair<Double?, Int?>> {
            val readings = listOf(StandTestReadingDto("SUPINE", 1, 70), StandTestReadingDto("STANDING", 1, 90))
            val test = services.standTests.create(StandTestInput(day(back), at(back, "10:00"), "NASA_LEAN", "MANUAL", "COMPLETED", readings = readings))
            return services.standTests.evaluation(test.id).conditions.schedules.map { it.dose to it.timesPerDay }
        }
        assertEquals(listOf<Pair<Double?, Int?>>(20.0 to 1), regular(20))
        services.tryMedication("OMIT", famotidine, 15, 11)
        services.tryMedication("DOSE", famotidine, 10, 6, 40.0)
        assertEquals(listOf(emptyList(), listOf<Pair<Double?, Int?>>(40.0 to 1), listOf<Pair<Double?, Int?>>(20.0 to 1)), listOf(12, 8, 5).map { regular(it) })
        val ketotifen = services.entries.createMedicationDef(MedicationDefInput("Ketotifen", "mg")).id
        services.tryMedication("MEDICATION", ketotifen, 4, 2, 1.0)
        assertEquals(setOf<Pair<Double?, Int?>>(20.0 to 1, 1.0 to 1), regular(3).toSet())
    }

    @Test
    fun `a step of a challenge is a meal of the journal, never a portion of a trial`() = scene { services, _ ->
        val (oats, rice) = listOf("Hafer", "Reis").map { services.food(it) }
        services.tryFood(oats, 8, 4, "08:00")
        // One of its portions was eaten with a meal that says nothing about it.
        services.entries.createMeal(MealInput(day(4), at(4, "08:30"), foodIds = listOf(rice)))
        fun evaluation(id: String) = services.challenges.evaluation(id)
        val challenge = services.challenges.create(ChallengeInput(oats, day(3), "ACTIVE", steps = listOf(ChallengeStepDto(0, "1 TL"))))
        assertEquals<Any?>(null to emptyList<Any>(), evaluation(challenge.id).let { it.steps.single().exposureTime to it.foodMeals })
        assertEquals(listOf(day(6), day(5), day(4)), evaluation(challenge.id).preconditions.single { it.key == "WASHOUT" }.dates, "it was eaten all the same")
        val meal = services.entries.createMeal(MealInput(day(3), at(3, "12:00"), foodIds = listOf(oats)))
        assertEquals(listOf(meal.id), evaluation(challenge.id).foodMeals.map { it.id })
    }

    @Test
    fun `the doctor's report has the trials the person has judged, and when a medication was taken in another way`() = scene { services, _ ->
        val (oats, pear) = listOf("Hafer", "Birne").map { services.food(it) }
        services.tryFood(pear, 12, 10, null)
        val trial = services.tryFood(oats, 8, 6, "08:00")
        assertEquals(emptyList(), services.reports.doctor(day(30), day(0)).trials)
        services.trials.setVerdict(trial.id, TrialVerdictInput("UNCLEAR", trial.rev))
        // Tried again, without a verdict so far: that of the first one is not about it.
        val again = services.tryFood(oats, 1, -1, "08:00")
        val report = services.reports.doctor(day(30), day(0))
        assertEquals(listOf(again.id to null, trial.id to "UNCLEAR"), report.trials.single().trials.map { it.id to it.verdict })
        assertEquals(emptyList(), report.medicationTrials)

        val famotidine = services.famotidine()
        services.regularly(famotidine)
        val dose = services.tryMedication("DOSE", famotidine, 20, 16, 40.0)
        assertEquals(listOf(dose), services.reports.doctor(day(18), day(0)).medicationTrials)
        assertEquals(emptyList(), services.reports.doctor(day(15), day(0)).medicationTrials)
    }
}
