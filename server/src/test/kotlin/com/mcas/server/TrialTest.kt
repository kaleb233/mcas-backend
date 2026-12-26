package com.mcas.server

import com.mcas.core.Ids
import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.EveningInput
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.TagInput
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import com.mcas.core.service.WriteContext
import com.mcas.core.store.Tables
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Trials (ADR 0025): the service on a real database. How the comparison decides is tested in core. */
class TrialTest {
    @Test
    fun `a food counts as eaten on every day unless the person says otherwise`() = trials {
        val trial = services.trials.create(food())
        assertEquals("FOOD" to "1 Portion", trial.kind to trial.amount)
        val again = food(id = trial.id).copy(start = null, beginsAt = trial.beginsAt)
        assertEquals(trial, WriteContext.within(WriteContext("device:x", pushed = true)) { services.trials.create(again) }, "stored with the same id")
        val today = on(3).single()
        assertEquals(listOf(1, 3, 5), listOf(today.number, today.day, today.days))
        assertEquals(listOf<Any?>(true, at(3, "08:00"), false), listOf(today.done, today.timestamp, today.logged))
        assertEquals(emptyList<Any>(), on(6))

        val without = services.trials.setDay(trial.id, "${day(3)}", TrialDayInput(done = false, baseRev = trial.rev))
        assertEquals(listOf("${day(3)}"), without.skippedDates)
        assertEquals(without, services.trials.setDay(trial.id, "${day(3)}", TrialDayInput(done = false, baseRev = trial.rev)), "said twice")
        assertEquals(listOf(false, null, false), on(3).single().let { listOf(it.done, it.timestamp, it.logged) })
        assertApiError(409, "stale") { services.trials.setDay(trial.id, "${day(4)}", TrialDayInput(done = false, baseRev = trial.rev)) }
        assertApiError(400, "validation") { services.trials.setDay(trial.id, "${day(6)}", TrialDayInput(done = false, baseRev = without.rev)) }
        assertEquals(emptyList<String>(), services.trials.setDay(trial.id, "${day(3)}", TrialDayInput(done = true, baseRev = without.rev)).skippedDates)

        // Written down as a meal it is not eaten twice.
        services.entries.createMeal(MealInput("${day(2)}", at(2, "08:10"), foodIds = listOf(oats)))
        assertEquals(listOf(true, null, true), on(2).single().let { listOf(it.done, it.timestamp, it.logged) })
        goTo(4)
        val timeline = services.days.timeline(at(1, "00:00"), at(5, "00:00")).trials
        assertEquals(listOf(1, 2, 3), timeline.map { it.day }, "what is still to come does not belong into the past, not even this morning")
    }

    @Test
    fun `it says what belongs to which kind, and only one runs at a time`() = trials {
        val wrong = listOf(
            food().copy(foodItemId = null), food().copy(medicationDefId = famotidine), food().copy(kind = "HABIT"), food().copy(endDate = "${day(0)}"), food(to = 91),
            food().copy(verdict = "BETTER"), food().copy(dose = 1.0), TrialInput("HABIT", title = "  ", startDate = "${day(1)}", endDate = "${day(2)}"),
            TrialInput("HABIT", title = "Spazieren", time = "18:00", startDate = "${day(1)}", endDate = "${day(2)}"), food().copy(time = "8 Uhr"),
        )
        for (input in wrong) assertApiError(400, "validation") { services.trials.create(input) }
        val first = services.trials.create(food())
        assertApiError(409, "trial_overlap") { services.trials.create(TrialInput("HABIT", title = "Spazieren", startDate = "${day(5)}", endDate = "${day(9)}", start = TrialStartInput())) }
        assertEquals(first, services.trials.check("HABIT", null, null, "Spazieren", null, "${day(5)}", "${day(9)}").overlaps)
        val walk = services.trials.create(TrialInput("HABIT", title = " Spazieren ", startDate = "${day(12)}", endDate = "${day(14)}", start = TrialStartInput()))
        assertEquals("Spazieren", walk.title)
        fun input(title: String) = TrialInput("HABIT", title = title, startDate = walk.startDate, endDate = walk.endDate, baseRev = walk.rev)
        assertApiError(400, "validation") { services.trials.update(walk.id, input("Spazieren").copy(kind = "FOOD", title = null, foodItemId = oats)) }
        assertEquals("Spaziergang", services.trials.update(walk.id, input("Spaziergang")).title)
        services.trials.update(walk.id, input("Spazieren").copy(baseRev = services.trials.list().first().trials.single().rev))
        val check = services.trials.check("HABIT", null, null, "spazieren", null, "${day(20)}", "${day(22)}")
        assertEquals(listOf(1, 5, null, false), listOf(check.trials, check.freeDays, check.overlaps, check.safety.required))
        assertNull(services.trials.check("FOOD", oats, null, null, null, "${day(31)}", "${day(33)}").freeDays, "long enough ago")
    }

