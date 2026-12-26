package com.mcas.server

import com.mcas.core.Ids
import com.mcas.core.api.ApiException
import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.McasJson
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TagInput
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import com.mcas.core.service.WriteContext
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** When a doctor has to know before something is tried (ADR 0008, 0025), and which trials do not begin by themselves. */
class TrialSafetyTest {
    /** What the person reads about the trial of day [n]: it waits for them, or it counts. */
    private fun TrialWorld.runs(n: Int): Boolean = on(n).single().let { day -> assertEquals(day.trial.held, !day.done); day.done }

    @Test
    fun `one that was planned does not begin if anything severe is known by then that nobody has talked about`() {
        // Entered after the planning, whenever it was.
        trials {
            eat(1, "05:00")
            goTo(2, "10:00")
            val trial = services.trials.create(food(5, 9))
            goTo(3, "10:00")
            reaction(1, "05:30", grade = 4)
            assertEquals("HELD" to true, group().let { it.state to it.trials.single().held })
            goTo(5, "09:00")
            assertFalse(runs(5))
            assertNull(on(5).single().timestamp)
        }
        // The reaction had begun before the planning, and got severe since.
        trials {
            eat(1, "09:00")
            goTo(1, "10:15")
            symptom(1, "10:00", "GI", 2)
            goTo(1, "11:00")
            services.trials.create(food(3, 5))
            assertEquals("PLANNED", group().state)
            goTo(1, "11:45")
            symptom(1, "11:30", "RESPIRATORY", 1)
            goTo(3, "09:00")
            assertFalse(runs(3))
        }
        // A step of a challenge, without a reaction in the journal.
        trials {
            services.trials.create(food(10, 12))
            goTo(3, "12:00")
            services.challenges.create(ChallengeInput(oats, "${day(3)}", "ACTIVE", steps = listOf(ChallengeStepDto(0, "1 TL", time = at(3, "10:00"), outcome = "SEVERE"))))
            goTo(10, "09:00")
            assertFalse(runs(10))
        }
        // The evening before, written down only in the morning of the first day.
        trials {
            eat(4, "18:00")
            services.trials.create(food(5, 9))
            goTo(5, "07:00")
            assertTrue(runs(5))
            reaction(4, "20:00", grade = 3)
            assertFalse(runs(5))
            assertEquals("HELD", group().state)
        }
        // In the night before the first portion, after the food had been eaten the day before.
        trials {
            services.trials.create(food(5, 9, time = "12:00"))
            goTo(5, "07:00")
            eat(4, "18:00")
            reaction(5, "03:00", grade = 3)
            assertFalse(runs(5))
        }
        // Said beforehand that a doctor knows, it begins; what is only put right since is nothing new.
        trials {
            eat(1, "05:00")
            reaction(1, "05:30", grade = 4)
            goTo(2, "10:00")
            services.trials.create(food(5, 9, confirmed = true))
            goTo(3)
            symptom(1, "05:45", "CARDIO")
            goTo(5, "09:00")
            assertTrue(runs(5))
        }
    }

    @Test
    fun `one that has begun goes on, whatever is entered later, and says so`() = trials {
        services.trials.create(food(3, 7))
        goTo(4, "12:00")
        // From a time long before, for which the person suspects the food.
        reaction(-40, "12:00", suspects = listOf(oats))
        assertTrue(runs(4))
        val group = group()
        assertEquals("RUNNING", group.state)
        assertTrue(group.safety.required && !group.safety.confirmed)
        assertEquals(0, services.trials.report(group.trialId).parts.single().critical.size, "it was not during this trial")
    }

    @Test
    fun `what happened before it began is no reason not to start something else`() {
        trials {
            goTo(1, "12:00")
            symptom(1, "09:00", "RESPIRATORY")
            assertFalse(services.trials.check("HABIT", null, null, "Spazieren", null, "${day(1)}", "${day(5)}").safety.required)
            services.trials.create(habit(1, 5))
            assertFalse(group().safety.required)
            services.trials.delete(group().trialId, group().trials.single().rev)
            // Never eaten so far, and today only in the evening.
            services.trials.create(food(1, 5, time = "18:00"))
            assertFalse(group().safety.required)
        }
        // Written down later, while it goes on: that is what its page is for.
        trials {
            goTo(5, "12:00")
            symptom(4, "09:00", "RESPIRATORY")
            services.trials.create(habit(2, 7))
            assertEquals(1, services.trials.report(group().trialId).parts.single().critical.size)
            assertTrue(group().safety.let { it.required && !it.confirmed })
        }
        // A reaction whose time is later than the clock of the device: the confirmation counts all the same.
        trials {
            services.trials.create(habit(1, 2))
            goTo(2, "10:00")
            reaction(2, "10:04")
            goTo(3, "10:00")
            clock.advance(-24 * 3_600_000L)
            services.trials.end(group().trialId, TrialEndInput("${day(1)}", group().trials.single().rev))
            assertApiError(409, "safety_confirmation_required") { services.trials.create(habit(2, 5)) }
            services.trials.create(habit(2, 5, confirmed = true))
            assertTrue(group().safety.confirmed)
        }
    }

