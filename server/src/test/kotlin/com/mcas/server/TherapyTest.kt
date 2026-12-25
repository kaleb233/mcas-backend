package com.mcas.server

import com.mcas.server.analysis.AnalysisData
import com.mcas.core.store.string
import com.mcas.server.analysis.BeforeAfter
import com.mcas.server.analysis.Blocks
import com.mcas.server.analysis.ChangeKind
import com.mcas.server.analysis.EffectCategory
import com.mcas.core.Ids
import com.mcas.core.analysis.ReactionSource
import com.mcas.server.analysis.TherapyChanges
import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TherapyChangeDto
import com.mcas.core.api.TherapyReportDto
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TherapyTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val from = LocalDate.parse("2026-07-24")
    private val to = LocalDate.parse("2026-11-20")

    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    /** Imports the fixture and returns medication ids by name. */
    private fun fixture(services: Services): Map<String, String> {
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        return services.entries.catalog().medications.associate { it.name to it.id }
    }

    private fun load(services: Services, start: LocalDate = from, end: LocalDate = to) =
        services.db.read { AnalysisData.load(it, zone, start, end, Long.MAX_VALUE) }

    private fun TherapyReportDto.change(scheduleId: String, kind: String = "START"): TherapyChangeDto =
        changes.single { it.scheduleId == scheduleId && it.kind == kind }

    // ---- Phases ----------------------------------------------------------------------------

    @Test
    fun `phases are validated, never overlap and a dose change splits a phase atomically`() = withServices { services, _ ->
        val meds = fixture(services)
        val cromo = meds.getValue("Cromoglicinsaeure")
        val phase = services.schedules.create(ScheduleInput(cromo, "2026-09-22", null, 200.0, 4, 28))

        assertApiError(409, "schedule_overlap") { services.schedules.create(ScheduleInput(cromo, "2026-10-01", "2026-10-10", 100.0, 2)) }
        assertApiError(400, "validation") { services.schedules.create(ScheduleInput(cromo, "2026-09-01", "2026-08-01")) }
        assertApiError(400, "validation") { services.schedules.create(ScheduleInput(meds.getValue("Ketotifen"), "2026-09-01", timesPerDay = 0)) }
        assertApiError(400, "validation") { services.schedules.create(ScheduleInput(meds.getValue("Ketotifen"), "2026-09-01", rampUpDays = 365)) }
        assertApiError(400, "validation") { services.schedules.create(ScheduleInput("nope", "2026-09-01")) }
        // Another medication may overlap.
        services.schedules.create(ScheduleInput(meds.getValue("Ketotifen"), "2026-10-01", "2026-10-31", 1.0, 2))

        assertApiError(400, "validation") { services.schedules.change(phase.id, ScheduleChangeInput("2026-09-22", baseRev = phase.rev)) }
        val next = services.schedules.change(phase.id, ScheduleChangeInput("2026-10-20", 200.0, 2, 0, baseRev = phase.rev))
        val cromoPhases = services.schedules.list().filter { it.medicationDefId == cromo }.sortedBy { it.startDate }
        assertEquals(listOf("2026-09-22" to "2026-10-19", "2026-10-20" to null), cromoPhases.map { it.startDate to it.endDate })
        assertEquals(2, next.timesPerDay)
        assertEquals(28, cromoPhases.first().rampUpDays)
        assertApiError(409, "stale") { services.schedules.change(phase.id, ScheduleChangeInput("2026-10-01", baseRev = phase.rev)) }

        // A medication with phases is in use.
        val medicationRev = services.entries.catalog().medications.single { it.id == cromo }.rev
        assertApiError(409, "in_use") { services.entries.delete(Tables.medicationDefs, cromo, medicationRev) }
    }

    @Test
    fun `suggestions come from the intake history and leave out what a phase covers`() = withServices { services, _ ->
        val meds = fixture(services)
        val byMedication = { list: List<ScheduleSuggestionDto> -> list.associateBy { it.medicationDefId } }
        val suggestions = byMedication(services.scheduleSuggestions.list())
        assertEquals(setOf("Cetirizin", "Famotidin", "Cromoglicinsaeure").map(meds::getValue).toSet(), suggestions.keys)
        val cetirizin = suggestions.getValue(meds.getValue("Cetirizin"))
        assertEquals(Triple("2026-07-24", 2, 10.0), Triple(cetirizin.startDate, cetirizin.timesPerDay, cetirizin.dose))
        assertNull(cetirizin.endDate, "intakes until the last day with data: still ongoing")
        val cromo = suggestions.getValue(meds.getValue("Cromoglicinsaeure"))
        assertEquals(Triple("2026-09-22", 4, 200.0), Triple(cromo.startDate, cromo.timesPerDay, cromo.dose))
        assertEquals(60, cromo.intakeDays)

        services.schedules.create(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4))
        assertFalse(meds.getValue("Cromoglicinsaeure") in byMedication(services.scheduleSuggestions.list()))
    }

    @Test
    fun `adherence compares planned with logged intakes and skips days without entries`() = withServices { services, _ ->
        val meds = fixture(services)
        val cromo = meds.getValue("Cromoglicinsaeure")
        val phase = services.schedules.create(ScheduleInput(cromo, "2026-09-22", null, 200.0, 4))
        services.db.write { conn ->
            val two = conn.query(
                "SELECT id FROM medication_entries WHERE medicationDefId = ? AND date = '2026-10-01' ORDER BY timestamp LIMIT 2", cromo,
            ) { it.string(1) }
            two.forEach { services.store.tombstone(conn, Tables.medicationEntries, it, "test") }
        }
        val adherence = services.analysis.therapy().adherence.single { it.scheduleId == phase.id }
        // 22.09.–20.11. logged (60 days), 21.–30.11. without any entry (the test clock stands on 30.11.).
        assertEquals(60, adherence.loggedDays)
        assertEquals(10, adherence.unloggedDays)
        assertEquals(240, adherence.planned)
        assertEquals(238, adherence.taken)
        assertEquals(0, adherence.extra)
        assertTrue(adherence.ratio!! in 0.99..0.995)
        val october1 = adherence.days.single { it.date == "2026-10-01" }
        assertEquals(4 to 2, october1.planned to october1.taken)
        assertFalse(adherence.days.single { it.date == "2026-11-25" }.logged)
        assertEquals((adherence.days.size + 6) / 7, adherence.weeks.size)
        assertEquals(adherence.planned, adherence.weeks.sumOf { it.planned })
    }

    // ---- Changes and analysis blocks ------------------------------------------------------

    @Test
    fun `phases replace the estimated regimen of their medication and set the block boundaries`() = withServices { services, _ ->
        val meds = fixture(services)
        val estimated = load(services)
        val cromoStart = estimated.date(60).toString()
        assertEquals("2026-09-22", cromoStart)
        assertTrue(TherapyChanges.compute(estimated).any { it.estimated && it.kind == ChangeKind.START && it.day == 60 && it.medicationId == meds.getValue("Cromoglicinsaeure") })
        val estimatedBlocks = Blocks.compute(estimated)

        // A phase that mirrors the estimated regimen gives the same blocks.
        val mirror = services.schedules.create(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, 0))
        assertEquals(estimatedBlocks, Blocks.compute(load(services)))
        services.schedules.update(mirror.id, ScheduleInput(mirror.medicationDefId, mirror.startDate, null, 200.0, 4, 14, baseRev = mirror.rev))

        services.schedules.create(ScheduleInput(meds.getValue("Famotidin"), "2026-07-24", "2026-10-14", 20.0, 1))
        services.schedules.create(ScheduleInput(meds.getValue("Famotidin"), "2026-10-15", null, 20.0, 2))
        val data = load(services)
        val changes = TherapyChanges.compute(data)
        val famotidin = changes.filter { it.medicationId == meds.getValue("Famotidin") }
        assertEquals(listOf(ChangeKind.START to 0, ChangeKind.DOSE_CHANGE to 83), famotidin.map { it.kind to it.day })
        assertTrue(famotidin.none { it.estimated })
        assertTrue(changes.any { it.kind == ChangeKind.RAMPED && it.day == 74 }, "cromoglicin ramp-up of 14 days ends on day 74")
        assertTrue(changes.any { it.estimated && it.medicationId == meds.getValue("Cetirizin") }, "medications without phases stay estimated")

        val blocks = Blocks.compute(data)
        val reasons = blocks.associate { it.start to it.reason }
        assertEquals("MEDICATION_START", reasons[60])
        assertEquals("MEDICATION_RAMPED", reasons[74])
        assertEquals("MEDICATION_CHANGE", reasons[83])
        assertEquals(meds.getValue("Famotidin"), blocks.single { it.start == 83 }.refId)
    }

    // ---- Before/after ----------------------------------------------------------------------

    @Test
    fun `the fixture's cromoglicin start has no built-in effect and stays without a clear difference`() {
        for (rampUp in listOf(0, 28)) withServices { services, _ ->
            val meds = fixture(services)
            val phase = services.schedules.create(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, rampUp))
            val change = services.analysis.therapy().change(phase.id)
            assertEquals("2026-08-25" to "2026-09-21", change.beforeFrom to change.beforeTo)
            assertEquals(LocalDate.parse("2026-09-22").plusDays(rampUp.toLong()).toString(), change.afterFrom)
            for (effect in listOf(change.reactions, change.burden)) {
                assertEquals("NO_CLEAR_DIFFERENCE", effect.category, "R=$rampUp ${effect.metric}")
                assertTrue(effect.low!! < 0 && effect.high!! > 0)
            }
            // The weeks before the start happen to be the fixture's worst: an improvement is expected anyway.
            assertTrue(change.burden.beforeAboveUsual)
            assertEquals(28, change.beforeDays)
            assertTrue(change.weeks.any { it.segment == "BEFORE" } && change.weeks.any { it.segment == "AFTER" })
        }
    }

    @Test
    fun `a planted effect after the start is detected`() = withServices { services, _ ->
        val meds = fixture(services)
        services.db.write { conn ->
            val tags = conn.query(
                """
                SELECT t.id FROM day_tags t JOIN tags g ON g.id = t.tagId
                WHERE g.category = 'SYMPTOM' AND t.date >= '2026-09-22' AND t.deleted = 0
                """.trimIndent(),
            ) { it.string(1) }
            tags.filter { Math.floorMod(it.hashCode(), 5) != 0 }.forEach { services.store.tombstone(conn, Tables.dayTags, it, "test") }
        }
        val phase = services.schedules.create(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, 0))
        val change = services.analysis.therapy().change(phase.id)
        assertEquals("LOWER", change.reactions.category)
        assertTrue(change.reactions.high!! < 0)
        assertEquals("LOWER", change.burden.category)
        assertTrue(change.reactions.after!! < change.reactions.before!! / 2)
    }

    @Test
    fun `the energy is compared on every day that has a value`() = withServices { services, _ ->
        val meds = fixture(services)
        val start = LocalDate.parse("2026-09-22")
        fun energy(day: Long, value: Int?) {
            services.entries.patchDailyLog(start.plusDays(day).toString(), buildJsonObject { put("energyLevel", JsonPrimitive(value)) })
        }
        // −1 and −2 in turn before; 0, 1, 2 afterwards, with nothing else entered in the last weeks.
        for (day in -28L..-1L) energy(day, if (day % 2 == 0L) -1 else -2)
        for (day in 0L..27L) energy(day, (day % 3).toInt())
        services.db.write { conn ->
            conn.query("SELECT id FROM meal_entries WHERE date >= '2026-10-06' AND deleted = 0") { it.string(1) }.forEach { services.store.tombstone(conn, Tables.mealEntries, it, "test") }
        }
        val phase = services.schedules.create(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, 0))
        val change = services.analysis.therapy().change(phase.id)
        val effect = change.energy!!
        assertEquals("ENERGY" to "HIGHER", effect.metric to effect.category)
        assertEquals(-1.5 to 0.96, effect.before to effect.after)
        assertTrue(effect.low!! > 0)
        assertEquals(28 to 28, change.energyDaysBefore to change.energyDaysAfter)
        assertEquals("TOO_LITTLE_DATA", change.reactions.category, "the other two need days with meals")
        assertTrue(change.weeks.filter { it.segment == "AFTER" }.all { it.energy != null && it.energy!! > 0 })

        // Before, a quarter of the days is missing, and those were better ones: then a difference says nothing.
        for (day in -28L..-1L) if (day % 4 == 0L) energy(day, null)
        val selective = services.analysis.therapy().change(phase.id)
        assertEquals("NOT_COMPARABLE", selective.energy!!.category)
        assertNull(selective.energy!!.low)
        assertEquals(-1.67, selective.energy!!.before)
        assertTrue(selective.confounders.any { it.kind == "ENERGY_COVERAGE" })
        assertEquals(21, selective.energyDaysBefore)
    }

    @Test
    fun `answered evenings count as routine, but not in a comparison with the time before them`() = withServices { services, _ ->
        val meds = fixture(services)
        val phase = services.schedules.create(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, 0))
        // From the change on nothing but the evening answer, with more complaints on some days.
        services.db.write { conn ->
            for (spec in listOf(Tables.mealEntries, Tables.dayTags)) {
                conn.query("SELECT id FROM ${spec.name} WHERE date >= '2026-09-22' AND deleted = 0") { it.string(1) }.forEach { services.store.tombstone(conn, spec, it, "test") }
            }
        }
        for (day in 0L..27L) services.evenings.answer(LocalDate.parse("2026-09-22").plusDays(day).toString(), EveningInput(0, 0, if (day % 7 == 0L) 1 else 0))
        val change = services.analysis.therapy().change(phase.id)
        assertEquals(28, change.afterDays)
        assertEquals(4 * 30 / 28.0, change.reactions.after!!, 0.05, "each day with more complaints counts as one")
        for (effect in listOf(change.reactions, change.burden)) {
            assertEquals("NOT_COMPARABLE", effect.category, effect.metric)
            assertNull(effect.low)
        }
        assertEquals(1, change.confounders.count { it.kind == "EVENING_COVERAGE" })

        // With answers all the way back it is a comparison like any other.
        for (day in -28L..-1L) services.evenings.answer(LocalDate.parse("2026-09-22").plusDays(day).toString(), EveningInput(0, 0, 0))
        val fair = services.analysis.therapy().change(phase.id)
        assertTrue(fair.confounders.none { it.kind == "EVENING_COVERAGE" })
        assertEquals("LOWER", fair.reactions.category)

        // Answered less and less afterwards, it is not: the evenings that are missing are quiet ones.
        services.db.write { conn ->
            for (day in 8L..27L) if (day % 7 in 3L..4L) services.store.tombstone(conn, Tables.dailyLogs, Ids.dailyLogId(LocalDate.parse("2026-09-22").plusDays(day).toString()), "test")
        }
        val fading = services.analysis.therapy().change(phase.id)
        assertEquals("NOT_COMPARABLE" to "NOT_COMPARABLE", fading.reactions.category to fading.burden.category)
    }

    /** About as many bad days as before, but nobody writes down any more what they are like. */
    @Test
    fun `a burden that is mostly guessed gets no verdict`() = withServices { services, _ ->
        val medication = services.entries.createMedicationDef(MedicationDefInput("Mittel")).id
        val start = LocalDate.parse("2026-09-21")
        for (d in 0L until 70L) {
            val date = start.plusDays(d).toString()
            val bad = d % 3 == 0L
            services.evenings.answer(date, EveningInput(0, 0, if (bad) 1 else 0))
            if (bad && d < 35) services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, "15:00"), symptomDefId = Ids.symptomId("flush"), severity = 3))
        }
        val phase = services.schedules.create(ScheduleInput(medication, start.plusDays(35).toString(), null, 10.0, 1, 0))
        val change = services.analysis.therapy().change(phase.id)
        assertEquals("NO_CLEAR_DIFFERENCE", change.reactions.category)
        assertEquals("NOT_COMPARABLE", change.burden.category)
        assertEquals(0.96 to 0.64, change.burden.before to change.burden.after, "a guess, but no zero")
        assertEquals(0.32, change.confounders.single { it.kind == "BURDEN_GUESSED" }.value)
        assertEquals(0.67, change.weeks.filter { it.segment == "AFTER" }.mapNotNull { it.burden }.average(), 0.1)
        val report = services.reports.doctor(start.plusDays(35).toString(), start.plusDays(69).toString()).summary
        assertEquals(0.7, report.avgBurden!!, 0.05)
    }

    /** Which evenings have no answer may depend on how they were, even if as many are missing on both sides. */
    @Test
    fun `a comparison needs most of the days on both sides, and about as many`() = withServices { services, _ ->
        val medication = services.entries.createMedicationDef(MedicationDefInput("Mittel")).id
        val rice = services.entries.createFood(FoodInput("Reis")).id
        val start = LocalDate.parse("2026-09-21")
        fun answer(which: (Long) -> Boolean) = (0L until 70L).filter(which).forEach { d ->
            services.evenings.answer(start.plusDays(d).toString(), EveningInput(0, 0, if (d % 3 == 0L) 1 else 0))
        }
        answer { it % 7 < 4 }
        val phase = services.schedules.create(ScheduleInput(medication, start.plusDays(35).toString(), null, 10.0, 1, 0))
        fun categories() = services.analysis.therapy().change(phase.id).let { it.reactions.category to it.burden.category }
        assertEquals("NOT_COMPARABLE" to "NOT_COMPARABLE", categories(), "four evenings of seven, before and after")
        answer { it % 7 == 4L }
        assertEquals("NO_CLEAR_DIFFERENCE" to "NO_CLEAR_DIFFERENCE", categories(), "five of seven")
        // Afterwards the other two days of the week are written down as well, with the energy and what was eaten.
        for (d in (35L until 70L).filter { it % 7 > 4 }) {
            val date = start.plusDays(d).toString()
            services.entries.patchDailyLog(date, buildJsonObject { put("energyLevel", JsonPrimitive(0)) })
            for (time in listOf("12:30", "19:00")) services.entries.createMeal(MealInput(date, at(date, time), foodIds = listOf(rice)))
        }
        assertEquals("NOT_COMPARABLE" to "NOT_COMPARABLE", categories(), "all days after, five of seven before")
    }

    @Test
    fun `weeks with other evenings do not tell whether the weeks before were worse than usual`() = withServices { services, _ ->
        val medication = services.entries.createMedicationDef(MedicationDefInput("Mittel")).id
        val rice = services.entries.createFood(FoodInput("Reis")).id
        val start = LocalDate.parse("2026-06-01")
        // Every third day is bad, all the time. Quiet days are written down only as long as the evenings are answered.
        for (d in 0L until 175L) {
            val date = start.plusDays(d).toString()
            val bad = d % 3 == 0L
            val answered = d < 84
            if (answered) services.evenings.answer(date, EveningInput(0, 0, 0))
            if (!bad && !answered && d % 4 != 1L) continue
            for (time in listOf("12:30", "19:00")) services.entries.createMeal(MealInput(date, at(date, time), foodIds = listOf(rice)))
            if (!answered) services.entries.patchDailyLog(date, buildJsonObject { put("energyLevel", JsonPrimitive(0)) })
            if (bad) services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, "15:00"), symptomDefId = Ids.symptomId("flush"), severity = 2))
        }
        val phase = services.schedules.create(ScheduleInput(medication, start.plusDays(126).toString(), null, 10.0, 1, 0))
        val change = services.analysis.therapy().change(phase.id)
        assertEquals(false to false, change.reactions.beforeAboveUsual to change.burden.beforeAboveUsual)
    }

    @Test
    fun `a running window, too little history and confounders are reported`() = withServices { services, _ ->
        val meds = fixture(services)
        val cromo = meds.getValue("Cromoglicinsaeure")
        // Recorded weeks after the intakes started: the before window already has them.
        val late = services.schedules.create(ScheduleInput(cromo, "2026-10-20", null, 200.0, 4, 0))
        services.schedules.create(ScheduleInput(meds.getValue("Famotidin"), "2026-10-27", null, 40.0, 1))
        val birne = services.entries.catalog().foods.single { it.name == "Birne" }.id
        val (mealId, mealDate) = services.db.read { conn ->
            conn.query(
                """
                SELECT m.id, m.date FROM meal_entries m JOIN meal_food_cross_ref x ON x.mealEntryId = m.id
                WHERE x.foodItemId = ? AND m.date BETWEEN '2026-11-01' AND '2026-11-15' ORDER BY m.timestamp
                """.trimIndent(),
                birne,
            ) { it.string(1) to it.string(2) }.first()
        }
        services.challenges.create(ChallengeInput(birne, mealDate, "DONE", 72, listOf(ChallengeStepDto(0, "1 Stück", mealId)), "TOLERATED"))

        val report = services.analysis.therapy()
        val change = report.change(late.id)
        val kinds = change.confounders.map { it.kind }.toSet()
        assertTrue("TAKEN_BEFORE" in kinds, kinds.toString())
        assertTrue(change.confounders.any { it.kind == "OTHER_CHANGE" && it.refId == meds.getValue("Famotidin") })
        assertTrue("CHALLENGE" in kinds)

        val running = services.schedules.create(ScheduleInput(meds.getValue("Ketotifen"), "2026-11-10", null, 1.0, 2))
        val tooEarly = services.schedules.create(ScheduleInput(meds.getValue("Vitamin C"), "2026-07-30", "2026-08-30", 500.0, 1))
        val again = services.analysis.therapy()
        assertEquals("RUNNING", again.change(running.id).reactions.category)
        assertEquals("TOO_LITTLE_DATA", again.change(tooEarly.id).reactions.category)
        assertNotNull(again.change(tooEarly.id, "STOP"))
        assertEquals(28, again.windowDays)
    }

    // ---- Calibration of the decision rule ---------------------------------------------------

    @Test
    fun `before-after ranges keep false alarms at or below 10 percent without an effect`() {
        val random = java.util.Random(4711)
        val before = BeforeAfter.weeksBefore(28, 4, 0)
        val after = BeforeAfter.weeksAfter(28, 4, 55)
        for (phi in listOf(0.0, 0.8)) for (rate in listOf(0.07, 0.45)) {
            var reactionTests = 0
            var reactionAlarms = 0
            var burdenTests = 0
            var burdenAlarms = 0
            repeat(1000) {
                val day = simulate(random, 56, phi, rate)
                val reactions = BeforeAfter.compare(day.counts, day.included, before, after, 30.0, counts = true)
                if (reactions.low != null) {
                    reactionTests++
                    if (reactions.category.decided()) reactionAlarms++
                }
                val burden = BeforeAfter.compare(day.burden, day.included, before, after, 1.0, counts = false)
                if (burden.low != null) {
                    burdenTests++
                    if (burden.category.decided()) burdenAlarms++
                }
            }
            assertTrue(reactionTests >= 200 && burdenTests >= 900, "phi=$phi rate=$rate: $reactionTests/$burdenTests ranges")
            assertTrue(reactionAlarms <= reactionTests / 10, "phi=$phi rate=$rate: reactions $reactionAlarms of $reactionTests")
            assertTrue(burdenAlarms <= burdenTests / 10, "phi=$phi rate=$rate: burden $burdenAlarms of $burdenTests")
        }
    }

    /**
     * The energy depends on how the person felt, and so may whether it was entered at all. [selection] says how much more
     * often good days are missing before the change, [share] how many days were entered then; afterwards all are.
     */
    @Test
    fun `no more than 10 percent of energy comparisons see an effect that is not there, even when good days are missing before`() {
        val random = java.util.Random(815)
        val start = 84
        val before = BeforeAfter.weeksBefore(start, 4, 0)
        val after = BeforeAfter.weeksAfter(start, 4, 111)
        var worstWithoutRule = 0.0
        for (phi in listOf(0.0, 0.8)) for ((selection, share) in listOf(0.0 to 1.0, 1.0 to 0.9, 1.0 to 0.7, 3.0 to 0.85, 3.0 to 0.6)) {
            var tests = 0
            var alarms = 0
            var withoutRule = 0
            repeat(800) {
                val latent = DoubleArray(112)
                var state = random.nextGaussian()
                for (day in latent.indices) {
                    state = phi * state + sqrt(1 - phi * phi) * random.nextGaussian()
                    latent[day] = state
                }
                val energy = DoubleArray(112) { Math.rint(-0.3 + 1.1 * latent[it] + 0.6 * random.nextGaussian()).coerceIn(-3.0, 3.0) }
                val score = DoubleArray(start) { day -> selection * energy[day] + random.nextDouble().let { ln(it / (1 - it)) } }
                val limit = score.sorted()[(share * start).toInt().coerceAtMost(start - 1)]
                val known = BooleanArray(112) { day -> (day >= start || share == 1.0 || score[day] < limit) && random.nextDouble() >= 0.03 }
                val result = BeforeAfter.compare(energy, known, before, after, 1.0, counts = false, history = 0 until 56)
                if (result.low == null) return@repeat
                tests++
                if (!result.category.decided()) return@repeat
                withoutRule++
                if (BeforeAfter.equallyFilled(result.before, result.after)) alarms++
            }
            assertTrue(tests >= 300, "phi=$phi selection=$selection share=$share: only $tests ranges")
            assertTrue(alarms <= tests / 10, "phi=$phi selection=$selection share=$share: $alarms of $tests")
            worstWithoutRule = maxOf(worstWithoutRule, withoutRule.toDouble() / tests)
        }
        assertTrue(worstWithoutRule > 0.3, "without the rule it would be ${worstWithoutRule}: is it still needed?")
    }

    @Test
    fun `before-after on shuffled fixture days rarely shows a difference`() = withServices { services, _ ->
        fixture(services)
        val data = load(services)
        val reactions = DoubleArray(data.days)
        data.reactions(ReactionSource.entries.toSet(), 2).forEach { reactions[data.dayOf(it.start)] += 1.0 }
        for (day in 0 until data.days) if (reactions[day] == 0.0 && data.untimedSymptomDays[day]) reactions[day] = 1.0
        val burden = DoubleArray(data.days) { data.burden[it]?.toDouble() ?: 0.0 }
        val routine = data.routineDays()
        val before = BeforeAfter.weeksBefore(60, 4, 0)
        val after = BeforeAfter.weeksAfter(60, 4, data.days - 1)
        var tests = 0
        var alarms = 0
        repeat(500) { seed ->
            val order = (0 until data.days).shuffled(kotlin.random.Random(seed))
            val included = BooleanArray(data.days) { routine[order[it]] }
            for ((values, scale, counts) in listOf(Triple(reactions, 30.0, true), Triple(burden, 1.0, false))) {
                val result = BeforeAfter.compare(DoubleArray(data.days) { values[order[it]] }, included, before, after, scale, counts)
                if (result.low == null) continue
                tests++
                if (result.category.decided()) alarms++
            }
        }
        assertTrue(tests >= 900)
        assertTrue(alarms <= tests / 10, "false alarms in $alarms of $tests shuffled comparisons")
    }

    @Test
    fun `the regression flag catches most false improvements after the worst month`() {
        val random = java.util.Random(2026)
        var falseImprovements = 0
        var flagged = 0
        repeat(1000) {
            val day = simulate(random, 200, 0.8, 0.45)
            // The therapy starts right after the worst four weeks – a common real-world pattern.
            val start = (112..172).maxBy { end -> (end - 28 until end).sumOf { if (day.included[it]) day.burden[it] else 0.0 } }
            val before = BeforeAfter.weeksBefore(start, 4, 0)
            val result = BeforeAfter.compare(day.burden, day.included, before, BeforeAfter.weeksAfter(start, 4, 199), 1.0, counts = false)
            if (result.category != EffectCategory.LOWER) return@repeat
            falseImprovements++
            if (BeforeAfter.aboveUsual(day.burden, day.included, before.first().first, result.before.rate, 1.0)) flagged++
        }
        assertTrue(falseImprovements >= 30, "only $falseImprovements false improvements")
        assertTrue(flagged >= falseImprovements * 0.7, "flag fired in $flagged of $falseImprovements false improvements")
    }

    private fun EffectCategory.decided() = this == EffectCategory.LOWER || this == EffectCategory.HIGHER

    private class SimulatedDays(val counts: DoubleArray, val burden: DoubleArray, val included: BooleanArray)

    /** Days without any effect: a latent AR(1) flare process drives overdispersed reaction counts and the burden. */
    private fun simulate(random: java.util.Random, days: Int, phi: Double, rate: Double): SimulatedDays {
        val counts = DoubleArray(days)
        val burden = DoubleArray(days)
        val included = BooleanArray(days)
        var latent = random.nextGaussian()
        for (day in 0 until days) {
            latent = phi * latent + sqrt(1 - phi * phi) * random.nextGaussian()
            counts[day] = poisson(random, rate * exp(0.6 * latent - 0.18)).toDouble()
            burden[day] = max(0.0, 1.0 + 0.8 * latent + 0.5 * random.nextGaussian())
            included[day] = random.nextDouble() >= 0.1
        }
        return SimulatedDays(counts, burden, included)
    }

    private fun poisson(random: java.util.Random, lambda: Double): Int {
        val limit = exp(-lambda)
        var k = 0
        var product = random.nextDouble()
        while (product > limit) {
            k++
            product *= random.nextDouble()
        }
        return k
    }

    // ---- HTTP ------------------------------------------------------------------------------

    @Test
    fun `therapy phases over http`() = apiTest { client, services ->
        val meds = fixture(services)
        val created = client.post("/api/medication-schedules") {
            contentType(ContentType.Application.Json)
            setBody(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, 28))
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val phase = created.body<ScheduleDto>()
        assertEquals(listOf(phase.id), client.get("/api/medication-schedules").body<List<ScheduleDto>>().map { it.id })
        val stale = client.put("/api/medication-schedules/${phase.id}") {
            contentType(ContentType.Application.Json)
            setBody(ScheduleInput(phase.medicationDefId, phase.startDate, null, 100.0, 4, 28, baseRev = phase.rev - 1))
        }
        assertEquals(HttpStatusCode.Conflict, stale.status)
        val changed = client.post("/api/medication-schedules/${phase.id}/change") {
            contentType(ContentType.Application.Json)
            setBody(ScheduleChangeInput("2026-10-20", 200.0, 2, baseRev = phase.rev))
        }
        assertEquals(HttpStatusCode.Created, changed.status)
        assertEquals(2, client.get("/api/medication-schedules/suggestions").body<List<ScheduleSuggestionDto>>().size)
        val report = client.get("/api/analysis/medications").body<TherapyReportDto>()
        assertEquals(setOf("START", "DOSE_CHANGE"), report.changes.map { it.kind }.toSet())
        assertEquals(2, report.adherence.size)
        val next = changed.body<ScheduleDto>()
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/medication-schedules/${next.id}?baseRev=${next.rev}").status)
        assertEquals(1, client.get("/api/medication-schedules").body<List<ScheduleDto>>().size)
    }
}