    @Test
    fun `days during a trial are compared with those around it`() = trials {
        answer(-90, 0)
        val trial = services.trials.create(food())
        assertEquals("RUNNING" to (1 to 5), services.trials.list().single().let { it.state to (it.day to it.days) })
        answer(1, 6, worse = true)
        goTo(7)
        val waiting = services.trials.list().single()
        assertEquals(listOf("WAITING", 0, 14, "${day(22)}"), listOf(waiting.state, waiting.day, waiting.days, waiting.resultOn))
        answer(7, 21)
        goTo(12)
        assertEquals(4 to 14, services.trials.list().single().let { it.day to it.days })
        goTo(22)
        val group = services.trials.list().single()
        assertEquals("OVER" to "WORSE", group.state to group.result.outcome)
        assertNull(group.resultOn)
        assertEquals(listOf("ENERGY", "THIRST", "NIGHT", "COMPLAINTS"), group.result.signs)
        val part = services.trials.report(trial.id).parts.single()
        assertEquals(14 + 5 + 1 + 1 + 14, part.days.size)
        assertEquals(listOf("BEFORE", "TRIAL", "NEXT", "LEFT_OUT", "AFTER"), part.days.map { it.part }.distinct())
        val energy = part.numbers.first { it.sign == "ENERGY" }
        assertEquals(6 to -2.0, energy.trial.days to energy.trial.mean)
        assertEquals(6 to 28, part.numbers.first { it.sign == "THIRST" }.let { it.trial.more to it.around.days })

        // Tried once more, both count together; the verdict is the person's.
        val again = services.trials.create(food(24, 26))
        assertEquals(listOf("RUNNING", 2), services.trials.list().single().let { listOf(it.state, it.trials.size) }.let { listOf("RUNNING", it[1]) })
        assertEquals(2, on(25).single().number)
        assertApiError(400, "validation") { services.trials.setVerdict(again.id, TrialVerdictInput("NOT_TOLERATED", again.rev)) }
        val judged = services.trials.setVerdict(trial.id, TrialVerdictInput("NOT_TOLERATED", trial.rev))
        assertEquals("NOT_TOLERATED", services.trials.list().single().verdict)
        assertEquals(judged, services.trials.setVerdict(trial.id, TrialVerdictInput("NOT_TOLERATED", trial.rev)), "a repeated call")
        assertApiError(400, "validation") { services.trials.setVerdict(trial.id, TrialVerdictInput("BETTER", judged.rev)) }
        val food = services.entries.catalog().foods.first { it.id == oats }
        assertEquals("UNKNOWN", food.tolerance, "a verdict changes nothing by itself")
        assertApiError(409, "no_verdict") { services.trials.applyVerdict(again.id, ApplyVerdictInput(food.rev)) }
        val applied = services.trials.applyVerdict(trial.id, ApplyVerdictInput(food.rev))
        assertEquals("AVOID", applied.tolerance)
        assertEquals(applied, services.trials.applyVerdict(trial.id, ApplyVerdictInput(food.rev)), "a repeated call")
        assertApiError(409, "in_use") { services.entries.delete(Tables.foodItems, oats, services.entries.catalog().foods.first { it.id == oats }.rev) }
    }

    @Test
    fun `another dose for a while beside the plan`() = trials {
        regularly()
        val plan = services.schedules.list()
        val trial = services.trials.create(dose(2, 4))
        assertEquals(listOf(listOf(20.0, 20.0), listOf(40.0, 40.0), listOf(40.0, 40.0), listOf(20.0, 20.0)), listOf(1, 2, 4, 5).map { taken(it) })
        assertApiError(409, "trial_overlap") { services.trials.create(dose(3, 5, 10.0)) }

        // Without it on one day: the usual dose was taken, and the day does not count.
        val without = services.trials.setDay(trial.id, "${day(3)}", TrialDayInput(false, trial.rev))
        assertEquals(listOf<Double?>(20.0, 20.0), taken(3))
        assertFalse(done(3))
        val with = services.trials.setDay(trial.id, "${day(3)}", TrialDayInput(true, without.rev))
        assertEquals(listOf<Double?>(40.0, 40.0), taken(3))

        goTo(3, "21:00")
        val ended = services.trials.end(trial.id, TrialEndInput("${day(3)}", with.rev))
        assertEquals("${day(3)}", ended.endDate)
        assertEquals(ended, services.trials.end(trial.id, TrialEndInput("${day(3)}", with.rev)), "a repeated call")
        assertEquals(listOf(listOf(40.0, 40.0), listOf(20.0, 20.0)), listOf(3, 4).map { taken(it) })
        assertApiError(400, "validation") { services.trials.end(trial.id, TrialEndInput("${day(1)}", ended.rev)) }
        assertEquals(plan, services.schedules.list(), "the plan is the person's")
    }

    @Test
    fun `one right after the other leaves the plan as it was, called off or not`() = trials {
        regularly()
        services.trials.create(dose(2, 4))
        val without = services.trials.create(omit(5, 7))
        assertEquals(listOf(emptyList(), listOf(20.0, 20.0)), listOf(5, 8).map { taken(it) })
        services.trials.delete(without.id, without.rev)
        assertEquals(listOf(listOf(40.0, 40.0), listOf(20.0, 20.0)), listOf(4, 5).map { taken(it) })
        val less = services.trials.create(dose(5, 7, 10.0))
        services.trials.setDay(less.id, "${day(6)}", TrialDayInput(false, less.rev))
        assertEquals(listOf(listOf(10.0, 10.0), listOf(20.0, 20.0)), listOf(5, 6).map { taken(it) }, "as usual, not as in the trial before")
    }

    @Test
    fun `without a medication for a while, and what the journal knows about it`() = trials {
        regularly()
        val trial = services.trials.create(omit(2, 6))
        assertEquals(listOf(2, 0, 0, 2), listOf(1, 2, 6, 7).map { taken(it).size })
        goTo(5)
        // Taken all the same: that day is none without it, whoever says so.
        services.entries.createMedicationEntry(MedicationEntryInput("${day(3)}", at(3, "09:00"), famotidine, 20.0))
        services.trials.setDay(trial.id, "${day(4)}", TrialDayInput(false, trial.rev))
        assertEquals(listOf(true, false, false, true), listOf(2, 3, 4, 5).map { done(it) })
        assertEquals(listOf<Double?>(20.0, 20.0), taken(4), "and it is among the intakes")
    }

