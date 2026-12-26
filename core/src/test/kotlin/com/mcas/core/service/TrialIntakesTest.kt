package com.mcas.core.service

import com.mcas.core.Rules.Trials.DOSE
import com.mcas.core.Rules.Trials.MEDICATION
import com.mcas.core.Rules.Trials.OMIT
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.store.Stored
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A trial with a medication stands beside the plan of the regular medication (ADR 0025): the intakes of a day follow from both. */
class TrialIntakesTest {
    private val zone = ZoneId.of("Europe/Berlin")

    private fun day(n: Int): LocalDate = LocalDate.of(2026, 11, 1).plusDays(n.toLong())

    private fun at(day: Int, time: String): Long = day(day).atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()

    private fun phase(from: Int, to: Int? = null, dose: Double? = 20.0, times: String = "08:00 22:00", everyDays: Int = 1, countsFrom: Long = 1, countsUntil: Long = 0) =
        Phase("phase$from", day(from), to?.let(::day), dose, times.split(" ").map(LocalTime::parse), everyDays = everyDays, countsFrom = countsFrom, countsUntil = countsUntil)

    /** Set up in the evening before its first day unless it says otherwise; [began] and [ended] during the first and the last day. */
    private fun trial(
        kind: String,
        from: Int,
        until: Int,
        dose: Double? = 40.0,
        times: String = "",
        everyDays: Int = 1,
        skipped: Set<Int> = emptySet(),
        created: Long = at(from - 1, "20:00"),
        id: String = "trial",
        began: Long? = null,
        ended: Long? = null,
        held: Boolean = false,
    ) = Trial(
        Stored(
            mapOf(
                "id" to id, "kind" to kind, "foodItemId" to null, "medicationDefId" to "med", "title" to null, "dose" to dose, "times" to clockJson(times.split(" ").filter { it.isNotEmpty() }.map(LocalTime::parse)),
                "everyDays" to everyDays.toLong(), "startDate" to day(from).toString(), "endDate" to day(until).toString(), "beginsAt" to began, "endsAt" to ended, "time" to null, "safetyConfirmedAt" to null, "held" to held,
                "skippedDates" to skipped.map { day(it).toString() }, "createdAt" to created, "updatedAt" to created,
            ),
            rev = 1, deleted = false, updatedBy = null, origin = null, foodIds = null,
        ),
    )

    private fun note(day: Int, time: String, taken: Boolean = false, dose: Double? = null) = IntakeException("note", day(day), LocalTime.parse(time), taken, dose, 7)

    private fun of(phases: List<Phase>, vararg trials: Trial, from: Int = 0, to: Int = 30, notes: List<IntakeException> = emptyList()) =
        StandingIntakes.of("med", phases, notes, day(from), day(to), zone, trials.toList())

    /** "08:00 20.0" for each intake of [n]. */
    private fun List<StandingIntakeDto>.on(n: Int) = filter { it.date == day(n).toString() }.map { "${it.time} ${it.dose}" }

    @Test
    fun `another dose on the days of the trial, and the plan before and after it`() {
        val intakes = of(listOf(phase(0)), trial(DOSE, 10, 14))
        assertEquals(listOf("08:00 20.0", "22:00 20.0"), intakes.on(9))
        for (n in 10..14) assertEquals(listOf("08:00 40.0", "22:00 40.0"), intakes.on(n))
        assertEquals(listOf("08:00 20.0", "22:00 20.0"), intakes.on(15))
        val tried = intakes.first { it.date == day(12).toString() }
        assertEquals(listOf("phase0", "trial", 40.0, true), listOf(tried.scheduleId, tried.trialId, tried.plannedDose, tried.taken))
        assertEquals(null, intakes.first().trialId)
        // At other times, in the rhythm of the plan.
        val evening = of(listOf(phase(0, everyDays = 2)), trial(DOSE, 10, 13, times = "18:00"))
        assertEquals(listOf(listOf("18:00 40.0"), emptyList(), listOf("18:00 40.0"), emptyList(), listOf("08:00 20.0", "22:00 20.0")), (10..14).map { evening.on(it) })
    }

    @Test
    fun `left out, or something new on top`() {
        val without = of(listOf(phase(0)), trial(OMIT, 10, 12, dose = null))
        assertEquals(listOf(2, 0, 0, 0, 2), (9..13).map { without.on(it).size })
        val new = of(emptyList(), trial(MEDICATION, 10, 14, dose = 300.0, times = "08:00 20:00", everyDays = 3))
        assertEquals(listOf(day(10), day(13)).map { "$it" }, new.map { it.date }.distinct())
        assertEquals(listOf("08:00 300.0", "20:00 300.0"), new.on(10))
        assertEquals("trial" to "trial", new.first().let { it.scheduleId to it.trialId })
        // Taken before, paused since: the plan stays as it is, and so does the pause.
        val paused = phase(0, 5, countsUntil = at(5, "12:00")).copy(paused = true)
        val again = of(listOf(paused, phase(20)), trial(MEDICATION, 10, 11, dose = 5.0, times = "21:00"))
        assertEquals(listOf("08:00 20.0"), again.on(5))
        assertEquals(listOf(emptyList(), listOf("21:00 5.0"), listOf("21:00 5.0"), emptyList()), (9..12).map { again.on(it) })
        assertEquals(2, again.on(20).size)
    }