    @Test
    fun `airways count when they show, also in a reaction that had begun before`() {
        trials {
            goTo(0, "22:30")
            reaction(0, "22:00", grade = 2, end = at(4, "12:00"))
            goTo(1)
            val trial = services.trials.create(habit(1, 5))
            goTo(2, "12:00")
            assertFalse(group().safety.required)
            symptom(2, "11:00", "RESPIRATORY", 3)
            assertEquals("${day(2)}", services.trials.report(trial.id).parts.single().critical.single().date)
            assertApiError(409, "safety_confirmation_required") { services.trials.create(habit(20, 22)) }
        }
        // After the confirmation it is something new, even within the same reaction.
        trials {
            services.trials.create(habit(1, 2))
            goTo(2, "12:00")
            reaction(2, "11:00")
            goTo(20, "10:15")
            symptom(20, "10:00", "GI", 2)
            goTo(20, "10:30")
            services.trials.create(habit(20, 24, confirmed = true))
            assertTrue(group().safety.confirmed)
            goTo(20, "12:30")
            symptom(20, "11:45", "RESPIRATORY")
            assertFalse(group().safety.confirmed)
        }
        // One that was over before it was eaten, with complaints of the circulation after it.
        trials {
            goTo(1, "20:00")
            reaction(1, "07:00", end = at(1, "11:00"))
            eat(1, "12:00")
            assertEquals(emptyList<Any>(), reasons())
            symptom(1, "12:45", "CARDIO")
            assertEquals(listOf("CRITICAL_SYMPTOM" to 45), reasons())
        }
    }

    /** What speaks against oats, and how many minutes after them it was. */
    private fun TrialWorld.reasons() = services.trials.check("FOOD", oats, null, null, null, "${day(3)}", "${day(4)}").safety.reasons.map { it.kind to it.delayMin }

    private fun TrialWorld.critical() = services.trials.report(group().trialId).parts.first().critical.map { it.grade }

    @Test
    fun `a light symptom just before does not hide what was severe after it`() {
        trials {
            goTo(1, "13:55")
            symptom(1, "13:50", "SKIN")
            goTo(1, "14:00")
            services.trials.create(new(1, 5))
            goTo(1, "15:00")
            reaction(1, "14:45", grade = 4)
            assertTrue(group().safety.let { it.required && !it.confirmed })
            assertEquals(listOf<Int?>(4), critical())
            assertApiError(409, "safety_confirmation_required") { services.trials.create(new(20, 22)) }
        }
        trials {
            goTo(1, "09:00")
            symptom(1, "07:50", "SKIN")
            eat(1, "08:00")
            reaction(1, "08:30", grade = 4)
            assertEquals(listOf("SEVERE_REACTION" to 30), reasons())
        }
        // Nor does a confirmation cover what came only after it.
        trials {
            services.trials.create(habit(1, 2))
            goTo(2, "12:00")
            reaction(2, "11:00", end = at(2, "11:30"))
            goTo(20, "10:30")
            symptom(20, "10:20", "SKIN")
            services.trials.create(habit(20, 24, confirmed = true))
            goTo(20, "11:15")
            reaction(20, "11:00", grade = 4)
            assertFalse(group().safety.confirmed)
            assertEquals(listOf<Int?>(4), critical())
        }
        trials {
            eat(1, "05:00")
            reaction(1, "05:30", end = at(1, "06:00"))
            goTo(3, "12:00")
            symptom(3, "11:55", "SKIN")
            services.trials.create(food(5, 9, confirmed = true))
            goTo(3, "13:00")
            eat(3, "12:10")
            assertEquals("PLANNED", group().state)
            reaction(3, "12:40", grade = 4)
            assertEquals("HELD", group().state)
        }
    }