    @Test
    fun `started during the day, what was due before is as it always was`() = trials {
        regularly()
        goTo(1, "12:00")
        val more = services.trials.create(dose(1, 3))
        assertEquals(listOf(listOf(20.0, 40.0), listOf(40.0, 40.0)), listOf(1, 2).map { taken(it) })
        assertTrue(done(1), "the evening of it")
        // As usual today, and then not after all: the morning has nothing to do with it.
        val usual = services.trials.setDay(more.id, "${day(1)}", TrialDayInput(false, more.rev))
        assertEquals(listOf<Double?>(20.0, 20.0), taken(1))
        val again = services.trials.setDay(more.id, "${day(1)}", TrialDayInput(true, usual.rev))
        assertEquals(listOf<Double?>(20.0, 40.0), taken(1))
        services.trials.delete(more.id, again.rev)
        assertEquals(listOf<Double?>(20.0, 20.0), taken(1))

        // At other times: what was due since the morning is over, the rest follows the trial.
        goTo(5, "12:00")
        val trial = services.trials.create(dose(5, 6).copy(times = listOf("07:00", "21:00")))
        assertEquals(listOf("07:00", "21:00"), trial.times)
        assertEquals(listOf(listOf(20.0, 40.0), listOf(40.0, 40.0), listOf(20.0, 20.0)), listOf(5, 6, 7).map { taken(it) })
        services.trials.delete(trial.id, trial.rev)

        // Without it from noon on: the first day it was still taken.
        goTo(10, "12:00")
        services.trials.create(omit(10, 12))
        assertEquals(listOf(listOf(20.0), emptyList(), emptyList(), listOf(20.0, 20.0)), listOf(10, 11, 12, 13).map { taken(it) })
        assertEquals(listOf(false, true, true), listOf(10, 11, 12).map { done(it) })

        // Something new for eight in the morning, started at night: today nothing of it was taken.
        goTo(20, "21:00")
        val other = services.entries.createMedicationDef(MedicationDefInput("Ketotifen", "mg")).id
        services.trials.create(new(20, 22, 1.0, listOf("08:00")).copy(medicationDefId = other))
        assertEquals(listOf(false, true), listOf(20, 21).map { done(it) })
    }

    @Test
    fun `a trial that was some days ago can be written down, corrected and taken back`() = trials {
        goTo(20)
        val trial = services.trials.create(new(3, 5))
        assertEquals(listOf(0, 1, 1, 0), listOf(2, 3, 5, 6).map { taken(it).size })
        // The person says it was a day longer, and that they left it out once.
        val longer = services.trials.update(
            trial.id, TrialInput("MEDICATION", medicationDefId = famotidine, dose = 10.0, startDate = trial.startDate, endDate = "${day(6)}", baseRev = trial.rev),
        )
        assertEquals(listOf("22:00") to 1, longer.times to longer.everyDays)
        services.schedules.note(IntakeExceptionInput(famotidine, "${day(4)}", "22:00", taken = false, baseRev = 0))
        assertEquals(listOf(true, false, true), listOf(3, 4, 6).map { done(it) })
        // It never was: nothing of it is left, and the same can be written down once more.
        services.trials.delete(trial.id, longer.rev)
        assertEquals(emptyList<Double?>(), taken(4))
        services.trials.create(new(3, 5))
        assertEquals(listOf<Double?>(10.0), taken(4), "nobody has said anything about this one")

        regularlyFrom(10)
        services.trials.create(dose(12, 13))
        assertEquals(listOf(listOf(20.0, 20.0), listOf(40.0, 40.0), listOf(20.0, 20.0)), listOf(11, 12, 14).map { taken(it) })
        assertEquals(listOf(2, 1), services.trials.list().map { it.trials.size }.let { listOf(it.size, it.first()) })
    }

    @Test
    fun `a new medication counts by itself and only as long as the trial lasts`() = trials {
        assertApiError(400, "validation") { services.trials.create(new(times = emptyList())) }
        assertApiError(400, "validation") { services.trials.create(food().copy(times = listOf("08:00"))) }
        assertApiError(400, "validation") { services.trials.create(dose().copy(everyDays = 2)) }
        val trial = services.trials.create(new().copy(everyDays = 3))
        assertEquals(listOf(1, 0, 0, 1, 1, 0), listOf(1, 2, 3, 4, 13, 16).map { taken(it).size })
        assertEquals(emptyList<Any>(), services.schedules.list())
        val intake = services.days.detail("${day(4)}").standing.single()
        assertEquals(trial.id to trial.id, intake.scheduleId to intake.trialId)
        // Between two intakes it still is a day of the trial; left out, it is none until the next one.
        goTo(8)
        services.schedules.note(IntakeExceptionInput(famotidine, "${day(4)}", "22:00", taken = false, baseRev = 0))
        assertEquals(listOf(true, true, false, false, true), listOf(1, 2, 4, 5, 7).map { done(it) })
        // The person goes on taking it afterwards: that is their plan, and none for something new.
        regularlyFrom(15)
        assertEquals(listOf(1, 2), listOf(13, 15).map { taken(it).size })
        assertApiError(409, "trial_plan") { services.trials.create(new(from = 30, to = 32)) }
        assertApiError(409, "trial_plan") { services.trials.update(trial.id, new(1, 16).copy(baseRev = trial.rev, everyDays = 3)) }
    }

    @Test
    fun `what is off or paused is no regular medication, and stays what it is`() = trials {
        val phase = regularly()
        services.schedules.stop(famotidine, ScheduleStopInput(phase.rev))
        val paused = services.schedules.list()
        assertApiError(409, "trial_plan") { services.trials.create(dose(1, 3)) }
        assertApiError(409, "trial_plan") { services.trials.create(omit(2, 3)) }
        val trial = services.trials.create(new(2, 4, 5.0))
        assertEquals(listOf<Double?>(5.0), taken(3))
        services.trials.end(trial.id, TrialEndInput("${day(2)}", trial.rev))
        assertEquals(paused, services.schedules.list())
        goTo(6)
        val on = services.schedules.resume(famotidine, ScheduleResumeInput(paused.maxOf { it.rev }))
        assertEquals(20.0 to listOf("08:00", "20:00"), on.last().dose to on.last().times)
    }

