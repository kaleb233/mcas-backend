package com.mcas.server

import com.mcas.core.analysis.Reactions
import com.mcas.core.store.string
import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.ChallengeDto
import com.mcas.core.api.ChallengeEvaluationDto
import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengePrecheckDto
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealDto
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.OverviewDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.store.Seeds
import com.mcas.core.store.query
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Food challenges on the fixture plus synthetic, fully logged days from 21.11.2026 (quiet unless a
 * test adds something). The clock stands after all windows unless a test needs it in the middle.
 */
class ChallengeTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()
    private fun afterWindows() = TestClock(at("2026-12-02", "12:00"))

    private class World(val services: Services, val foods: Map<String, String>, val tags: Map<String, String>, val meds: Map<String, String>)

    /** Fixture, therapy phases for the regular medications, quiet logged days 21.11.–01.12. */
    private fun world(services: Services, quietUntil: String = "2026-12-01", skip: Set<String> = emptySet()): World {
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val catalog = services.entries.catalog()
        val world = World(
            services,
            catalog.foods.associate { it.name to it.id },
            catalog.tags.associate { it.name to it.id },
            catalog.medications.associate { it.name to it.id },
        )
        services.schedules.create(ScheduleInput(world.meds.getValue("Cetirizin"), "2026-07-24", null, 10.0, 2))
        services.schedules.create(ScheduleInput(world.meds.getValue("Famotidin"), "2026-07-24", null, 20.0, 1))
        services.schedules.create(ScheduleInput(world.meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, 28))
        var day = LocalDate.parse("2026-11-21")
        while (!day.isAfter(LocalDate.parse(quietUntil))) {
            val date = day.toString()
            if (date !in skip) world.quietDay(date)
            day = day.plusDays(1)
        }
        return world
    }

    private fun World.quietDay(date: String) {
        services.entries.patchDailyLog(date, buildJsonObject { put("energyLevel", 1); put("symptomFree", true) })
        meal(date, "07:30", "Quark", "Apfel")
        meal(date, "18:30", "Kartoffel", "Moehre")
        for ((name, time) in listOf("Cetirizin" to "08:00", "Famotidin" to "08:05", "Cetirizin" to "20:00")) intake(name, date, time)
        for (time in listOf("07:00", "12:00", "17:00", "22:00")) intake("Cromoglicinsaeure", date, time)
    }

    private fun World.meal(date: String, time: String, vararg names: String): MealDto =
        services.entries.createMeal(MealInput(date, at(date, time), foodIds = names.map { foods.getValue(it) }))

    private fun World.intake(name: String, date: String, time: String) =
        services.entries.createMedicationEntry(MedicationEntryInput(date, at(date, time), meds.getValue(name)))

    private fun World.symptom(key: String, date: String, time: String, severity: Int = 2) =
        services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, time), symptomDefId = Seeds.symptomId(key), severity = severity))

    /** Birne at noon on 24./26./28.11. as steps 0/2/4. */
    private fun World.birneChallenge(status: String = "ACTIVE", hours: Int = 72, meals: Boolean = true): ChallengeDto {
        if (meals) for (date in listOf("2026-11-24", "2026-11-26", "2026-11-28")) meal(date, "12:00", "Birne", "Reis")
        return services.challenges.create(
            ChallengeInput(foods.getValue("Birne"), "2026-11-24", status, hours, listOf(step(0, "¼ Stück"), step(2, "½ Stück"), step(4, "1 Stück"))),
        )
    }

    private fun step(offset: Int, amount: String, mealId: String? = null, time: Long? = null, outcome: String? = null) =
        ChallengeStepDto(offset, amount, mealId, time, outcome)

    private fun World.evaluate(challenge: ChallengeDto): ChallengeEvaluationDto = services.challenges.evaluation(challenge.id)

    private fun ChallengeDto.input(
        status: String = this.status,
        steps: List<ChallengeStepDto> = this.steps,
        verdict: String? = this.verdict,
        safetyConfirmed: Boolean = this.safetyConfirmedAt != null,
    ) = ChallengeInput(foodItemId, startDate, status, observationHours, steps, verdict, safetyConfirmed, comment, rev)

    // ---- Outcomes and verdict --------------------------------------------------------------

    @Test
    fun `a tolerated food gets quiet steps and a proposed verdict, the catalog changes only on request`() = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val challenge = world.birneChallenge()
        val result = world.evaluate(challenge)
        assertEquals("READY", result.stage)
        assertEquals(listOf("NONE", "NONE", "NONE"), result.steps.map { it.proposal })
        assertTrue(result.steps.all { it.exposureSource == "SUGGESTED" && it.windowComplete })
        assertEquals("TOLERATED", result.suggestedVerdict)
        assertFalse(result.abortRecommended)
        assertEquals(List(5) { "OK" }, result.preconditions.map { it.status }, result.preconditions.toString())
        assertFalse(result.safety.required)
        assertTrue(result.steps.all { it.chance8h != null && it.chanceComparisons >= 10 })
        assertEquals(at("2026-12-01", "12:00"), result.observationEnd)

        assertApiError(409, "no_verdict") { services.challenges.applyVerdict(challenge.id, ApplyVerdictInput(food(services, "Birne").rev)) }
        val confirmed = result.steps.map { step(challenge.steps[it.index].dayOffset, challenge.steps[it.index].amount, it.mealId, it.exposureTime, it.proposal) }
        val done = services.challenges.update(challenge.id, challenge.input(status = "DONE", steps = confirmed, verdict = "TOLERATED"))
        assertEquals("UNKNOWN", food(services, "Birne").tolerance, "a verdict never changes the catalog by itself")
        assertTrue(world.evaluate(done).steps.all { it.exposureSource == "LINKED" && !it.confirmedDiffers })
        assertApiError(409, "stale") { services.challenges.applyVerdict(done.id, ApplyVerdictInput(food(services, "Birne").rev - 1)) }
        val applied = services.challenges.applyVerdict(done.id, ApplyVerdictInput(food(services, "Birne").rev))
        assertEquals("SAFE", applied.tolerance)
    }

    @Test
    fun `reactions in a step lead to an abort recommendation and the matching verdict proposal`() {
        fun scenario(date: String, time: String, expected: String, reason: String) = withServices(afterWindows()) { services, _ ->
            val world = world(services)
            world.symptom("itching", date, time)
            val result = world.evaluate(world.birneChallenge())
            assertTrue(result.abortRecommended)
            assertEquals(expected, result.suggestedVerdict, "$date $time: ${result.steps.map { it.proposal }}")
            assertEquals(listOf(reason), result.suggestionReasons.take(1))
        }
        // Step 2 + 3 h: step 1 was quiet – dose dependent.
        withServices(afterWindows()) { services, _ ->
            val world = world(services)
            world.symptom("itching", "2026-11-26", "15:00")
            val result = world.evaluate(world.birneChallenge())
            assertEquals(listOf("NONE", "REACTION", "NONE"), result.steps.map { it.proposal })
            val reaction = result.steps[1].reactions.single()
            assertEquals(180 to "2-8", reaction.delayMin to reaction.band)
            assertFalse(reaction.critical)
        }
        scenario("2026-11-26", "15:00", "DOSE_DEPENDENT", "LATER_STEP")
        scenario("2026-11-24", "15:00", "NOT_TOLERATED", "FIRST_STEP")
        // Step 2 + 30 h: a late reaction alone does not make a verdict.
        scenario("2026-11-27", "18:00", "UNCLEAR", "LATE_REACTION")
    }

    @Test
    fun `confounders during the test are listed, masking medication keeps a quiet step unclear`() = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val hirse = services.entries.createFood(FoodInput("Hirse", "GRAIN")).id
        services.entries.createMeal(MealInput("2026-11-25", at("2026-11-25", "12:30"), foodIds = listOf(hirse)))
        world.meal("2026-11-27", "12:30", "Tomate")
        services.entries.createDayTag(DayTagInput("2026-11-24", world.tags.getValue("Stress"), at("2026-11-24", "16:00")))
        val rescue = services.entries.createMedicationDef(MedicationDefInput("Dimetinden", asNeeded = true)).id
        services.entries.createMedicationEntry(MedicationEntryInput("2026-11-28", at("2026-11-28", "14:00"), rescue))
        services.schedules.create(ScheduleInput(world.meds.getValue("Ketotifen"), "2026-11-25", null, 1.0, 2))
        val result = world.evaluate(world.birneChallenge())

        fun has(kind: String, refId: String? = null, step: Int? = null) =
            result.confounders.any { it.kind == kind && (refId == null || it.refId == refId) && (step == null || it.stepIndex == step) }
        assertTrue(has("NEW_FOOD", hirse, 0), result.confounders.toString())
        assertTrue(has("SUSPECT_FOOD", world.foods.getValue("Tomate"), 1))
        assertTrue(has("TRIGGER_TAG", world.tags.getValue("Stress"), 0))
        assertTrue(has("RESCUE_MEDICATION", rescue, 2))
        assertTrue(has("MEDICATION_CHANGE", world.meds.getValue("Ketotifen")))
        assertEquals("MASKED", result.steps[2].reason)
        assertEquals("UNCLEAR", result.steps[2].proposal)
        assertEquals("UNCLEAR", result.suggestedVerdict)
    }

    @Test
    fun `an intake on top of the standing medication masks a quiet step, the planned ones do not`() = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val medication = services.entries.createMedicationDef(MedicationDefInput("Desloratadin", "mg", 5.0, kind = "H1")).id
        services.schedules.create(ScheduleInput(medication, "2026-07-24", null, 5.0, times = listOf("22:00"), countsFrom = at("2026-11-01", "00:00")))
        val challenge = world.birneChallenge()
        fun last() = world.evaluate(challenge).steps.last().let { it.proposal to it.reason }
        fun note(taken: Boolean, dose: Double?, baseRev: Long) = services.schedules.note(IntakeExceptionInput(medication, "2026-11-28", "22:00", taken, dose, baseRev)).rev
        val quiet = last()
        assertEquals("NONE", quiet.first)
        val leftOut = note(taken = false, dose = null, baseRev = 0)
        assertEquals(quiet, last(), "what was left out hides nothing")
        val more = note(taken = true, dose = 10.0, baseRev = leftOut)
        assertEquals("UNCLEAR" to "MASKED", last())
        note(taken = true, dose = null, baseRev = more)
        assertEquals(quiet, last())
        services.entries.createMedicationEntry(MedicationEntryInput("2026-11-28", at("2026-11-28", "15:00"), medication, 5.0))
        assertEquals("UNCLEAR" to "MASKED", last())
    }

    // ---- Safety ----------------------------------------------------------------------------

    @Test
    fun `a grade 3 reaction after the food needs a fresh doctor confirmation before starting`() = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val hirse = services.entries.createFood(FoodInput("Hirse", "GRAIN")).id
        val past = services.entries.createMeal(MealInput("2026-11-10", at("2026-11-10", "12:00"), foodIds = listOf(hirse)))
        services.entries.createEpisode(EpisodeInput("2026-11-10", past.timestamp + 5 * Reactions.HOUR, past.timestamp + 7 * Reactions.HOUR, grade = 3))
        val precheck = services.challenges.precheck(hirse, "2026-11-24")
        assertTrue(precheck.safety.required)
        assertEquals(listOf("SEVERE_REACTION" to 300), precheck.safety.reasons.map { it.kind to it.delayMin })

        val input = ChallengeInput(hirse, "2026-11-24", "ACTIVE", 72, listOf(step(0, "1 EL")))
        assertApiError(409, "safety_confirmation_required") { services.challenges.create(input) }
        val planned = services.challenges.create(input.copy(status = "PLANNED"))
        assertNull(planned.safetyConfirmedAt)
        val started = services.challenges.update(planned.id, planned.input(status = "ACTIVE", safetyConfirmed = true))
        assertNotNull(started.safetyConfirmedAt)
        assertTrue(world.evaluate(started).safety.confirmed)
    }

    @Test
    fun `airway and circulation symptoms count within 24 h, linked episodes always`() {
        fun required(hoursAfter: Int, key: String): Boolean = withServices(afterWindows()) { services, _ ->
            world(services)
            val hirse = services.entries.createFood(FoodInput("Hirse", "GRAIN")).id
            val meal = services.entries.createMeal(MealInput("2026-11-10", at("2026-11-10", "12:00"), foodIds = listOf(hirse)))
            val time = meal.timestamp + hoursAfter * Reactions.HOUR
            services.entries.createSymptomEntry(SymptomEntryInput("2026-11-11", time, symptomDefId = Seeds.symptomId(key), severity = 1))
            services.challenges.precheck(hirse, "2026-11-24").safety.required
        }
        assertTrue(required(20, "throat_tightness"))
        assertFalse(required(30, "throat_tightness"))
        assertFalse(required(20, "itching"))

        withServices(afterWindows()) { services, _ ->
            world(services)
            val hirse = services.entries.createFood(FoodInput("Hirse", "GRAIN")).id
            services.entries.createEpisode(
                EpisodeInput("2026-10-01", at("2026-10-01", "15:00"), grade = 3, suspectedFoodIds = listOf(hirse)),
            )
            assertEquals(listOf("LINKED_EPISODE"), services.challenges.precheck(hirse, "2026-11-24").safety.reasons.map { it.kind })
        }
    }

    @Test
    fun `a critical symptom during a step is severe, never tolerated, and needs a new confirmation`() = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val challenge = world.birneChallenge()
        world.symptom("dyspnea", "2026-11-26", "12:40", severity = 1)
        val result = world.evaluate(challenge)
        assertEquals("SEVERE", result.steps[1].proposal)
        assertTrue(result.steps[1].reactions.single().critical)
        assertTrue(result.abortRecommended)
        assertEquals("NOT_TOLERATED", result.suggestedVerdict)
        assertTrue(result.safety.required)
        assertFalse(result.safety.confirmed)
        // Confirmed as severe, a later challenge of the same food needs a confirmation too.
        val severe = result.steps.map { step(challenge.steps[it.index].dayOffset, challenge.steps[it.index].amount, it.mealId, it.exposureTime, it.proposal) }
        services.challenges.update(challenge.id, challenge.input(status = "ABORTED", steps = severe, verdict = "NOT_TOLERATED"))
        val next = ChallengeInput(challenge.foodItemId, "2026-12-10", "ACTIVE", 72, listOf(step(0, "¼ Stück")))
        assertApiError(409, "safety_confirmation_required") { services.challenges.create(next) }
        assertTrue(services.challenges.precheck(challenge.foodItemId, "2026-12-10").safety.reasons.any { it.kind == "CHALLENGE_SEVERE" })
    }

    // ---- Missing data and timing -----------------------------------------------------------

    @Test
    fun `missing days make a step unclear, open windows run and reactions show at once`() {
        withServices(afterWindows()) { services, _ ->
            val world = world(services, skip = setOf("2026-11-27"))
            val result = world.evaluate(world.birneChallenge())
            assertEquals("UNCLEAR", result.steps[1].proposal)
            assertEquals("UNOBSERVED" to listOf("2026-11-27"), result.steps[1].reason to result.steps[1].reasonDates)
            assertTrue(result.confounders.any { it.kind == "MISSING_DATA" && it.date == "2026-11-27" })
        }
        withServices(TestClock(at("2026-11-27", "09:00"))) { services, _ ->
            val world = world(services, quietUntil = "2026-11-26")
            world.symptom("flush", "2026-11-26", "16:00")
            val result = world.evaluate(world.birneChallenge(meals = false).also {
                world.meal("2026-11-24", "12:00", "Birne", "Reis")
                world.meal("2026-11-26", "12:00", "Birne", "Reis")
            })
            assertEquals(listOf("NONE", "REACTION", "PLANNED"), result.steps.map { it.proposal })
            assertEquals("RUNNING", result.stage)
            assertEquals(2, result.nextStepIndex)
            assertFalse(result.steps[1].windowComplete)
        }
        withServices(TestClock(at("2026-11-25", "09:00"))) { services, _ ->
            val world = world(services, quietUntil = "2026-11-24")
            world.meal("2026-11-24", "12:00", "Birne", "Reis")
            val challenge = services.challenges.create(
                ChallengeInput(world.foods.getValue("Birne"), "2026-11-24", "ACTIVE", 72, listOf(step(0, "1 Stück"))),
            )
            assertEquals("RUNNING", world.evaluate(challenge).steps.single().proposal)
            assertEquals("OBSERVING", world.evaluate(challenge).stage)
        }
    }

    @Test
    fun `an exposure during a reaction and untimed symptom tags are judged carefully`() {
        withServices(afterWindows()) { services, _ ->
            val world = world(services)
            world.symptom("flush", "2026-11-24", "11:00")
            assertEquals("ACTIVE_REACTION", world.evaluate(world.birneChallenge()).steps[0].reason)
        }
        for ((date, expected) in listOf("2026-11-24" to ("UNCLEAR" to "UNTIMED_SAME_DAY"), "2026-11-25" to ("REACTION" to "UNTIMED_LATER"))) {
            withServices(afterWindows()) { services, _ ->
                val world = world(services)
                services.entries.createDayTag(DayTagInput(date, world.tags.getValue("Flush"), null))
                val first = world.evaluate(world.birneChallenge()).steps[0]
                assertEquals(expected, first.proposal to first.reason)
            }
            // "More complaints" in the evening says just as much, and as little about when they began.
            withServices(afterWindows()) { services, _ ->
                val world = world(services)
                services.evenings.answer(date, EveningInput(0, 0, 1))
                val first = world.evaluate(world.birneChallenge()).steps[0]
                assertEquals(expected, first.proposal to first.reason)
            }
        }
    }

    /**
     * How likely a reaction is anyway, with a third of the days bad. That has to come out the same whether every evening of the
     * eight weeks before was answered, only the last two weeks (before that only bad days were written down), or the bad
     * days are known from the evenings alone.
     */
    @Test
    fun `how likely a reaction is anyway is learnt from days that count like those of the challenge`() {
        for (journal in listOf("answered", "answered lately", "only the evenings")) withServices(TestClock(at("2026-11-10", "12:00"))) { services, _ ->
            val (rice, food) = listOf("Reis", "Neues").map { services.entries.createFood(FoodInput(it)).id }
            val start = LocalDate.parse("2026-10-27")
            for (back in 56L downTo -3L) {
                val date = start.minusDays(back).toString()
                // Two bad days in a row: written down alone, they would make a reaction look certain.
                val bad = back > 0 && back % 6 < 2
                val answered = journal != "answered lately" || back <= 14
                if (answered) services.evenings.answer(date, EveningInput(0, 0, if (bad && journal == "only the evenings") 1 else 0))
                if (bad || answered) for (time in listOf("07:30", "18:30")) services.entries.createMeal(MealInput(date, at(date, time), foodIds = listOf(rice)))
                if (bad && !answered) services.entries.patchDailyLog(date, buildJsonObject { put("energyLevel", 0) })
                if (bad && journal != "only the evenings") services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, "16:00"), symptomDefId = Seeds.symptomId("flush"), severity = 2))
            }
            val meal = services.entries.createMeal(MealInput("$start", at("$start", "13:00"), foodIds = listOf(food)))
            val challenge = services.challenges.create(ChallengeInput(food, "$start", "ACTIVE", 24, listOf(step(0, "klein", meal.id))))
            val evaluated = services.challenges.evaluation(challenge.id).steps.single()
            assertTrue(evaluated.chanceComparisons >= 30, "$journal: ${evaluated.chanceComparisons} comparisons")
            assertEquals(0.33, evaluated.chance8h!!, 0.07, journal)
        }
    }

    // ---- Linking meals ---------------------------------------------------------------------

    @Test
    fun `step meals are suggested, flagged when ambiguous and replaced after a re-import`() = withServices(afterWindows()) { services, dir ->
        val world = world(services)
        world.meal("2026-11-24", "12:00", "Birne")
        world.meal("2026-11-24", "18:45", "Birne")
        world.meal("2026-11-27", "12:00", "Birne")
        val challenge = services.challenges.create(
            ChallengeInput(world.foods.getValue("Birne"), "2026-11-24", "ACTIVE", 72, listOf(step(0, "½"), step(2, "1"), step(5, "2"))),
        )
        val result = world.evaluate(challenge)
        assertEquals(listOf("MULTIPLE", "SHIFTED", null), result.steps.map { it.linkProblem })
        assertEquals(listOf("SUGGESTED", "SUGGESTED", "NOT_LOGGED"), result.steps.map { it.exposureSource ?: it.proposal })
        assertTrue(result.confounders.none { it.kind == "EXTRA_EXPOSURE" && it.refId == result.steps[1].mealId })
        assertTrue(result.foodMeals.size >= 3)

        // A step linked to a meal that disappears on re-import falls back to a meal near its stored time.
        val fixtureMeal = services.db.read { conn ->
            conn.query(
                """
                SELECT m.id, m.timestamp, m.date FROM meal_entries m JOIN meal_food_cross_ref x ON x.mealEntryId = m.id
                WHERE x.foodItemId = ? AND m.origin = 'import' ORDER BY m.timestamp DESC LIMIT 1
                """.trimIndent(),
                world.foods.getValue("Birne"),
            ) { Triple(it.string(1), it.getLong(2), it.string(3)) }.single()
        }
        val linked = services.challenges.create(
            ChallengeInput(world.foods.getValue("Birne"), fixtureMeal.third, "DONE", 72, listOf(step(0, "1", fixtureMeal.first, fixtureMeal.second, "NONE")), "UNCLEAR"),
        )
        val copy = Fixtures.appBackupCopy(dir)
        java.sql.DriverManager.getConnection("jdbc:sqlite:$copy").use { conn ->
            conn.createStatement().use { it.executeUpdate("DELETE FROM meal_food_cross_ref WHERE mealEntryId = '${fixtureMeal.first}'") }
            conn.createStatement().use { it.executeUpdate("DELETE FROM meal_entries WHERE id = '${fixtureMeal.first}'") }
        }
        services.imports.import(copy, ImportMode.MERGE, force = true)
        val replacement = world.meal(fixtureMeal.third, LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(fixtureMeal.second + 3_600_000), zone).toLocalTime().toString(), "Birne")
        val after = world.evaluate(linked).steps.single()
        assertEquals("LINK_BROKEN" to "REPLACEMENT", after.linkProblem to after.exposureSource)
        assertEquals(replacement.id, after.mealId)
        // Saving the unchanged broken link still works, a new dead link does not.
        services.challenges.update(linked.id, linked.input(steps = linked.steps.map { it.copy(note = "Handy-Eintrag gelöscht") }))
        assertApiError(400, "validation") {
            services.challenges.create(ChallengeInput(world.foods.getValue("Birne"), "2026-12-05", "PLANNED", 72, listOf(step(0, "1", fixtureMeal.first))))
        }
        assertApiError(400, "validation") {
            val noBirne = world.meal("2026-11-30", "12:00", "Reis")
            services.challenges.create(ChallengeInput(world.foods.getValue("Birne"), "2026-11-30", "PLANNED", 72, listOf(step(0, "1", noBirne.id))))
        }
    }

    // ---- Preconditions and rules -----------------------------------------------------------

    @Test
    fun `each precondition reports its own problem`() = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val birne = world.foods.getValue("Birne")
        fun check(key: String) = services.challenges.precheck(birne, "2026-11-25").preconditions.single { it.key == key }
        assertTrue(services.challenges.precheck(birne, "2026-11-25").preconditions.all { it.status == "OK" })

        world.symptom("headache", "2026-11-23", "10:00")
        assertEquals("WARN" to listOf("REACTION"), check("STABLE_DAYS").let { it.status to it.reasons })
        world.meal("2026-11-23", "12:00", "Birne")
        assertEquals("WARN", check("WASHOUT").status)
        val hirse = services.entries.createFood(FoodInput("Hirse", "GRAIN")).id
        services.entries.createMeal(MealInput("2026-11-24", at("2026-11-24", "12:00"), foodIds = listOf(hirse, world.foods.getValue("Tomate"))))
        assertEquals(setOf(hirse, world.foods.getValue("Tomate")), check("KNOWN_FOODS").refIds.toSet())
        services.schedules.create(ScheduleInput(world.meds.getValue("Ketotifen"), "2026-11-20", null, 1.0, 2, 14))
        assertEquals("WARN" to listOf("CHANGE"), check("MEDICATION").let { it.status to it.reasons })
        assertEquals("UNKNOWN" to listOf("FUTURE"), services.challenges.precheck(birne, "2026-12-20").preconditions.first().let { it.status to it.reasons })
        services.entries.createEpisode(EpisodeInput("2026-11-22", at("2026-11-22", "09:00"), grade = 1))
        assertTrue("OPEN_EPISODE" in check("STABLE_DAYS").reasons)
    }

    @Test
    fun `only one challenge runs at a time and finished ones need a verdict`(): Unit = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val first = world.birneChallenge()
        val second = ChallengeInput(world.foods.getValue("Apfel"), "2026-12-01", "ACTIVE", 72, listOf(step(0, "½")))
        assertApiError(409, "challenge_active") { services.challenges.create(second) }
        val planned = services.challenges.create(second.copy(status = "PLANNED"))
        assertEquals("WARN", services.challenges.evaluation(planned.id).preconditions.single { it.key == "OTHER_CHALLENGE" }.status)
        assertApiError(400, "validation") { services.challenges.update(first.id, first.input(status = "DONE", verdict = null)) }
        assertApiError(400, "validation") { services.challenges.update(first.id, first.input(verdict = "TOLERATED")) }
        assertApiError(400, "validation") { services.challenges.create(second.copy(status = "PLANNED", steps = listOf(step(3, "1"), step(1, "2")))) }
        assertApiError(400, "validation") { services.challenges.create(second.copy(status = "PLANNED", steps = emptyList())) }
        assertApiError(400, "validation") { services.challenges.create(second.copy(status = "PLANNED", observationHours = 12)) }
        val aborted = services.challenges.update(first.id, first.input(status = "ABORTED"))
        assertNull(aborted.verdict)
        assertEquals("FINISHED", services.challenges.evaluation(aborted.id).stage)
        services.challenges.update(planned.id, planned.input(status = "ACTIVE"))
    }

    @Test
    fun `evaluating never writes and windows keep their length across the clock change`() = withServices(afterWindows()) { services, _ ->
        val world = world(services)
        val challenge = world.birneChallenge()
        fun maxRev() = services.db.read { conn -> conn.query("SELECT MAX(rev) FROM change_log") { it.getLong(1) }.single() }
        val before = maxRev()
        world.evaluate(challenge)
        services.challenges.precheck(challenge.foodItemId, "2026-11-24")
        services.challenges.activeSummary()
        assertEquals(before, maxRev())

        val meal = world.meal("2026-10-24", "12:00", "Birne")
        val dst = services.challenges.create(
            ChallengeInput(world.foods.getValue("Birne"), "2026-10-24", "DONE", 72, listOf(step(0, "1", meal.id)), "UNCLEAR"),
        )
        val windowStep = world.evaluate(dst).steps.single()
        assertEquals(72 * Reactions.HOUR, windowStep.windowEnd!! - windowStep.exposureTime!!)
    }

    // ---- HTTP ------------------------------------------------------------------------------

    @Test
    fun `challenges over http`() = apiTest(afterWindows()) { client, services ->
        val world = world(services)
        listOf("2026-11-24", "2026-11-26", "2026-11-28").forEach { world.meal(it, "12:00", "Birne", "Reis") }
        val created = client.post("/api/challenges") {
            contentType(ContentType.Application.Json)
            setBody(ChallengeInput(world.foods.getValue("Birne"), "2026-11-24", "ACTIVE", 72, listOf(step(0, "¼"), step(2, "½"), step(4, "1"))))
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val challenge = created.body<ChallengeDto>()
        assertEquals(listOf(challenge.id), client.get("/api/challenges").body<List<ChallengeDto>>().map { it.id })
        val evaluation = client.get("/api/challenges/${challenge.id}/evaluation").body<ChallengeEvaluationDto>()
        assertEquals("TOLERATED", evaluation.suggestedVerdict)
        val precheck = client.get("/api/challenges/precheck?foodId=${world.foods.getValue("Apfel")}&startDate=2026-12-03").body<ChallengePrecheckDto>()
        assertEquals(challenge.id, precheck.activeChallengeId)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/challenges/precheck?foodId=nope&startDate=2026-12-03").status)
        val overview = client.get("/api/overview").body<OverviewDto>()
        assertEquals(challenge.id, overview.activeChallenge?.id)
        assertEquals("READY", overview.activeChallenge?.stage)

        val stale = client.put("/api/challenges/${challenge.id}") {
            contentType(ContentType.Application.Json)
            setBody(challenge.input(status = "DONE", verdict = "TOLERATED").copy(baseRev = challenge.rev - 1))
        }
        assertEquals(HttpStatusCode.Conflict, stale.status)
        val done = client.put("/api/challenges/${challenge.id}") {
            contentType(ContentType.Application.Json)
            setBody(challenge.input(status = "DONE", verdict = "TOLERATED"))
        }.body<ChallengeDto>()
        val applied = client.post("/api/challenges/${done.id}/apply-verdict") {
            contentType(ContentType.Application.Json)
            setBody(ApplyVerdictInput(food(services, "Birne").rev))
        }
        assertEquals(HttpStatusCode.OK, applied.status)
        assertEquals("SAFE", applied.body<FoodDto>().tolerance)
        assertEquals(HttpStatusCode.Conflict, client.post("/api/challenges/${done.id}/apply-verdict") {
            contentType(ContentType.Application.Json)
            setBody(ApplyVerdictInput(0))
        }.status)
        assertNull(client.get("/api/overview").body<OverviewDto>().activeChallenge)
    }

    private fun food(services: Services, name: String): FoodDto = services.entries.catalog().foods.single { it.name == name }
}