    @Test
    fun `a reaction may have got severe at any time while it lasted`() {
        // Entered when it was light, and put right as it got worse.
        trials {
            goTo(1, "13:05")
            val light = reaction(1, "13:00", grade = 1)
            goTo(1, "14:00")
            services.trials.create(habit(1, 5))
            assertFalse(group().safety.required)
            goTo(1, "15:30")
            services.entries.updateEpisode(light.id, EpisodeInput("${day(1)}", at(1, "13:00"), grade = 4, baseRev = light.rev))
            assertTrue(group().safety.required)
            assertEquals(listOf<Int?>(4), critical())
        }
        trials {
            goTo(1, "20:00")
            eat(1, "12:00")
            reaction(1, "11:00", end = at(1, "19:00"))
            assertEquals(listOf("SEVERE_REACTION" to null), reasons())
        }
        // What had ended before it began has nothing to do with it.
        trials {
            goTo(1, "14:00")
            reaction(1, "13:00", grade = 4, end = at(1, "13:45"))
            services.trials.create(habit(1, 5))
            assertFalse(group().safety.required)
        }
    }

    @Test
    fun `whether it begins is decided by the end of its first day, and stays`() {
        fun TrialWorld.graded(episode: EpisodeDto, grade: Int, suspects: List<String> = emptyList()) = services.entries.updateEpisode(
            episode.id, EpisodeInput(episode.date, episode.startTime, episode.endTime, grade, suspects, baseRev = services.days.detail(episode.date).episodes.single { it.id == episode.id }.rev),
        )
        // What was light when the trial began turns out to have been severe.
        trials {
            services.trials.create(new(1, 3, times = listOf("08:00")))
            goTo(2, "12:00")
            val light = reaction(2, "10:00", grade = 2)
            goTo(4)
            val second = services.trials.create(new(10, 14, times = listOf("08:00")))
            goTo(13, "09:00")
            graded(light, 3)
            assertEquals(List(4) { 1 }, (10..13).map { intakes(it).size })
            assertEquals("RUNNING", group().state)
            assertTrue(group().safety.let { it.required && !it.confirmed }, "its page says so")
            goTo(15)
            services.trials.setVerdict(second.id, TrialVerdictInput("BETTER", group().trials.first().rev))
            goTo(16)
            assertEquals("BETTER", group().verdict)
        }
        // Only later it is said that the food had to do with it: by a suspicion, a forgotten meal, a trial of those days.
        for (told in listOf<TrialWorld.(EpisodeDto) -> Unit>({ graded(it, 4, listOf(oats)) }, { eat(1, "05:00") }, { services.trials.create(food(1, 1, time = "05:00")) })) trials {
            goTo(1, "12:00")
            val severe = reaction(1, "05:30", grade = 4)
            goTo(5)
            val trial = services.trials.create(food(10, 12))
            goTo(12)
            told(severe)
            assertEquals(listOf(true, true, true), (10..12).map { done(it) })
            assertFalse(group().trials.first { it.id == trial.id }.held)
            assertTrue(group().safety.required)
        }
        // And one that did not begin does not count all of a sudden. On its first day it still counts what is entered.
        trials {
            services.trials.create(new(1, 3, times = listOf("08:00")))
            goTo(2, "12:00")
            val reaction = reaction(2, "10:00", grade = 2)
            goTo(4)
            services.trials.create(new(20, 24, times = listOf("08:00")))
            goTo(20, "09:00")
            assertEquals("RUNNING" to listOf("08:00 10.0"), group().state to intakes(20))
            graded(reaction, 3)
            assertEquals("HELD" to emptyList<String>(), group().state to intakes(20))
            graded(reaction, 2)
            assertEquals("HELD", group().state, "another device may know more")
            goTo(30)
            assertEquals("HELD", group().state)
            assertEquals(emptyList<String>(), (20..24).flatMap { intakes(it) })
            assertApiError(400, "validation") { services.trials.setVerdict(group().trialId, TrialVerdictInput("BETTER", group().trials.first().rev)) }
        }
    }

    @Test
    fun `one that was held back only begins if the person plans it anew`() = trials {
        val phase = regularly(times = listOf("08:00", "20:00"))
        services.trials.create(dose(1, 2))
        goTo(2, "12:00")
        reaction(2, "10:00")
        goTo(4)
        // Written down by a client that does not ask.
        services.trials.create(dose(6, 10).copy(start = null))
        fun trial() = group().trials.first()
        assertTrue(trial().held)
        fun save(from: Int, to: Int, confirmed: Boolean = false, comment: String? = null) =
            services.trials.update(trial().id, dose(from, to).copy(baseRev = trial().rev, start = TrialStartInput(confirmed), comment = comment))
        assertTrue(save(6, 10, comment = "doch").held, "a comment changes nothing")

        // Its first days are over: nothing of them was taken like that, whatever is said now.
        goTo(8, "14:00")
        assertTrue(save(6, 12, confirmed = true).held)
        assertEquals(List(3) { listOf("08:00 20.0", "20:00 20.0") }, (6..8).map { intakes(it) })
        assertApiError(409, "safety_confirmation_required") { save(8, 12) }
        val begun = save(8, 12, confirmed = true)
        assertEquals(listOf(false, clock.now(), clock.now()), listOf(begun.held, begun.beginsAt, begun.safetyConfirmedAt))
        assertEquals(listOf("08:00 20.0", "20:00 40.0"), intakes(8), "from now on")
        assertEquals(listOf("08:00 40.0", "20:00 40.0"), intakes(9))
        assertEquals(20.0, services.schedules.list().single { it.id == phase.id }.dose)

        // It has begun by the hand of the person: what is entered on that day does not take it back.
        services.entries.updateEpisode(on(2).let { services.days.detail("${day(2)}").episodes.single() }.id, EpisodeInput("${day(2)}", at(2, "10:00"), at(2, "11:00"), 4, baseRev = services.days.detail("${day(2)}").episodes.single().rev))
        assertFalse(trial().held)
    }