    @Test
    fun `switched off during the trial, the days since are none of it`() = trials {
        val phase = regularly()
        services.trials.create(dose(1, 5))
        goTo(3, "12:00")
        services.schedules.stop(famotidine, ScheduleStopInput(phase.rev))
        goTo(5)
        assertEquals(listOf(true, true, true, false, false), (1..5).map { done(it) }, "the morning of the third was one")
        assertEquals(emptyList<Double?>(), taken(4))
    }

    @Test
    fun `after a severe reaction it needs a doctor to know`() = trials {
        val trial = services.trials.create(food())
        goTo(2, "13:00")
        reaction(2, "12:30")
        val group = group()
        assertTrue(group.safety.required && !group.safety.confirmed)
        assertEquals(listOf("SEVERE_REACTION"), group.safety.reasons.map { it.kind }, "once, whatever tells it")
        assertEquals(1, services.trials.report(trial.id).parts.single().critical.size)
        // Not longer either, and not anew by moving it.
        fun moved(from: Int, to: Int) = food(from, to).copy(baseRev = trial.rev, start = null)
        assertApiError(409, "safety_confirmation_required") { services.trials.update(trial.id, moved(1, 6)) }
        val ended = services.trials.end(trial.id, TrialEndInput("${day(2)}", trial.rev))
        goTo(30)
        assertApiError(409, "safety_confirmation_required") { services.trials.update(trial.id, moved(1, 30).copy(baseRev = ended.rev)) }
        assertApiError(409, "safety_confirmation_required") { services.trials.create(food(30, 32)) }
        assertEquals("${day(3)}", services.trials.update(trial.id, moved(1, 3).copy(baseRev = ended.rev)).endDate, "what was can be put right")
        val confirmed = services.trials.create(food(30, 32, confirmed = true))
        assertEquals(clock.now(), confirmed.safetyConfirmedAt)
        assertTrue(services.trials.list().single().safety.confirmed)
        services.trials.delete(confirmed.id, confirmed.rev)

        // The same for anything else that was tried when it happened, whatever it was.
        val walk = TrialInput("HABIT", title = "Spazieren", startDate = "${day(30)}", endDate = "${day(31)}", start = TrialStartInput())
        services.trials.create(walk)
        goTo(32, "10:00")
        reaction(32, "09:30", grade = 4)
        assertApiError(409, "safety_confirmation_required") { services.trials.create(walk.copy(startDate = "${day(40)}", endDate = "${day(41)}")) }
        assertEquals("TRIAL_REACTION", services.trials.check("HABIT", null, null, "SPAZIEREN", null, "${day(40)}", "${day(41)}").safety.reasons.single().kind)
    }

    @Test
    fun `a severe reaction is about the medication, whatever its dose, and about airways whenever they were entered`() = trials {
        services.trials.create(new(1, 3))
        reaction(2, "12:00", grade = 4)
        goTo(4)
        regularlyFrom(4)
        fun reasons(kind: String) = services.trials.check(kind, null, famotidine, null, 40.0.takeIf { kind == "DOSE" }, "${day(20)}", "${day(21)}").safety.reasons.size
        assertEquals(listOf(1, 0), listOf(reasons("DOSE"), reasons("OMIT")), "leaving it out is something else")
        services.trials.create(omit(5, 6))
        goTo(6)
        val breath = services.entries.catalog().symptoms.first { it.organSystem == "RESPIRATORY" }.id
        val tag = services.entries.createTag(TagInput("Atemnot", "SYMPTOM", symptomDefId = breath)).id
        services.entries.createDayTag(DayTagInput("${day(5)}", tag, at(5, "15:00")))
        services.entries.createDayTag(DayTagInput("${day(6)}", tag, null))
        assertEquals(2, reasons("OMIT"))
    }

    @Test
    fun `one that was planned ahead does not begin after a severe reaction`() = trials {
        val first = services.trials.create(food(1, 5))
        val second = services.trials.create(food(10, 14))
        assertEquals("RUNNING" to first.id, group().let { it.state to it.trialId }, "what goes on now comes first")
        goTo(3, "13:00")
        reaction(3, "12:30")
        assertTrue(group().let { it.state == "RUNNING" && it.safety.required && !it.safety.confirmed })
        assertTrue(done(4), "that one goes on until the person ends it")
        services.trials.end(first.id, TrialEndInput("${day(3)}", first.rev))
        goTo(10, "09:00")
        val held = on(10).single()
        assertEquals(listOf(true, false, null), listOf(held.trial.held, held.done, held.timestamp))
        assertEquals("WAITING" to first.id, group().let { it.state to it.trialId })
        goTo(40)
        assertEquals("HELD" to second.id, group().let { it.state to it.trialId }, "it stays until the person calls it off")
        assertEquals(1, services.trials.report(second.id).parts.size)
        assertEquals(0, services.analysis.foods().foods.count { it.lastEaten == "${day(14)}" })
        services.trials.delete(second.id, held.trial.rev)
        // Said beforehand that a doctor knows, it begins.
        services.trials.create(food(42, 43, confirmed = true))
        goTo(42)
        assertEquals("RUNNING", group().state)

        // A medication goes by the plan as long as it is held.
        regularly()
        services.trials.create(dose(50, 51))
        goTo(51)
        reaction(51, "05:00", grade = 4)
        services.trials.create(TrialInput("DOSE", medicationDefId = famotidine, dose = 40.0, startDate = "${day(55)}", endDate = "${day(56)}", start = TrialStartInput(true)))
        goTo(52)
        reaction(52, "05:00", grade = 4)
        assertEquals(listOf<Double?>(20.0, 20.0), taken(55), "a day after the last one it still was about that dose")
    }