    @Test
    fun `on a day without it the plan counts, as on any other day`() {
        val dose = of(listOf(phase(0)), trial(DOSE, 10, 14, times = "12:00", skipped = setOf(11)))
        assertEquals(listOf(listOf("12:00 40.0"), listOf("08:00 20.0", "22:00 20.0"), listOf("12:00 40.0")), (10..12).map { dose.on(it) })
        assertEquals(listOf("08:00 20.0", "22:00 20.0"), of(listOf(phase(0)), trial(OMIT, 10, 14, null, skipped = setOf(11))).on(11))
        assertEquals(emptyList(), of(emptyList(), trial(MEDICATION, 10, 14, times = "08:00", skipped = setOf(11))).on(11))
    }

    @Test
    fun `started during its first day, what was due before is as it always was`() {
        val noon = at(10, "12:00")
        val plan = listOf(phase(0))
        assertEquals(listOf("08:00 20.0", "22:00 40.0"), of(plan, trial(DOSE, 10, 12, began = noon)).on(10))
        assertEquals(listOf("08:00 20.0", "21:00 40.0"), of(plan, trial(DOSE, 10, 12, times = "07:00 21:00", began = noon)).on(10))
        assertEquals(listOf("07:00 40.0", "21:00 40.0"), of(plan, trial(DOSE, 10, 12, times = "07:00 21:00", began = noon)).on(11))
        assertEquals(listOf("08:00 20.0"), of(plan, trial(OMIT, 10, 12, null, began = noon)).on(10))
        assertEquals(emptyList(), of(emptyList(), trial(MEDICATION, 10, 12, times = "08:00", began = noon)).on(10))
        // None of its times is still to come: it begins tomorrow, and nothing that is due today gets lost.
        assertEquals(listOf("08:00 20.0", "22:00 20.0"), of(plan, trial(DOSE, 10, 12, times = "07:00", began = noon)).on(10))
        // What the person noted in the morning stays what it is, whatever is tried since.
        assertEquals(listOf("08:00 null", "22:00 40.0"), of(plan, trial(DOSE, 10, 12, began = noon), notes = listOf(note(10, "08:00"))).on(10))
        // A dose the plan does not know is none that was tried.
        assertEquals(listOf("08:00 null", "22:00 40.0"), of(listOf(phase(0, dose = null)), trial(DOSE, 10, 12, began = noon)).on(10))
        // Written down later, every day of it was one.
        assertEquals(listOf("08:00 40.0", "22:00 40.0"), of(plan, trial(DOSE, 10, 12, created = at(20, "12:00"))).on(10))
    }

    @Test
    fun `ended during its last day, what is due since then is as it always was`() {
        val noon = at(12, "12:00")
        val plan = listOf(phase(0))
        assertEquals(listOf("08:00 40.0", "22:00 20.0"), of(plan, trial(DOSE, 10, 12, ended = noon)).on(12))
        assertEquals(listOf("07:00 40.0", "22:00 20.0"), of(plan, trial(DOSE, 10, 12, times = "07:00 21:00", ended = noon)).on(12))
        assertEquals(listOf("22:00 20.0"), of(plan, trial(OMIT, 10, 12, null, ended = noon)).on(12))
        assertEquals(listOf("08:00 5.0"), of(emptyList(), trial(MEDICATION, 10, 12, 5.0, times = "08:00 20:00", ended = noon)).on(12))
        assertEquals(listOf("08:00 40.0", "22:00 40.0"), of(plan, trial(DOSE, 10, 12, ended = noon)).on(11))
        // Begun and ended on one day.
        assertEquals(listOf("08:00 20.0", "12:00 40.0", "22:00 20.0"), of(listOf(phase(0, times = "08:00 12:00 22:00")), trial(DOSE, 10, 10, began = at(10, "10:00"), ended = at(10, "13:00"))).on(10))
        // A moment on another day says nothing: a phone in another time zone, or days that were moved since.
        assertEquals(listOf("08:00 40.0", "22:00 40.0"), of(plan, trial(DOSE, 10, 12, ended = at(13, "00:30"))).on(12))
    }