    /** What the answer names that a doctor has to know. */
    private fun refused(block: () -> Unit): ChallengeSafetyDto {
        val error = assertThrows(ApiException::class.java) { block() }
        assertEquals("safety_confirmation_required", error.code)
        return McasJson.decodeFromJsonElement<ChallengeSafetyDto>(error.details!!).also { assertTrue(it.required && !it.confirmed) }
    }

    private fun refusedFor(block: () -> Unit): List<Int?> = refused(block).reasons.map { it.grade }

    @Test
    fun `a confirmation is about what was known when it was given`() {
        // During a reaction that nobody has said to be over.
        trials {
            services.trials.create(habit(1, 1))
            goTo(1, "10:05")
            val severe = reaction(1, "10:00")
            goTo(1, "12:00")
            services.trials.end(group().trialId, TrialEndInput("${day(1)}", group().trials.single().rev))
            assertEquals(listOf<Int?>(3), refusedFor { services.trials.create(habit(2, 6)) })
            val planned = services.trials.create(habit(2, 6, confirmed = true))
            assertEquals(clock.now(), planned.safetyConfirmedAt)
            fun trial() = group().trials.first()
            goTo(1, "14:00")
            symptom(1, "13:50", "CARDIO")
            assertTrue(trial().held, "that came after it")
            goTo(2)
            assertFalse(runs(2))
            // Planned anew, and then the reaction turns out to have gone on, or to have been worse.
            services.trials.update(planned.id, habit(5, 6, confirmed = true).copy(baseRev = trial().rev))
            assertFalse(trial().held)
            assertEquals(severe.id, services.days.detail("${day(1)}").episodes.single().id)
        }
        trials {
            goTo(1, "10:05")
            services.trials.create(habit(0, 0))
            val severe = reaction(1, "10:00")
            goTo(1, "12:00")
            services.trials.create(habit(2, 6, confirmed = true))
            goTo(1, "13:00")
            services.entries.updateEpisode(severe.id, EpisodeInput("${day(1)}", at(1, "10:00"), grade = 4, baseRev = severe.rev))
            assertTrue(group().trials.first().held)
        }
        // Completed later, the entry tells of nothing new. Only what gets worse does, and what is added.
        trials {
            eat(1, "09:00")
            goTo(1, "10:05")
            var severe = reaction(1, "10:00")
            val (breath, light) = symptom(1, "10:00", "RESPIRATORY") to symptom(1, "10:00", "SKIN")
            goTo(1, "12:00")
            services.trials.create(food(3, 5, confirmed = true))
            fun put(grade: Int = 3, end: Long? = null, comment: String? = null) {
                severe = services.entries.updateEpisode(severe.id, EpisodeInput("${day(1)}", at(1, "10:00"), end, grade, listOf(oats), comment = comment, baseRev = severe.rev))
            }
            goTo(1, "13:35")
            put(end = at(1, "13:30"))
            put(end = at(1, "15:00"), comment = "Text")
            services.entries.updateSymptomEntry(breath.id, SymptomEntryInput(breath.date, breath.timestamp, symptomDefId = breath.symptomDefId, severity = 1, comment = "Text", baseRev = breath.rev))
            services.entries.updateSymptomEntry(light.id, SymptomEntryInput(light.date, light.timestamp, symptomDefId = light.symptomDefId, severity = 3, baseRev = light.rev))
            assertEquals("PLANNED" to true, group().let { it.state to it.safety.confirmed })
            put(grade = 4, end = at(1, "15:00"))
            assertEquals("HELD" to false, group().let { it.state to it.safety.confirmed })
        }
        // While it is tried: the advice to stop is about what comes since.
        trials {
            goTo(1, "10:05")
            services.trials.create(habit(0, 0))
            reaction(1, "10:00")
            goTo(1, "12:00")
            services.trials.create(habit(1, 5, confirmed = true))
            assertTrue(group().safety.confirmed)
            goTo(1, "15:00")
            reaction(1, "14:30", grade = 4)
            assertTrue(group().safety.let { it.required && !it.confirmed })
        }
        // An end that was entered a day too late does not make it last until then.
        trials {
            goTo(1, "10:05")
            services.trials.create(habit(0, 0))
            val severe = reaction(1, "10:00", end = at(2, "11:00"))
            goTo(1, "12:00")
            assertEquals(clock.now(), services.trials.create(habit(3, 6, confirmed = true)).safetyConfirmedAt)
            services.entries.updateEpisode(severe.id, EpisodeInput("${day(1)}", at(1, "10:00"), at(1, "11:00"), 3, baseRev = severe.rev))
            assertFalse(group().trials.first().held)
            goTo(1, "16:00")
            symptom(1, "15:00", "RESPIRATORY")
            assertTrue(group().trials.first().held)
        }
        // From a phone whose clock is ahead.
        trials {
            goTo(1, "12:00")
            WriteContext.within(WriteContext("device:x", pushed = true)) { services.trials.create(habit(3, 6).copy(start = null, safetyConfirmedAt = clock.now() + 3 * 3_600_000)) }
            assertEquals(clock.now(), group().trials.single().safetyConfirmedAt)
        }
        // It is about what they were shown, whenever it arrives: what was added since or got worse, they are asked about. What is over is no exception.
        trials {
            eat(1, "09:00")
            goTo(1, "11:00")
            val light = reaction(1, "10:00", grade = 2)
            reaction(1, "10:30", end = at(1, "10:45"))
            goTo(1, "12:00")
            fun planned(shown: ChallengeSafetyDto) = food(2, 5).copy(id = Ids.newId(), createdAt = clock.now(), start = TrialStartInput(true, shown.known))
            val first = planned(services.trials.check("FOOD", oats, null, null, null, "${day(2)}", "${day(5)}").safety)
            goTo(1, "14:00")
            services.entries.updateEpisode(light.id, EpisodeInput("${day(1)}", at(1, "10:00"), grade = 4, baseRev = light.rev))
            goTo(1, "15:00")
            val second = refused { services.trials.create(first) }
            assertEquals(setOf<Int?>(4, 3), second.reasons.map { it.grade }.toSet())
            val added = symptom(1, "14:59", "RESPIRATORY")
            val third = refused { services.trials.create(planned(second)) }
            assertEquals(second.known + "${added.id}:1", third.known.sortedBy { it.startsWith(added.id) })
            assertApiError(400, "validation") { services.trials.create(planned(third.copy(known = listOf("something")))) }
            assertEquals(clock.now(), services.trials.create(planned(third)).safetyConfirmedAt)
            assertEquals("PLANNED" to true, group().let { it.state to it.safety.confirmed })
        }
        // However long ago it was, an entry that is completed tells of nothing new: the end of a reaction, the verdict of a challenge.
        trials {
            eat(1, "05:00")
            val severe = reaction(1, "05:30")
            goTo(1, "09:00")
            fun input(time: Long, status: String = "ACTIVE", verdict: String? = null, rev: Long? = null) = ChallengeInput(
                oats, "${day(1)}", status, steps = listOf(ChallengeStepDto(0, "1 TL", time = time, outcome = "SEVERE")), verdict = verdict, safetyConfirmed = rev == null, baseRev = rev,
            )
            var challenge = services.challenges.create(input(at(1, "08:00")))
            goTo(2, "13:00")
            services.trials.create(food(8, 10, confirmed = true))
            challenge = services.challenges.update(challenge.id, input(at(1, "08:00"), "DONE", "NOT_TOLERATED", challenge.rev))
            services.entries.updateEpisode(severe.id, EpisodeInput("${day(1)}", at(1, "05:30"), at(2, "12:30"), 3, baseRev = severe.rev))
            assertEquals("PLANNED" to true, group().let { it.state to it.safety.confirmed })
            // The same step once more is another one.
            goTo(6, "12:00")
            services.challenges.update(challenge.id, input(at(6, "10:00"), "DONE", "NOT_TOLERATED", challenge.rev))
            assertEquals("HELD" to false, group().let { it.state to it.safety.confirmed })
        }
        // Challenges go by the same.
        trials {
            eat(1, "09:00")
            goTo(1, "10:05")
            reaction(1, "10:00")
            goTo(1, "12:00")
            val challenge = services.challenges.create(ChallengeInput(oats, "${day(3)}", "ACTIVE", steps = listOf(ChallengeStepDto(0, "1 TL")), safetyConfirmed = true))
            assertEquals(clock.now(), challenge.safetyConfirmedAt)
            assertTrue(services.challenges.evaluation(challenge.id).safety.confirmed)
            goTo(1, "14:00")
            symptom(1, "13:30", "RESPIRATORY")
            assertFalse(services.challenges.evaluation(challenge.id).safety.confirmed)
            // Whoever saves something else has not said anything about that, nor taken back what they said.
            fun put(vararg steps: ChallengeStepDto, confirmed: Boolean = false) = services.challenges.evaluation(challenge.id).challenge.let { now ->
                services.challenges.update(challenge.id, ChallengeInput(oats, now.startDate, now.status, steps = steps.toList(), safetyConfirmed = confirmed, baseRev = now.rev))
            }
            assertEquals(challenge.safetyConfirmedAt, put(ChallengeStepDto(0, "2 TL")).safetyConfirmedAt)
            assertFalse(services.challenges.evaluation(challenge.id).safety.confirmed)
            put(ChallengeStepDto(0, "2 TL"), confirmed = true)
            assertTrue(services.challenges.evaluation(challenge.id).safety.confirmed)
            // One step after the other: what is said of the first does not count for the second.
            goTo(3, "10:00")
            val first = ChallengeStepDto(0, "2 TL", time = at(3, "08:00"), outcome = "SEVERE")
            put(first)
            assertFalse(services.challenges.evaluation(challenge.id).safety.confirmed)
            put(first, ChallengeStepDto(1, "3 TL"), confirmed = true)
            put(first, ChallengeStepDto(1, "3 TL", time = at(3, "08:30")))
            assertTrue(services.challenges.evaluation(challenge.id).safety.confirmed)
            put(first, ChallengeStepDto(1, "3 TL", time = at(3, "08:30"), outcome = "SEVERE"))
            assertFalse(services.challenges.evaluation(challenge.id).safety.confirmed)
        }
    }