    @Test
    fun `days it gets by a correction are checked like those of a new one`() = trials {
        val trial = services.trials.create(food(1, 3))
        val walk = services.trials.create(TrialInput("HABIT", title = "Spazieren", startDate = "${day(6)}", endDate = "${day(8)}", start = TrialStartInput()))
        fun input(from: Int, to: Int, rev: Long) = TrialInput("HABIT", title = "Spazieren", startDate = "${day(from)}", endDate = "${day(to)}", baseRev = rev)
        assertApiError(409, "trial_overlap") { services.trials.update(walk.id, input(3, 8, walk.rev)) }
        assertApiError(409, "trial_overlap") { services.trials.update(trial.id, food(1, 6).copy(start = null, baseRev = trial.rev)) }
        val moved = services.trials.update(walk.id, input(4, 9, walk.rev))
        assertEquals("${day(4)}" to "${day(9)}", moved.startDate to moved.endDate)
        // Two devices may have put two on the same days: making one shorter is no problem.
        val phone = WriteContext("device:x", pushed = true)
        val both = WriteContext.within(phone) { services.trials.update(walk.id, input(2, 9, moved.rev)) }
        services.trials.update(walk.id, input(3, 9, both.rev))
    }

    @Test
    fun `a verdict is about one trial, and the latest that is over speaks for the thing`() = trials {
        val first = services.trials.create(food(1, 3))
        goTo(5)
        services.trials.setVerdict(first.id, TrialVerdictInput("TOLERATED", first.rev))
        assertEquals("TOLERATED", group().verdict)
        val second = services.trials.create(food(5, 6))
        assertEquals("TOLERATED", group().verdict, "it is not over")
        goTo(7)
        assertNull(group().verdict)
        assertEquals(listOf(null, "TOLERATED"), group().trials.map { it.verdict })
        services.trials.setVerdict(second.id, TrialVerdictInput("UNCLEAR", second.rev))
        assertEquals("UNCLEAR", group().verdict)
        assertEquals("TOO_FEW_DAYS", group().also { goTo(30) }.let { group().result.outcome }, "nobody said anything, and before the first there is nothing")
    }

    @Test
    fun `before a reaction there is only what was eaten until then`() = trials {
        services.trials.create(food().copy(time = "19:00"))
        goTo(2, "20:00")
        fun before(n: Int, time: String) = services.days.timeline(at(n - 1, time), at(n, time)).trials.map { it.day to (it.timestamp != null) }
        assertEquals(emptyList<Any>(), before(1, "10:00"))
        assertEquals(listOf(1 to true), before(2, "10:00"))
        assertEquals(listOf(2 to true), before(2, "19:30"))
    }

    @Test
    fun `the comparison says when it was the same on the other days`() = trials {
        answer(-20, 0)
        services.entries.createMeal(MealInput("${day(-3)}", at(-3, "08:00"), foodIds = listOf(oats)))
        val trial = services.trials.create(food())
        goTo(12)
        services.entries.createMeal(MealInput("${day(9)}", at(9, "08:00"), foodIds = listOf(oats)))
        assertEquals(2, services.trials.report(trial.id).parts.single().alike)
        // Kept after it was tried: named among what changed, and the days after it were like the trial.
        val other = services.entries.createMedicationDef(MedicationDefInput("Ketotifen", "mg")).id
        goTo(20)
        val tried = services.trials.create(new(20, 22, 1.0).copy(medicationDefId = other))
        services.schedules.create(ScheduleInput(other, "${day(23)}", dose = 1.0, times = listOf("22:00"), countsFrom = at(23, "00:00")))
        goTo(30)
        val part = services.trials.report(tried.id).parts.single()
        assertEquals(5 to listOf(other to "${day(23)}"), part.alike to part.others.filter { it.refId == other }.map { it.refId to it.date })
    }

    @Test
    fun `the comparison names what else changed in that time`() = trials {
        val other = services.entries.createMedicationDef(MedicationDefInput("Cetirizin", "mg", 10.0)).id
        services.schedules.create(ScheduleInput(other, "${day(-5)}", "${day(3)}", 10.0, times = listOf("08:00")))
        regularly()
        val trial = services.trials.create(food())
        goTo(8)
        assertEquals(listOf("${day(-5)}", "${day(4)}"), services.trials.report(trial.id).parts.single().others.map { it.date })
    }

    @Test
    fun `a repeated start starts nothing twice`() = trials {
        regularly()
        val second = dose(2, 4).copy(id = Ids.newId())
        val started = services.trials.create(second)
        clock.advance(60_000)
        assertEquals(started, services.trials.create(second))
        // Two devices that each leave out another day: both count.
        val phone = WriteContext("device:x", merge = true)
        val one = services.trials.setDay(second.id!!, "${day(2)}", TrialDayInput(false, started.rev))
        val both: TrialDto = WriteContext.within(phone) { services.trials.setDay(second.id!!, "${day(4)}", TrialDayInput(false, started.rev)) }
        assertEquals(listOf("${day(2)}", "${day(4)}"), both.skippedDates)
        assertTrue(both.rev > one.rev)
    }

    @Test
    fun `where only entries count, nothing is taken by itself in another dose either`() = trials {
        services.schedules.create(ScheduleInput(famotidine, "2026-01-01", endDate = "${day(3)}", dose = 20.0, times = listOf("08:00")))
        services.schedules.create(ScheduleInput(famotidine, "${day(4)}", dose = 20.0, times = listOf("08:00"), countsFrom = at(4, "00:00")))
        services.trials.create(dose(1, 5))
        goTo(5, "12:00")
        assertEquals(listOf(true, true, false), listOf(1, 3, 4).map { on(it).single().byHand })
        assertEquals(listOf(emptyList<Double?>(), listOf(40.0)), listOf(3, 4).map(::taken))
        assertTrue(done(3))
        services.entries.createMedicationEntry(MedicationEntryInput("${day(3)}", at(3, "09:00"), famotidine, 20.0))
        assertFalse(done(3))
    }

