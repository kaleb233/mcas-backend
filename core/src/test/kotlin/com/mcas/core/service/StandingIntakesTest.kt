package com.mcas.core.service

import com.mcas.core.api.StandingIntakeDto
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class StandingIntakesTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val start = LocalDate.of(2026, 11, 1)

    private fun at(date: LocalDate, time: String): Long = date.atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()

    private fun phase(times: String, start: LocalDate = this.start, end: LocalDate? = null, everyDays: Int = 1, countsFrom: Long = 1, countsUntil: Long = 0, dose: Double? = 10.0) =
        Phase("phase-$start", start, end, dose, times.split(" ").map(LocalTime::parse), everyDays = everyDays, countsFrom = countsFrom, countsUntil = countsUntil)

    private fun note(date: LocalDate, time: String, taken: Boolean = false, dose: Double? = null, rev: Long = 7) =
        IntakeException("note-$date-$time", date, LocalTime.parse(time), taken, dose, rev)

    private fun of(phases: List<Phase>, notes: List<IntakeException> = emptyList(), from: LocalDate = start, to: LocalDate = start) =
        StandingIntakes.of("med", phases, notes, from, to, zone)

    private fun List<StandingIntakeDto>.times() = map { "${it.date.takeLast(2)} ${it.time}" }

    @Test
    fun `every planned intake counts, from the moment it was set up`() {
        val phase = phase("08:00 22:00", countsFrom = at(start.plusDays(1), "12:00"))
        assertEquals(listOf("02 22:00", "03 08:00", "03 22:00"), of(listOf(phase), to = start.plusDays(2)).times())
        val first = of(listOf(phase), from = start.plusDays(1), to = start.plusDays(1)).single()
        assertEquals(at(start.plusDays(1), "22:00"), first.timestamp)
        assertEquals(StandingIntakeDto("med", "phase-2026-11-01", "2026-11-02", "22:00", first.timestamp, true, 10.0, 10.0, "22:00", 0), first)
        // A phase whose intakes are entered one by one has none.
        assertEquals(emptyList(), of(listOf(phase("08:00", countsFrom = 0))))
    }

    @Test
    fun `rhythm, end and the moment it was switched off`() {
        assertEquals(listOf("01 08:00", "04 08:00", "07 08:00"), of(listOf(phase("08:00", everyDays = 3)), to = start.plusDays(7)).times())
        assertEquals(listOf("01 08:00", "02 08:00"), of(listOf(phase("08:00", end = start.plusDays(1))), to = start.plusDays(7)).times())
        val off = phase("08:00 22:00", end = start.plusDays(1), countsUntil = at(start.plusDays(1), "12:00"))
        assertEquals(listOf("01 08:00", "01 22:00", "02 08:00"), of(listOf(off), to = start.plusDays(7)).times())
        // Two sides planned the same days: the later phase counts from its start on.
        val both = listOf(phase("08:00"), phase("22:00", start = start.plusDays(1)))
        assertEquals(listOf("01 08:00", "02 22:00"), of(both, to = start.plusDays(1)).times())
    }

    @Test
    fun `clock times follow the clock, also when it changes`() {
        // 25 October 2026: the hour from 2 to 3 comes twice; 28 March 2027: it does not come at all.
        val autumn = of(listOf(phase("02:30 22:00", start = LocalDate.of(2026, 10, 24))), from = LocalDate.of(2026, 10, 24), to = LocalDate.of(2026, 10, 25))
        assertEquals(25 * 60L, (autumn[3].timestamp - autumn[1].timestamp) / 60_000)
        val spring = of(listOf(phase("02:30 08:00", start = LocalDate.of(2027, 3, 28))), from = LocalDate.of(2027, 3, 28), to = LocalDate.of(2027, 3, 28))
        assertEquals(at(LocalDate.of(2027, 3, 28), "03:30"), spring[0].timestamp)
        assertEquals("02:30", spring[0].time)
    }

    @Test
    fun `what the person noted is what counts`() {
        val phases = listOf(phase("08:00 22:00"))
        val (morning, evening) = of(phases, listOf(note(start, "08:00", taken = true, dose = 20.0, rev = 5), note(start, "22:00", rev = 6)))
        assertEquals(listOf(true, 20.0, 10.0, "08:00", 5L), listOf(morning.taken, morning.dose, morning.plannedDose, morning.notedTime, morning.rev))
        assertEquals(listOf(false, null, 10.0, "22:00", 6L), listOf(evening.taken, evening.dose, evening.plannedDose, evening.notedTime, evening.rev))
        // As planned after all: there is a note to change, but nothing to tell.
        val reset = of(phases, listOf(note(start, "22:00", taken = true, rev = 8))).last()
        assertEquals(listOf(true, 10.0, 8L), listOf(reset.taken, reset.dose, reset.rev))
        // Another day or a time far off is not meant.
        assertEquals(listOf(true, true), of(phases, listOf(note(start.plusDays(1), "22:00"), note(start, "13:00"))).map { it.taken })
    }

    @Test
    fun `a note stays with its intake when the plan is corrected`() {
        fun left(times: String, vararg notes: IntakeException) = of(listOf(phase(times)), notes.toList()).filter { !it.taken }.map { it.time to it.notedTime }
        assertEquals(listOf("21:30" to "22:00"), left("08:00 21:30", note(start, "22:00")))
        // The nearest one, each note once; the exact time goes first.
        assertEquals(listOf("21:00" to "22:00"), left("18:30 21:00", note(start, "22:00")))
        assertEquals(listOf("22:00" to "22:00"), left("21:30 22:00", note(start, "22:00")))
        assertEquals(listOf("20:00" to "19:00", "22:00" to "22:00"), left("20:00 22:00", note(start, "22:00"), note(start, "19:00")))
        // One that says nothing (any more) is only for its own time.
        val reset = of(listOf(phase("21:30")), listOf(note(start, "22:00", taken = true, rev = 9))).single()
        assertEquals("21:30" to 0L, reset.notedTime to reset.rev)
    }
}