    @Test
    fun `a trial only says how it is taken, not whether`() {
        val off = phase(0, 11, countsUntil = at(11, "12:00"))
        assertEquals(listOf(2, 1, 0), (10..12).map { of(listOf(off), trial(DOSE, 10, 14)).on(it).size })
        assertEquals(listOf(2, 1, 0), (10..12).map { of(listOf(off), trial(DOSE, 10, 14, times = "07:00 21:00")).on(it).size })
        assertEquals(emptyList(), of(listOf(phase(0, countsFrom = 0)), trial(DOSE, 10, 14, times = "12:00")), "whoever enters every intake enters these, too")
    }

    @Test
    fun `one right after the other, and two that got in each other's way`() {
        val back = of(listOf(phase(0)), trial(DOSE, 10, 12, id = "a"), trial(OMIT, 13, 14, null, id = "b"), trial(DOSE, 15, 16, 30.0, id = "c", skipped = setOf(16)))
        assertEquals(listOf(20.0, 40.0, null, 30.0, 20.0, 20.0), listOf(9, 12, 13, 15, 16, 17).map { n -> back.firstOrNull { it.date == day(n).toString() }?.dose })
        // Two devices without a connection: the one that begins later counts.
        val both = of(listOf(phase(0)), trial(DOSE, 10, 14, 40.0, id = "a"), trial(DOSE, 12, 16, 30.0, id = "b"))
        assertEquals(listOf(40.0, 40.0, 30.0, 30.0, 30.0), (10..14).map { n -> both.first { it.date == day(n).toString() }.dose })
    }

    @Test
    fun `whatever the plan, a trial changes its own days and no other`() {
        val random = Random(20)
        repeat(3000) {
            // One to four phases with gaps, changes and rhythms between them.
            var next = random.nextInt(5)
            val phases = (1..1 + random.nextInt(4)).map { i ->
                val from = next
                val to = from + random.nextInt(12)
                next = to + 1 + if (random.nextBoolean()) 0 else random.nextInt(4)
                phase(from, to.takeUnless { i == 4 }, dose = listOf(10.0, 20.0, null)[random.nextInt(3)], times = listOf("08:00 22:00", "12:00", "07:30 15:00 23:00")[random.nextInt(3)], everyDays = 1 + random.nextInt(3))
            }.distinctBy { it.start }
            val from = random.nextInt(25)
            val until = from + random.nextInt(8)
            val skipped = (from..until).filter { random.nextInt(4) == 0 }.toSet()
            val kind = listOf(DOSE, OMIT, MEDICATION)[random.nextInt(3)]
            val times = if (kind == MEDICATION || kind == DOSE && random.nextBoolean()) "09:00 21:00" else ""
            val trial = trial(kind, from, until, dose = 40.0.takeIf { kind != OMIT }, times = times, skipped = skipped)
            val plan = of(phases, to = 60)
            val tried = of(phases, trial, to = 60)
            for (n in 0..60) {
                val usual = plan.on(n)
                val expected = when {
                    n !in from..until || n in skipped -> usual
                    kind == OMIT -> emptyList()
                    kind == MEDICATION || times.isNotEmpty() && usual.isNotEmpty() -> listOf("09:00 40.0", "21:00 40.0")
                    else -> usual.map { it.substringBefore(' ') + " 40.0" }
                }
                assertEquals(expected, tried.on(n), "$kind $phases $from-$until without $skipped, day $n")
            }
        }
    }

    @Test
    fun `a day counts from the moment it is one`() {
        assertEquals(at(10, "12:00"), trial(DOSE, 10, 12, began = at(10, "12:00")).begins(zone))
        assertEquals(at(10, "00:00"), trial(DOSE, 10, 12).begins(zone))
        assertEquals(at(10, "00:00"), trial(DOSE, 10, 12, began = at(9, "20:00")).begins(zone), "it was moved since")
        assertEquals(listOf(at(13, "00:00"), at(12, "09:00")), listOf(null, at(12, "09:00")).map { trial(DOSE, 10, 12, ended = it).ends(zone) })
        assertEquals(at(13, "00:00"), trial(DOSE, 10, 12, ended = at(11, "09:00")).ends(zone), "it got another last day since")
        assertEquals(listOf(false, true), listOf(12, 13).map { trial(DOSE, 10, 12).isOver(day(it), zone) })
        assertEquals(listOf(true, false), listOf(12, 11).map { trial(DOSE, 10, 12, ended = at(it, "09:00")).isOver(day(12), zone) })
        assertTrue(trial(DOSE, 10, 12).isAhead(zone))
        assertEquals(listOf(false, false), listOf(at(10, "00:00"), at(11, "08:00")).map { trial(DOSE, 10, 12, created = it).isAhead(zone) })
    }
}