    @Test
    fun `the days between two intakes go by the last one that was due`() {
        // Something new once a week, left out the second and the third time.
        trials {
            services.trials.create(new(1, 21, everyDays = 7))
            goTo(25)
            for (n in listOf(8, 15)) services.schedules.note(IntakeExceptionInput(famotidine, "${day(n)}", "22:00", taken = false, baseRev = 0))
            assertEquals((1..7).toList(), (1..21).filter { done(it) })
        }
        // Another dose of something taken every other day, from a day between on.
        trials {
            regularly(listOf("08:00"), everyDays = 2, from = day(0))
            val trial = services.trials.create(dose(1, 6))
            goTo(8)
            assertEquals((2..6).toList(), (1..6).filter { done(it) }, "ahead of the first there is nothing of it")
            services.trials.setDay(trial.id, "${day(4)}", TrialDayInput(false, trial.rev))
            assertEquals(listOf(2, 3, 6), (1..6).filter { done(it) })
        }
        // Without something taken every third day, on the 0th, 3rd, 6th and 9th.
        trials {
            regularly(listOf("08:00"), everyDays = 3, from = day(0))
            val trial = services.trials.create(omit(1, 8))
            goTo(9)
            assertEquals((3..8).toList(), (1..8).filter { done(it) })
            val taken = services.trials.setDay(trial.id, "${day(3)}", TrialDayInput(false, trial.rev))
            assertEquals(listOf(6, 7, 8), (1..8).filter { done(it) })
            services.trials.setDay(trial.id, "${day(3)}", TrialDayInput(true, taken.rev))
            services.entries.createMedicationEntry(MedicationEntryInput("${day(4)}", at(4, "09:00"), famotidine, 20.0))
            assertEquals(listOf(3, 6, 7, 8), (1..8).filter { done(it) }, "taken on a day between it was not without it either")
        }
    }

    @Test
    fun `moved to today it begins now, and started after its times it begins tomorrow`() {
        trials {
            regularly()
            val trial = services.trials.create(dose(5, 8))
            assertNull(trial.beginsAt)
            goTo(3, "14:00")
            val moved = services.trials.update(trial.id, dose(3, 8).copy(baseRev = trial.rev, start = null))
            assertEquals(clock.now(), moved.beginsAt)
            assertEquals(listOf("08:00 20.0", "20:00 40.0"), intakes(3))
            // Another day it is, and the moment has nothing to do with it.
            val later = services.trials.update(trial.id, dose(4, 8).copy(baseRev = moved.rev, start = null))
            assertNull(later.beginsAt)
            assertEquals(listOf(listOf("08:00 20.0", "20:00 20.0"), listOf("08:00 40.0", "20:00 40.0")), listOf(3, 4).map { intakes(it) })
        }
        trials {
            regularly(listOf("20:00"))
            goTo(1, "12:00")
            services.trials.create(dose(1, 3, times = listOf("08:00")))
            assertEquals(listOf(listOf("20:00 20.0"), listOf("08:00 40.0")), listOf(1, 2).map { intakes(it) })
            assertEquals(listOf(false, true), listOf(1, 2).map { done(it) })
        }
    }

    @Test
    fun `switched off and on again during a trial, only what was due meanwhile is missing`() {
        trials {
            val phase = regularly()
            services.trials.create(dose(1, 5, 5.0, times = listOf("10:00")))
            goTo(2, "09:00")
            services.schedules.stop(famotidine, ScheduleStopInput(phase.rev))
            assertEquals(emptyList<String>(), intakes(2))
            goTo(2, "12:00")
            services.schedules.resume(famotidine, ScheduleResumeInput(services.schedules.list().maxOf { it.rev }))
            assertEquals(listOf("10:00"), intakes(2))
        }
        trials {
            val phase = regularly(listOf("10:00"))
            services.trials.create(dose(1, 5, 5.0, times = listOf("08:00")))
            goTo(2, "09:00")
            services.schedules.stop(famotidine, ScheduleStopInput(phase.rev))
            assertEquals(listOf("08:00 5.0"), intakes(2), "taken before it was switched off")
            goTo(2, "12:00")
            services.schedules.resume(famotidine, ScheduleResumeInput(services.schedules.list().maxOf { it.rev }))
            assertEquals(listOf("08:00 5.0"), intakes(2))
            assertTrue(done(2))
        }
        // For good, after the dose of the trial and before the usual time.
        trials {
            val phase = regularly(listOf("20:00"))
            services.trials.create(dose(1, 5, times = listOf("07:00")))
            goTo(3, "08:55")
            services.schedules.stop(famotidine, ScheduleStopInput(phase.rev, ended = true))
            assertEquals(listOf(listOf("07:00 40.0"), listOf("07:00 40.0"), emptyList()), listOf(2, 3, 4).map { intakes(it) })
        }
    }