    @Test
    fun `whoever is asked can answer`() {
        // Put right how it is called, it is the same trial that goes on.
        trials {
            val trial = services.trials.create(habit(1, 5, title = "Spaziern"))
            goTo(2, "12:00")
            reaction(2, "11:00")
            val renamed = services.trials.update(trial.id, habit(1, 5).copy(baseRev = trial.rev, start = null))
            assertEquals("Spazieren", renamed.title)
            assertTrue(group().safety.let { it.required && !it.confirmed }, "its page still says it")
        }
        // Longer after all, although something severe had happened since it was over: known only with these days.
        trials {
            val trial = services.trials.create(habit(1, 3))
            goTo(6, "12:00")
            reaction(6, "11:55")
            fun longer(confirmed: Boolean) = services.trials.update(trial.id, habit(1, 8).copy(baseRev = trial.rev, start = TrialStartInput(confirmed)))
            assertEquals(listOf<Int?>(3), refusedFor { longer(false) })
            assertEquals(clock.now(), longer(true).safetyConfirmedAt)
            assertTrue(group().safety.confirmed)
        }
        // Sent once more because the answer got lost: nothing new, and nothing to tell.
        trials {
            eat(1, "05:00")
            reaction(1, "05:30", grade = 4)
            val trial = services.trials.create(food(1, 3, confirmed = true))
            goTo(2, "12:00")
            reaction(2, "11:00")
            val again = food(1, 5, confirmed = true).copy(baseRev = trial.rev)
            fun send() = WriteContext("device:x", merge = true).let { context -> WriteContext.within(context) { services.trials.update(trial.id, again) } to context.conflicts.toList() }
            val (first, _) = send()
            clock.advance(120_000)
            assertEquals(first to emptyList<String>(), send())
        }
    }

