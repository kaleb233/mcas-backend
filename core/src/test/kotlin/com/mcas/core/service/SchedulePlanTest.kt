package com.mcas.core.service

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchedulePlanTest {
    private val zone = ZoneId.of("Europe/Berlin")

    /** 1 November 2026 plus [n] days; the plans here start on day 0. */
    private fun day(n: Int): LocalDate = LocalDate.of(2026, 11, 1).plusDays(n.toLong())

    private fun at(day: Int, time: String): Long = day(day).atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()

    private fun phase(
        id: String?, from: Int, to: Int? = null, dose: Double = 10.0, times: String = "08:00 22:00", everyDays: Int = 1, countsFrom: Long = 1,
        countsUntil: Long = 0, paused: Boolean = false,
    ) = Phase(
        id, day(from), to?.let(::day), dose, times.split(" ").filter { it.isNotEmpty() }.map(LocalTime::parse), everyDays = everyDays,
        countsFrom = countsFrom, countsUntil = countsUntil, paused = paused,
    )

    private fun stop(phases: List<Phase>, at: Long, resumeOn: Int? = null, ended: Boolean = false, plannedEnd: Int? = null) =
        SchedulePlan.stop(phases, at, resumeOn?.let(::day), ended, zone, plannedEnd?.let(::day))

    private fun resume(phases: List<Phase>, at: Long, plannedEnd: Int? = null) = SchedulePlan.resume(phases, at, zone, plannedEnd?.let(::day))

    // ---- Off -----------------------------------------------------------------------------

    @Test
    fun `switched off in the middle of a day, the intakes before still count`() {
        val on = listOf(phase("a", 0))
        val noon = at(10, "12:00")
        val off = assertNotNull(stop(on, noon))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon, paused = true)), off)
        assertEquals(listOf("08:00"), off.single().counting(day(10), zone).map { it.first.toString() })
        // Before the first intake of the day, or on a day without one, yesterday was the last day.
        assertEquals(listOf(phase("a", 0, 9, countsUntil = at(10, "07:00"), paused = true)), stop(on, at(10, "07:00")))
        assertEquals(listOf(phase("a", 0, 8, everyDays = 2, countsUntil = at(9, "23:00"), paused = true)), stop(listOf(phase("a", 0, everyDays = 2)), at(9, "23:00")))
        // Without clock times nobody can say, so the day counts.
        assertEquals(day(10), stop(listOf(phase("a", 0, times = "")), at(10, "07:00"))!!.single().end)
        // Never before it began.
        assertEquals(phase("a", 0, 0, countsUntil = at(0, "07:00"), paused = true), stop(on, at(0, "07:00"))!!.single())
        assertEquals(phase("a", 0, 10, countsUntil = noon), stop(on, noon, ended = true)!!.single())
    }

    @Test
    fun `it comes back by itself on the day named`() {
        val noon = at(10, "12:00")
        val off = assertNotNull(stop(listOf(phase("a", 0)), noon, resumeOn = 14))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon), phase(null, 14)), off)
        // A trial keeps its end; when that is over by then, there is nothing to come back.
        assertEquals(phase(null, 14, 20), stop(listOf(phase("a", 0, 20)), noon, resumeOn = 14)!!.last())
        assertNull(stop(listOf(phase("a", 0, 12)), noon, resumeOn = 14))
        // Another dose was planned from day 12 on: that is the one it comes back with.
        val planned = listOf(phase("a", 0, 11), phase("b", 12, dose = 20.0))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon), phase("b", 14, dose = 20.0)), stop(planned, noon, resumeOn = 14))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon), phase(null, 11, 11), phase("b", 12, dose = 20.0)), stop(planned, noon, resumeOn = 11))
    }

    @Test
    fun `off until further notice, nothing planned starts on its own`() {
        val noon = at(10, "12:00")
        val planned = listOf(phase("a", 0, 11), phase("b", 12, 14, dose = 20.0), phase("c", 15))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon, paused = true)), stop(planned, noon))
    }

    @Test
    fun `what is off can get another day to come back, or end`() {
        val noon = at(10, "12:00")
        val off = listOf(phase("a", 0, 10, countsUntil = noon), phase("b", 14))
        val later = at(12, "09:00")
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon), phase("b", 20)), stop(off, later, resumeOn = 20))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon), phase("b", 13)), stop(off, later, resumeOn = 13))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon, paused = true)), stop(off, later))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon)), stop(off, later, ended = true))
        // Off without a day so far.
        val paused = listOf(phase("a", 0, 10, countsUntil = noon, paused = true))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = noon), phase(null, 20)), stop(paused, later, resumeOn = 20))
        assertEquals(phase(null, 20, 25), stop(paused, later, resumeOn = 20, plannedEnd = 25)!!.last())
        assertEquals(phase(null, 20), stop(paused, later, resumeOn = 20, plannedEnd = 15)!!.last())
        // Only planned so far: there is nothing to switch off.
        assertNull(stop(listOf(phase("a", 12)), noon))
        assertNull(stop(emptyList(), noon))
    }

    // ---- On ------------------------------------------------------------------------------

    @Test
    fun `switched on again it goes on with what it was`() {
        val paused = listOf(phase("a", 0, 10, countsUntil = at(10, "12:00"), paused = true))
        val on = resume(paused, at(13, "09:00"))
        assertEquals(listOf(phase("a", 0, 10, countsUntil = at(10, "12:00")), phase(null, 13, countsFrom = at(13, "09:00"))), on)
        assertEquals(listOf("22:00"), on.last().counting(day(13), zone).map { it.first.toString() })
        // After the last intake of the day it starts tomorrow.
        assertEquals(phase(null, 14, countsFrom = at(13, "23:00")), resume(paused, at(13, "23:00")).last())
        // A trial ends when it was going to, unless that is over.
        assertEquals(day(15), resume(paused, at(13, "09:00"), plannedEnd = 15).last().end)
        assertNull(resume(paused, at(13, "09:00"), plannedEnd = 12).last().end)
        // A phase whose intakes are entered one by one stays one.
        val classic = listOf(phase("a", 0, 10, times = "", countsFrom = 0, countsUntil = at(10, "12:00"), paused = true))
        assertEquals(phase(null, 13, times = "", countsFrom = 0), resume(classic, at(13, "23:00")).last())
        // One that ended long ago can start again, too.
        assertEquals(phase(null, 13, countsFrom = at(13, "09:00")), resume(listOf(phase("a", 0, 10)), at(13, "09:00")).last())
    }

    @Test
    fun `what was to come back later comes back now`() {
        val off = listOf(phase("a", 0, 10, countsUntil = at(10, "12:00")), phase("b", 20, 30, dose = 20.0), phase("c", 31))
        val on = resume(off, at(13, "09:00"))
        assertEquals(listOf(off[0], phase("b", 13, 30, dose = 20.0, countsFrom = at(13, "09:00")), off[2]), on)
        // Planned for later and started today.
        assertEquals(listOf(phase("a", 13, countsFrom = at(13, "09:00"))), resume(listOf(phase("a", 20)), at(13, "09:00")))
    }

    @Test
    fun `on the same day switching off is taken back`() {
        val on = listOf(phase("a", 0, 20))
        val off = stop(on, at(10, "12:00"))!!
        val again = resume(off, at(10, "15:00"), plannedEnd = 20)
        assertEquals(on, again)
        assertEquals(emptyList(), missed(off, again, at(10, "15:00")))
        // What was due meanwhile was not taken.
        val short = resume(stop(on, at(10, "07:00"))!!, at(10, "09:00"), plannedEnd = 20)
        assertEquals(on, short)
        assertEquals(listOf(day(10) to LocalTime.of(8, 0)), missed(stop(on, at(10, "07:00"))!!, short, at(10, "09:00")))
        // Also when it would have come back by itself later, or something else is planned next.
        assertEquals(listOf(phase("a", 0)), resume(listOf(phase("a", 0, 10, countsUntil = at(10, "12:00")), phase("b", 14)), at(10, "15:00")))
        assertEquals(
            listOf(phase("a", 0, 13), phase("b", 14, dose = 20.0)),
            resume(listOf(phase("a", 0, 10, countsUntil = at(10, "12:00")), phase("b", 14, dose = 20.0)), at(10, "15:00")),
        )
        // The day after it is a new phase.
        assertEquals(2, resume(off, at(11, "07:00")).size)
    }

    /** What was due while it was off, if switching it on again made one phase of it. */
    private fun missed(before: List<Phase>, after: List<Phase>, at: Long): List<Pair<LocalDate, LocalTime>> {
        val off = SchedulePlan.offSince(before, after) ?: return emptyList()
        val day = SchedulePlan.date(off, zone)
        return after.flatMap { it.counting(day, zone) }.filter { (_, time) -> time in off until at }.map { (time, _) -> day to time }
    }

    // ---- Changes -------------------------------------------------------------------------

    @Test
    fun `another dose for good or for a while`() {
        val on = listOf(phase("a", 0))
        val more = phase(null, 0, dose = 20.0)
        assertEquals(listOf(phase("a", 0, 9), phase(null, 10, dose = 20.0)), SchedulePlan.change(on, day(10), null, more))
        assertEquals(listOf(phase("a", 0, 9), phase(null, 10, 14, dose = 20.0), phase(null, 15)), SchedulePlan.change(on, day(10), day(14), more))
        // From the first day on the phase itself changes.
        assertEquals(listOf(phase("a", 0, 4, dose = 20.0), phase(null, 5)), SchedulePlan.change(on, day(0), day(4), more))
        // A trial with an end keeps it, whatever comes after stays.
        val trial = listOf(phase("a", 0, 20), phase("b", 21, dose = 5.0))
        assertEquals(listOf(phase("a", 0, 9), phase(null, 10, 20, dose = 20.0), trial[1]), SchedulePlan.change(trial, day(10), null, more))
        assertEquals(listOf(phase("a", 0, 9), phase(null, 10, 20, dose = 20.0), trial[1]), SchedulePlan.change(trial, day(10), day(20), more))
        // Beyond the end the later phases give way.
        assertEquals(listOf(phase("a", 0, 9), phase(null, 10, 25, dose = 20.0), phase("b", 26, dose = 5.0)), SchedulePlan.change(trial, day(10), day(25), more))
        // Nothing is taken then.
        assertNull(SchedulePlan.change(listOf(phase("a", 0, 5)), day(10), null, more))
        assertNull(SchedulePlan.change(listOf(phase("a", 0, 5, countsUntil = at(5, "12:00"))), day(5), null, more))
    }

    @Test
    fun `a change keeps the rhythm`() {
        val weekly = listOf(phase("a", 0, everyDays = 7))
        val more = phase(null, 0, dose = 20.0, everyDays = 7)
        val changed = assertNotNull(SchedulePlan.change(weekly, day(10), day(16), more))
        assertEquals(listOf(phase("a", 0, 13, everyDays = 7), phase(null, 14, 16, dose = 20.0, everyDays = 7), phase(null, 21, everyDays = 7)), changed)
        // There is no intake to change between two of them.
        assertNull(SchedulePlan.change(weekly, day(10), day(12), more))
        // Another rhythm starts right away.
        assertEquals(listOf(phase("a", 0, 9, everyDays = 7), phase(null, 10)), SchedulePlan.change(weekly, day(10), null, phase(null, 0)))
    }

    @Test
    fun `overlapping phases of two sides are put in order`() {
        assertEquals(listOf(phase("a", 0, 4), phase("b", 5)), SchedulePlan.untangle(listOf(phase("b", 5), phase("a", 0))))
        assertEquals(listOf(phase("b", 0, 9), phase("c", 10)), SchedulePlan.untangle(listOf(phase("a", 0), phase("b", 0, 9), phase("c", 10))))
    }

    // ---- Everything together -------------------------------------------------------------

    /**
     * Random plans and random things to do, one after the other. Whatever a person does, phases never overlap, doing the
     * same again changes nothing, and what counted before that moment stays exactly as it was.
     */
    @Test
    fun `nothing changes what has counted before`() {
        for (seed in 0L until 3000) {
            val random = Random(seed)
            var ids = 0
            fun named(phases: List<Phase>) = phases.map { if (it.id == null) it.copy(id = "p${++ids}") else it }
            fun plan() = phase(
                null, 0, dose = 5.0 + random.nextInt(4), times = listOf("08:00", "08:00 22:00", "22:00", "06:00 12:00 18:00")[random.nextInt(4)],
                everyDays = listOf(1, 1, 1, 2, 7)[random.nextInt(5)],
            )
            var phases = named(listOf(plan().copy(end = if (random.nextInt(3) == 0) day(5 + random.nextInt(40)) else null)))
            var plannedEnd: LocalDate? = null
            val leftOut = HashSet<Pair<LocalDate, LocalTime>>()
            fun counted(before: Long): Map<Pair<LocalDate, LocalTime>, Double?> = (0..80).flatMap { n ->
                phases.flatMap { phase -> phase.counting(day(n), zone).filter { it.second < before }.map { (day(n) to it.first) to phase.dose } }
            }.filter { it.first !in leftOut }.toMap()

            var now = at(0, "05:00")
            val story = ArrayList<String>()
            repeat(12) {
                now += (random.nextInt(4) * 86_400_000L + random.nextInt(24) * 3_600_000L + 60_000L)
                val today = SchedulePlan.date(now, zone)
                val before = counted(now)
                val old = phases
                var firstDay = today.plusDays(1)
                var again: ((List<Phase>) -> List<Phase>?)? = null
                val what = random.nextInt(4)
                when (what) {
                    0 -> {
                        val resumeOn = today.plusDays(1L + random.nextInt(10)).takeIf { random.nextBoolean() }
                        val ended = resumeOn == null && random.nextBoolean()
                        if (SchedulePlan.running(phases, today) != null) plannedEnd = SchedulePlan.running(phases, today)!!.end
                        again = { SchedulePlan.stop(it, now, resumeOn, ended, zone, plannedEnd) }
                        story += "$today off until $resumeOn, ended $ended"
                    }
                    1 -> {
                        again = { SchedulePlan.resume(it, now, zone, plannedEnd) }
                        story += "$today on"
                    }
                    else -> {
                        val from = today.plusDays(random.nextInt(6).toLong())
                        val until = from.plusDays(random.nextInt(8).toLong()).takeIf { random.nextBoolean() }
                        firstDay = from
                        val to = plan()
                        phases = SchedulePlan.change(phases, from, until, to) ?: phases
                        story += "$today ${to.dose} from $from to $until"
                    }
                }
                again?.invoke(phases)?.let { phases = named(it) }
                phases = named(phases)
                fun message(text: String) = "seed $seed: $text\n  ${story.joinToString("\n  ")}\n  before ${old.joinToString("\n         ")}\n  after  ${phases.joinToString("\n         ")}"
                leftOut += missed(old, phases, now)
                again?.let { act -> assertEquals(phases, act(phases) ?: phases, message("doing it again is something else")) }
                for ((a, b) in phases.zipWithNext()) assertTrue(a.end != null && a.end < b.start, message("they overlap"))
                assertTrue(phases.all { it.end == null || it.end >= it.start }, message("a phase without a day"))
                assertEquals(phases, SchedulePlan.untangle(phases), message("not in order"))
                val limit = minOf(now, firstDay.atStartOfDay(zone).toInstant().toEpochMilli())
                val after = counted(limit)
                assertEquals(before.filterKeys { (date, time) -> date.atTime(time).atZone(zone).toInstant().toEpochMilli() < limit }, after, message("the past is another"))
            }
        }
    }
}