    @Test
    fun `ended today, it is over right now`() {
        trials {
            regularly()
            val trial = services.trials.create(dose(1, 7))
            goTo(3, "12:00")
            assertEquals("RUNNING", group().state)
            val ended = services.trials.end(trial.id, TrialEndInput("${day(3)}", trial.rev))
            assertEquals("${day(3)}" to clock.now(), ended.endDate to ended.endsAt)
            assertEquals(listOf("08:00 40.0", "20:00 20.0"), intakes(3), "the evening is as usual")
            assertTrue(done(3))
            assertEquals("WAITING" to 0, group().let { it.state to it.day })
            clock.advance(60_000)
            assertEquals(ended, services.trials.end(trial.id, TrialEndInput("${day(3)}", trial.rev)), "a repeated call")
            // It is over, so it can be judged, and something else can begin tomorrow.
            val judged = services.trials.setVerdict(trial.id, TrialVerdictInput("WORSE", ended.rev))
            assertEquals("WORSE", group().verdict)
            services.trials.create(habit(4, 6))
            // Longer after all: then it is not over, and what was said about it no longer counts.
            services.trials.delete(services.trials.list().first { it.trials.single().kind == "HABIT" }.trialId, services.trials.list().first { it.trials.single().kind == "HABIT" }.trials.single().rev)
            val longer = services.trials.update(trial.id, dose(1, 4).copy(baseRev = judged.rev, verdict = "WORSE", start = null))
            assertEquals(listOf(null, null), listOf(longer.endsAt, longer.verdict))
            assertEquals(listOf("08:00 40.0", "20:00 40.0"), intakes(3))
        }
        // On the last day of the plan, too. Something new is not taken any more, a food is not eaten this evening.
        trials {
            val trial = services.trials.create(new(1, 3, times = listOf("08:00", "20:00")))
            goTo(3, "12:00")
            services.trials.end(trial.id, TrialEndInput("${day(3)}", trial.rev))
            assertEquals(listOf("08:00 10.0"), intakes(3))
            val evening = services.trials.create(food(4, 6, time = "19:00"))
            goTo(5, "12:00")
            services.trials.end(evening.id, TrialEndInput("${day(5)}", evening.rev))
            assertEquals(listOf(true, false), listOf(4, 5).map { done(it) })
            assertEquals(1, services.analysis.foods().foods.single { it.foodId == oats }.eaten)
        }
        // Said later that yesterday was the last day: the whole day was one.
        trials {
            val trial = services.trials.create(new(1, 7, times = listOf("08:00", "20:00")))
            goTo(3, "07:00")
            assertNull(services.trials.end(trial.id, TrialEndInput("${day(2)}", trial.rev)).endsAt)
            assertEquals(listOf(2, 0), listOf(2, 3).map { intakes(it).size })
        }
        // Without a connection the phone says when it was.
        trials {
            val trial = services.trials.create(new(1, 7, times = listOf("08:00", "20:00")))
            goTo(3, "21:00")
            assertEquals(at(3, "12:00"), services.trials.end(trial.id, TrialEndInput("${day(3)}", trial.rev, at = at(3, "12:00"))).endsAt)
            assertEquals(listOf("08:00 10.0"), intakes(3))
        }
    }

    @Test
    fun `the same trial started on two devices counts once, and others on its days are named`() = trials {
        regularly()
        val phone = WriteContext("device:x", pushed = true)
        services.trials.create(food(1, 5))
        WriteContext.within(phone) { services.trials.create(food(1, 5).copy(start = null)) }
        assertEquals(listOf(1, 2), on(2).map { it.number })
        answer(-90, 0)
        answer(1, 6, worse = true)
        answer(7, 21)
        goTo(22)
        assertEquals(1, group().result.trials)
        assertEquals(5, services.analysis.foods().foods.single { it.foodId == oats }.eaten)

        WriteContext.within(phone) { services.trials.create(dose(4, 6).copy(start = null)) }
        val others = services.trials.report(services.trials.list().first { it.trials.first().kind == "FOOD" }.trialId).parts.first().others
        assertEquals(listOf("TRIAL" to "DOSE"), others.map { it.kind to it.trial?.kind })
    }

    @Test
    fun `started on two devices, a trial has the days of both`() {
        val phone = WriteContext("device:x", pushed = true)
        fun TrialWorld.twice(first: TrialInput, second: TrialInput) {
            services.trials.create(first)
            WriteContext.within(phone) { services.trials.create(second.copy(start = null)) }
            answer(-90, 0)
            answer(1, 7, worse = true)
            answer(8, 25)
            goTo(26)
            assertEquals("WORSE" to 1, group().result.let { it.outcome to it.trials })
        }
        trials {
            regularly()
            twice(dose(1, 6), dose(1, 6))
            assertEquals(listOf(true, true), on(3).map { it.done }, "whichever of them the intake belongs to")
        }
        trials {
            twice(habit(1, 5), habit(2, 6))
            val parts = services.trials.report(group().trialId).parts
            assertEquals(listOf(6, 6), parts.map { part -> part.days.count { it.part == "TRIAL" } })
        }
        // Left out on one of them, it was left out.
        trials {
            twice(food(1, 6), food(1, 6).copy(skippedDates = listOf("${day(2)}")))
            assertEquals(listOf("SKIPPED"), services.trials.report(group().trialId).parts.map { part -> part.days.single { it.date == "${day(2)}" }.part }.distinct())
        }
    }

    @Test
    fun `days left out come back with the days of the trial`() = trials {
        val trial = services.trials.create(new(1, 8))
        goTo(9)
        services.trials.setDay(trial.id, "${day(6)}", TrialDayInput(false, trial.rev))
        fun trial() = group().trials.single()
        // The form sends what it was given: the days that the trial has.
        fun save(to: Int, comment: String? = null) = services.trials.update(trial.id, new(1, to).copy(baseRev = trial().rev, start = null, skippedDates = trial().skippedDates, comment = comment))
        assertEquals(emptyList<String>(), save(5).skippedDates)
        save(5, "nur kurz")
        assertEquals(listOf("${day(6)}"), save(8).skippedDates)
        assertFalse(done(6))
        // From a form that was opened before that.
        val seen = trial()
        save(5)
        WriteContext.within(WriteContext("device:x", merge = true)) {
            services.trials.update(trial.id, new(1, 8).copy(baseRev = seen.rev, start = null, skippedDates = seen.skippedDates, comment = "später"))
        }
        save(8)
        assertFalse(done(6))
        services.trials.setDay(trial.id, "${day(6)}", TrialDayInput(true, trial().rev))
        assertTrue(done(6))
    }