    @Test
    fun `one that will begin comes before one that does not`() = trials {
        services.trials.create(food(20, 22))
        goTo(3, "12:00")
        eat(3, "10:00")
        reaction(3, "10:30")
        assertEquals("HELD", group().state)
        goTo(5)
        val next = services.trials.create(food(6, 8, confirmed = true))
        val group = group()
        assertEquals("PLANNED" to next.id, group.state to group.trialId)
        assertEquals(listOf(true, false), group.trials.map { it.held }, "the one that was planned before still waits")
    }

    @Test
    fun `a confirmation is about one thing`() = trials {
        for ((title, n) in listOf("Laufen" to 1, "Sauna" to 4)) {
            goTo(n)
            services.trials.create(habit(n, n, title))
            goTo(n, "12:00")
            reaction(n, "11:00", end = at(n, "11:30"))
        }
        goTo(7)
        services.trials.create(habit(20, 22, "Sauna", confirmed = true))
        fun trial() = services.trials.list().flatMap { it.trials }.first { it.startDate == "${day(20)}" }
        fun named(title: String, confirmed: Boolean = false) =
            services.trials.update(trial().id, habit(20, 22, title, confirmed).copy(baseRev = trial().rev))
        assertApiError(409, "safety_confirmation_required") { named("Laufen") }
        assertNull(named("Spazieren").safetyConfirmedAt)
        assertApiError(409, "safety_confirmation_required") { named("Laufen") }
        assertFalse(named("Laufen", confirmed = true).held)
        assertTrue(services.trials.list().first { it.trialId == trial().id }.safety.confirmed)
    }

    @Test
    fun `what was before it began is none of it, to the hour`() {
        // Entered at ten for seven, and something begins at two.
        trials {
            val breath = services.entries.catalog().symptoms.first { it.organSystem == "RESPIRATORY" }.id
            val tag = services.entries.createTag(TagInput("Atemnot", "SYMPTOM", symptomDefId = breath)).id
            goTo(1, "10:00")
            services.entries.createDayTag(DayTagInput("${day(1)}", tag, at(1, "07:00")))
            goTo(1, "14:00")
            services.trials.create(habit(1, 5))
            assertFalse(group().safety.required)
            assertEquals(0, critical().size)
            // Without a time it may have been at any time until it was entered, or of the whole day.
            services.entries.createDayTag(DayTagInput("${day(1)}", tag, null))
            goTo(1, "14:30")
            assertEquals(0, critical().size)
            services.entries.createDayTag(DayTagInput("${day(1)}", tag, null))
            assertEquals(1, critical().size)
        }
        // A food without a time, never eaten before.
        trials {
            goTo(1, "14:00")
            symptom(1, "09:00", "RESPIRATORY")
            services.trials.create(food(1, 5, time = null))
            assertFalse(group().safety.required)
            goTo(1, "15:00")
            symptom(1, "14:40", "RESPIRATORY")
            assertTrue(group().safety.required)
        }
    }

    @Test
    fun `corrections do not get around the question`() {
        trials {
            eat(1, "05:00")
            val trial = services.trials.create(food(10, 20))
            goTo(5, "13:00")
            eat(5, "12:00")
            reaction(5, "12:30", grade = 4)
            goTo(12, "09:00")
            assertEquals("HELD", group().state)
            fun moved(from: Int, to: Int = 20) = food(from, to).copy(baseRev = group().trials.single().rev, start = null)
            // Moved to the day on which it was planned, it would never have been planned ahead.
            assertApiError(409, "safety_confirmation_required") { services.trials.update(trial.id, moved(1)) }
            assertApiError(409, "safety_confirmation_required") { services.trials.update(trial.id, moved(12, 21)) }
            assertApiError(409, "safety_confirmation_required") { services.trials.update(trial.id, moved(15)) }
        }
        trials {
            val nuts = services.entries.createFood(FoodInput("Nüsse")).id
            eat(0, "12:00", nuts)
            reaction(0, "12:30", grade = 4)
            assertApiError(409, "safety_confirmation_required") { services.trials.create(food().copy(foodItemId = nuts)) }
            val trial = services.trials.create(food())
            assertApiError(409, "safety_confirmation_required") { services.trials.update(trial.id, food().copy(foodItemId = nuts, baseRev = trial.rev, start = null)) }
        }
        // Whoever corrects something else sends the last confirmation along, and that is no new one.
        trials {
            eat(1, "05:00")
            reaction(1, "05:30", grade = 4)
            val trial = services.trials.create(food(1, 5, confirmed = true))
            assertTrue(group().safety.confirmed)
            goTo(2, "12:00")
            reaction(2, "10:00")
            assertFalse(group().safety.confirmed)
            fun corrected(confirmed: Boolean) = food(1, 4, confirmed = confirmed).copy(baseRev = group().trials.single().rev, safetyConfirmedAt = clock.now())
            services.trials.update(trial.id, corrected(false))
            assertEquals(trial.safetyConfirmedAt, group().trials.single().safetyConfirmedAt)
            assertFalse(group().safety.confirmed)
            // Nor does one say anything about it that was given for less.
            val less = TrialStartInput(true, group().safety.known.dropLast(1))
            assertApiError(409, "safety_confirmation_required") { services.trials.update(trial.id, corrected(true).copy(start = less)) }
            services.trials.update(trial.id, corrected(true))
            assertTrue(group().safety.confirmed)
            goTo(3, "09:00")
            reaction(3, "08:30")
            assertFalse(group().safety.confirmed)
        }
        // Let begin anew from tomorrow on, it does not leave behind what happened while it went on. Put right by a day that was calm, too.
        for (days in listOf(3 to 5, 3 to 7)) trials {
            val trial = services.trials.create(food(1, 5))
            goTo(2, "12:00")
            reaction(2, "09:00", grade = 4)
            fun later(confirmed: Boolean) = services.trials.update(trial.id, food(days.first, days.second, confirmed = confirmed).copy(baseRev = trial.rev))
            assertEquals(listOf<Int?>(4), refusedFor { later(false) })
            assertEquals(clock.now(), later(true).safetyConfirmedAt)
            goTo(3, "09:00")
            assertTrue(runs(3))
        }
        trials {
            val trial = services.trials.create(food(1, 5))
            goTo(3, "12:00")
            assertNull(services.trials.update(trial.id, food(2, 5).copy(baseRev = trial.rev, start = null)).safetyConfirmedAt)
        }
        // Nor if it gets another name with it.
        trials {
            val trial = services.trials.create(habit(1, 5, title = "Spaziern"))
            goTo(2, "12:00")
            reaction(2, "09:00", grade = 4)
            assertEquals(listOf<Int?>(4), refusedFor { services.trials.update(trial.id, habit(3, 5).copy(baseRev = trial.rev, start = null)) })
        }
        // Another medication has to go with the plan, too.
        trials {
            regularly()
            val other = services.entries.createMedicationDef(MedicationDefInput("Ketotifen", "mg")).id
            val trial = services.trials.create(dose())
            assertApiError(409, "trial_plan") { services.trials.update(trial.id, dose().copy(medicationDefId = other, baseRev = trial.rev, start = null)) }
        }
    }