    @Test
    fun `what was taken can be put right, whatever the plan is by now`() {
        trials {
            val trial = services.trials.create(new(1, 5))
            goTo(3, "23:00")
            services.trials.end(trial.id, TrialEndInput("${day(3)}", trial.rev))
            regularlyFrom(3)
            services.trials.update(trial.id, new(1, 3, dose = 5.0).copy(baseRev = group().trials.single().rev, start = null))
            assertEquals(listOf("22:00 5.0"), intakes(2))
            assertApiError(409, "trial_plan") { services.trials.update(trial.id, new(1, 4, dose = 5.0).copy(baseRev = group().trials.single().rev, start = null)) }
        }
        trials {
            val phase = regularly()
            val trial = services.trials.create(dose(1, 5))
            goTo(3, "12:00")
            services.schedules.stop(famotidine, ScheduleStopInput(phase.rev, ended = true))
            services.trials.update(trial.id, dose(1, 5, dose = 30.0).copy(baseRev = trial.rev, start = null))
            assertEquals(listOf("08:00 30.0", "20:00 30.0"), intakes(2))
        }
    }

    @Test
    fun `ended on a day that is no longer its last, it goes on`() = trials {
        val trial = services.trials.create(new(1, 7, times = listOf("08:00", "20:00")))
        goTo(2, "14:00")
        services.trials.end(trial.id, TrialEndInput("${day(2)}", trial.rev))
        // A form that was open all the time only makes it shorter.
        clock.advance(60_000)
        WriteContext.within(WriteContext("device:x", merge = true)) { services.trials.update(trial.id, new(1, 4, times = listOf("08:00", "20:00")).copy(baseRev = trial.rev, start = null)) }
        goTo(3, "12:00")
        assertEquals("RUNNING" to "${day(4)}", group().let { it.state to it.trials.single().endDate })
        assertEquals(2, intakes(3).size)
        goTo(4, "12:00")
        assertEquals("RUNNING" to null, group().let { it.state to it.trials.single().endsAt })
        val ended = services.trials.end(trial.id, TrialEndInput("${day(4)}", group().trials.single().rev))
        assertEquals(clock.now(), ended.endsAt)
        assertEquals("08:00", intakes(4).single().substringBefore(' '))
    }

    @Test
    fun `it is said when there will be nothing to compare with`() = trials {
        answer(-30, 1)
        services.trials.create(habit(1, 5))
        assertEquals(true to "${day(22)}", group().let { it.comparable to it.resultOn })
        val check = services.trials.check("HABIT", null, null, "Früher ins Bett", null, "${day(-9)}", "${day(-6)}")
        assertEquals(null to 6, check.freeDays to check.freeDaysAfter)
        services.trials.create(habit(9, 12, title = "Früher ins Bett"))
        val first = services.trials.list().first { it.trials.single().title == "Spazieren" }
        assertEquals(false to null, first.comparable to first.resultOn, "the next one begins too soon")
        assertEquals(3, services.trials.check("HABIT", null, null, "Dehnen", null, "${day(16)}", "${day(17)}").freeDays)
    }

    @Test
    fun `with too few evening answers the energy alone is compared, and that is said`() = trials {
        for (n in -200..0) services.entries.patchDailyLog("${day(n)}", buildJsonObject { put("energyLevel", JsonPrimitive(listOf(1, 0, 1, 1, -1, 0, 1)[Math.floorMod(n, 7)])) })
        answer(-20, 0)
        services.trials.create(food())
        answer(1, 6)
        for (n in 1..6) services.evenings.answer("${day(n)}", EveningInput(1, 1, 1, baseRev = null))
        answer(7, 21)
        goTo(22)
        assertEquals("NO_CLEAR_DIFFERENCE" to listOf("ENERGY"), group().result.let { it.outcome to it.signs })
    }

    @Test
    fun `a night belongs to the day before it, and the day after the last one is compared even if it was left out`() = trials {
        answer(-20, 0)
        val trial = services.trials.create(habit(1, 5))
        for (n in 1..20) {
            goTo(n, "22:00")
            services.evenings.answer("${day(n)}", EveningInput(0, if (n in 2..4) 1 else 0, 0))
        }
        val without = services.trials.setDay(trial.id, "${day(4)}", TrialDayInput(false, trial.rev))
        services.trials.setDay(trial.id, "${day(5)}", TrialDayInput(false, without.rev))
        val part = services.trials.report(trial.id).parts.single()
        assertEquals(3 to 3, part.numbers.first { it.sign == "NIGHT" }.trial.let { it.more to it.days })
        assertEquals(4, part.numbers.first { it.sign == "THIRST" }.trial.days)
        assertEquals(listOf("TRIAL", "TRIAL", "TRIAL", "NEXT", "SKIPPED"), part.days.filter { it.date in "${day(1)}".."${day(5)}" }.map { it.part })
    }

    @Test
    fun `before a reaction there is no trial that began after it`() = trials {
        goTo(1, "12:00")
        val trial = services.trials.create(habit(1, 5))
        fun before(n: Int, time: String) = services.days.timeline(at(n - 1, time), at(n, time)).trials.map { it.day }
        assertEquals(emptyList<Int>(), before(1, "09:00"))
        goTo(3, "12:00")
        services.trials.end(trial.id, TrialEndInput("${day(3)}", trial.rev))
        goTo(5)
        assertEquals(listOf(1, 2), before(2, "09:00"))
        assertEquals(listOf(3), before(4, "11:00"))
        assertEquals(emptyList<Int>(), before(4, "13:00"))
    }

    @Test
    fun `what cannot be is not taken`() = trials {
        val trial = services.trials.create(habit(1, 3).copy(skippedDates = listOf("${day(2)}", "${day(30)}", "1999-01-01")))
        assertEquals(listOf("${day(2)}"), trial.skippedDates)
        assertApiError(400, "validation") { services.trials.update(trial.id, habit(1, 3).copy(baseRev = trial.rev, start = null, verdict = "BETTER")) }
        assertApiError(400, "validation") { services.trials.end(trial.id, TrialEndInput("${day(1)}", trial.rev, at = at(9, "12:00"))) }
    }
}