    @Test
    fun `entered in the catalogue anew, a thing has the history of its name`() = trials {
        eat(1, "05:00")
        reaction(1, "05:30", grade = 4)
        val again = services.entries.createFood(FoodInput(" haferflocken ")).id
        assertApiError(409, "safety_confirmation_required") { services.trials.create(food(3, 5).copy(foodItemId = again)) }
        assertTrue(services.challenges.precheck(again, "${day(3)}").safety.required)
        services.trials.create(new(2, 3))
        goTo(2, "23:00")
        reaction(2, "22:30", grade = 3)
        goTo(4)
        val namesake = services.entries.createMedicationDef(MedicationDefInput("Famotidin", "mg")).id
        assertEquals(listOf(true, false), listOf("MEDICATION", "OMIT").map { services.trials.check(it, null, namesake, null, 5.0, "${day(9)}", "${day(9)}").safety.required })
    }

    @Test
    fun `days on which it was not eaten are none of its history`() = trials {
        eat(2, "05:00")
        services.trials.create(food(10, 20))
        goTo(5, "13:00")
        eat(5, "12:00")
        reaction(5, "12:30", grade = 4)
        goTo(16, "13:00")
        reaction(15, "12:30")
        assertEquals(listOf("${day(5)}"), group().safety.reasons.map { it.date }, "it never began")
    }

    @Test
    fun `challenges ask whenever a trial would`() = trials {
        services.trials.create(food(1, 3))
        goTo(4, "21:00")
        symptom(4, "20:00", "RESPIRATORY", 2)
        goTo(20)
        assertTrue(services.trials.check("FOOD", oats, null, null, null, "${day(20)}", "${day(21)}").safety.required)
        assertTrue(services.challenges.precheck(oats, "${day(20)}").safety.required)
        val challenge = ChallengeInput(oats, "${day(20)}", "ACTIVE", steps = listOf(ChallengeStepDto(0, "1 TL")))
        assertApiError(409, "safety_confirmation_required") { services.challenges.create(challenge) }
        services.challenges.create(challenge.copy(safetyConfirmed = true))
    }

    @Test
    fun `without a clock time it may have been eaten at any time of the day`() = trials {
        services.trials.create(food(1, 2, time = null))
        goTo(5)
        val breath = services.entries.catalog().symptoms.first { it.organSystem == "RESPIRATORY" }.id
        val tag = services.entries.createTag(TagInput("Atemnot", "SYMPTOM", symptomDefId = breath)).id
        services.entries.createDayTag(DayTagInput("${day(3)}", tag, at(3, "15:00")))
        symptom(3, "20:00", "CARDIO")
        assertEquals(setOf("CRITICAL_SYMPTOM", "CRITICAL_UNTIMED"), services.challenges.precheck(oats, "${day(5)}").safety.reasons.map { it.kind }.toSet())
    }
}
