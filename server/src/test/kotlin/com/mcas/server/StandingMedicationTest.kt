package com.mcas.server

import com.mcas.core.Ids
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.IntakeExceptionDto
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.service.WriteContext
import com.mcas.core.store.Tables
import com.mcas.server.analysis.AnalysisData
import com.mcas.server.analysis.Blocks
import com.mcas.server.api.ScheduleSuggestions
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The regular medication as the server keeps it (ADR 0023). What the plan functions do is in core's SchedulePlanTest. */
class StandingMedicationTest {
    private val zone = ZoneId.of("Europe/Berlin")

    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    /** Runs [block] with a clock on 20 November 2026, noon, and a medication. */
    private fun withMedication(block: (Services, TestClock, String) -> Unit) {
        val clock = TestClock(at("2026-11-20", "12:00"))
        withServices(clock) { services, _ ->
            block(services, clock, services.entries.createMedicationDef(MedicationDefInput("Cetirizin", "mg", 10.0, kind = "H1")).id)
        }
    }

    private fun Services.day(date: String) = days.detail(date).standing.map { "${it.time} ${if (it.taken) it.dose else "-"}" }

    private fun List<ScheduleDto>.days() = map { "${it.startDate}..${it.endDate ?: ""} ${it.dose}${if (it.paused) " paused" else ""}" }

    private fun Services.rev(medication: String) = schedules.list().filter { it.medicationDefId == medication }.maxOf { it.rev }

    @Test
    fun `from the moment it is set up every planned intake counts, and only the plan is stored`() = withMedication { services, clock, medication ->
        val phase = services.schedules.create(ScheduleInput(medication, "2026-10-01", null, 10.0, times = listOf("22:00", "08:00"), countsFrom = clock.now()))
        assertEquals(listOf("08:00", "22:00") to 2, phase.times to phase.timesPerDay)
        assertEquals(emptyList(), services.day("2026-11-19"))
        assertEquals(listOf("22:00 10.0"), services.day("2026-11-20"), "the evening is still to come and shown already")
        assertEquals(listOf("08:00 10.0", "22:00 10.0"), services.day("2026-11-21"))
        assertEquals(emptyList(), services.days.detail("2026-11-20").medications)
        assertEquals(emptyList(), services.days.summaries("2026-11-01", "2026-11-30"), "a plan makes no day one with data")
        // What led up to a reaction has what was due by now.
        clock.advance(24 * 3_600_000)
        val timeline = services.days.timeline(at("2026-11-20", "00:00"), at("2026-11-22", "00:00"))
        assertEquals(listOf(at("2026-11-20", "22:00"), at("2026-11-21", "08:00")), timeline.standing.map { it.timestamp })
    }

    @Test
    fun `an intake that went differently`() = withMedication { services, clock, medication ->
        services.schedules.create(ScheduleInput(medication, "2026-11-01", null, 10.0, times = listOf("08:00", "22:00"), countsFrom = at("2026-11-01", "00:00")))
        val skipped = services.schedules.note(IntakeExceptionInput(medication, "2026-11-19", "22:00", taken = false, dose = 5.0, baseRev = 0))
        assertEquals(Triple(Ids.intakeId(medication, "2026-11-19", "22:00"), false, null), Triple(skipped.id, skipped.taken, skipped.dose))
        assertEquals(listOf("08:00 10.0", "22:00 -"), services.day("2026-11-19"))
        assertEquals(listOf("2026-11-19" to listOf(medication)), services.days.summaries("2026-11-01", "2026-11-30").map { it.date to it.skippedMedicationIds })
        assertApiError(409, "stale") { services.schedules.note(IntakeExceptionInput(medication, "2026-11-19", "22:00", taken = true, baseRev = 0)) }
        val less = services.schedules.note(IntakeExceptionInput(medication, "2026-11-19", "22:00", taken = true, dose = 5.0, baseRev = skipped.rev))
        assertEquals(listOf("08:00 10.0", "22:00 5.0"), services.day("2026-11-19"))
        val again = WriteContext.within(WriteContext("device:phone", merge = true)) {
            services.schedules.note(IntakeExceptionInput(medication, "2026-11-19", "22:00", taken = true, dose = 5.0, baseRev = less.rev))
        }
        assertEquals(less, again, "the same again from the app writes nothing")
        // As planned after all: the row stays, there is nothing to tell.
        services.schedules.note(IntakeExceptionInput(medication, "2026-11-19", "22:00", taken = true, baseRev = less.rev))
        assertEquals(listOf("08:00 10.0", "22:00 10.0"), services.day("2026-11-19"))
        assertEquals(emptyList(), services.days.summaries("2026-11-01", "2026-11-30"))
        assertApiError(400, "validation") { services.schedules.note(IntakeExceptionInput(medication, "2026-11-19", "9:00", taken = true, baseRev = 0)) }
        assertApiError(400, "validation") { services.schedules.note(IntakeExceptionInput("nope", "2026-11-19", "22:00", taken = true, baseRev = 0)) }
        clock.advance()
    }

    @Test
    fun `off, off until a day, and on again`() = withMedication { services, clock, medication ->
        val created = services.schedules.create(ScheduleInput(medication, "2026-11-01", "2026-12-10", 10.0, times = listOf("08:00", "13:00", "22:00"), countsFrom = at("2026-11-01", "00:00")))
        val off = services.schedules.stop(medication, ScheduleStopInput(created.rev))
        assertEquals(listOf("2026-11-01..2026-11-20 10.0 paused"), off.days())
        assertEquals(listOf("08:00 10.0"), services.day("2026-11-20"))
        assertApiError(409, "stale") { services.schedules.stop(medication, ScheduleStopInput(created.rev, resumeOn = "2026-11-25")) }
        assertApiError(400, "validation") { services.schedules.stop(medication, ScheduleStopInput(services.rev(medication), resumeOn = "2026-11-20")) }
        assertApiError(400, "validation") { services.schedules.stop(medication, ScheduleStopInput(services.rev(medication), resumeOn = "2026-11-25", ended = true)) }

        // Two hours later it is on again as if nothing had happened, but what was due meanwhile was not taken.
        clock.advance(2 * 3_600_000)
        val on = services.schedules.resume(medication, ScheduleResumeInput(services.rev(medication)))
        assertEquals(listOf("2026-11-01..2026-12-10 10.0"), on.days(), "the end that was planned is known from its history")
        assertEquals(created.id, on.single().id)
        assertEquals(listOf("08:00 10.0", "13:00 -", "22:00 10.0"), services.day("2026-11-20"))

        // Off for some days, on again earlier than planned.
        val until = services.schedules.stop(medication, ScheduleStopInput(services.rev(medication), resumeOn = "2026-11-27"))
        assertEquals(listOf("2026-11-01..2026-11-20 10.0", "2026-11-27..2026-12-10 10.0"), until.days())
        assertEquals(emptyList(), services.day("2026-11-26"))
        assertEquals(3, services.day("2026-11-27").size)
        clock.advance(3 * 24 * 3_600_000L)
        val early = services.schedules.resume(medication, ScheduleResumeInput(services.rev(medication)))
        assertEquals(listOf("2026-11-01..2026-11-20 10.0", "2026-11-23..2026-12-10 10.0"), early.days())
        assertEquals(listOf("22:00 10.0"), services.day("2026-11-23"), "14:00 is over")
        assertEquals(until.last().id, early.last().id)

        // Over for good.
        val ended = services.schedules.stop(medication, ScheduleStopInput(services.rev(medication), ended = true))
        assertEquals(listOf(false, false), ended.map { it.paused })
        assertApiError(404, "not_found") { services.schedules.stop("nope", ScheduleStopInput(1)) }
    }

    @Test
    fun `a call whose answer got lost can be repeated`() = withMedication { services, clock, medication ->
        val phase = services.schedules.create(ScheduleInput(medication, "2026-11-01", null, 10.0, times = listOf("22:00"), countsFrom = 1_790_000_000_000))
        val stop = ScheduleStopInput(phase.rev, resumeOn = "2026-11-27", at = clock.now(), newId = Ids.newId())
        val first = services.schedules.stop(medication, stop)
        clock.advance(60_000)
        assertEquals(first, services.schedules.stop(medication, stop))
        assertEquals(stop.newId, first.last().id)
        val resume = ScheduleResumeInput(services.rev(medication), at = clock.now())
        val on = services.schedules.resume(medication, resume)
        assertEquals(on, services.schedules.resume(medication, resume))
        val change = ScheduleChangeInput("2026-11-25", 20.0, until = "2026-11-28", baseRev = on.single().rev, newId = Ids.newId(), returnId = Ids.newId())
        val changed = services.schedules.change(phase.id, change)
        assertEquals(changed, services.schedules.change(phase.id, change))
        assertEquals(listOf("2026-11-01..2026-11-24 10.0", "2026-11-25..2026-11-28 20.0", "2026-11-29.. 10.0"), services.schedules.list().days())
        assertEquals(listOf(phase.id, change.newId, change.returnId), services.schedules.list().map { it.id })
        assertEquals(listOf("22:00"), changed.times, "times that are not named stay")
        assertApiError(409, "id_conflict") { services.schedules.change(phase.id, change.copy(dose = 30.0)) }
        assertApiError(400, "validation") { services.schedules.change(phase.id, change.copy(until = "2026-11-24", newId = null)) }
    }

    @Test
    fun `a client that does not know the new fields leaves them alone`() = withMedication { services, clock, medication ->
        val phase = services.schedules.create(
            ScheduleInput(medication, "2026-11-01", null, 10.0, times = listOf("08:00"), everyDays = 2, countsFrom = clock.now()),
        )
        val edited = services.schedules.update(phase.id, ScheduleInput(medication, "2026-11-01", null, 20.0, 1, 7, "abends", phase.rev))
        assertEquals(listOf(phase.times, phase.everyDays, phase.countsFrom, 20.0), listOf(edited.times, edited.everyDays, edited.countsFrom, edited.dose))
        val cleared = services.schedules.update(phase.id, ScheduleInput(medication, "2026-11-01", null, 20.0, 3, baseRev = edited.rev, times = emptyList(), everyDays = 1, countsFrom = 0))
        assertEquals(listOf(emptyList<String>(), 1, 0L, 3), listOf(cleared.times, cleared.everyDays, cleared.countsFrom, cleared.timesPerDay))
        for (bad in listOf(listOf("24:00"), listOf("8:00"), listOf("08:00:30"), listOf("morgens"), List(25) { "%02d:%02d".format(it % 24, it) })) {
            assertApiError(400, "validation") { services.schedules.update(phase.id, ScheduleInput(medication, "2026-11-01", baseRev = cleared.rev, times = bad)) }
        }
        assertApiError(400, "validation") { services.schedules.update(phase.id, ScheduleInput(medication, "2026-11-01", baseRev = cleared.rev, everyDays = 0)) }
        assertApiError(400, "validation") { services.schedules.update(phase.id, ScheduleInput(medication, "2026-11-01", baseRev = cleared.rev, countsFrom = 5)) }
    }

    @Test
    fun `deleting a phase takes along what was noted about its days`() = withMedication { services, _, medication ->
        fun phase(from: String, to: String?) = services.schedules.create(ScheduleInput(medication, from, to, 10.0, times = listOf("22:00"), countsFrom = 1_790_000_000_000))
        val first = phase("2026-11-01", "2026-11-10")
        val second = phase("2026-11-11", null)
        for (date in listOf("2026-11-05", "2026-11-15")) services.schedules.note(IntakeExceptionInput(medication, date, "22:00", taken = false, baseRev = 0))
        val catalog = { services.entries.catalog().medications.single { it.id == medication } }
        services.schedules.delete(second.id, second.rev)
        fun notes() = services.db.read { conn -> services.store.list(conn, Tables.intakeExceptions, "deleted = 0").map { it.data["date"] } }
        assertEquals(listOf<Any?>("2026-11-05"), notes())
        assertApiError(409, "in_use") { services.entries.delete(Tables.medicationDefs, medication, catalog().rev) }
        services.schedules.delete(first.id, first.rev)
        assertEquals(emptyList(), notes())
        services.entries.delete(Tables.medicationDefs, medication, catalog().rev)
    }

    @Test
    fun `suggestions name the usual times`() {
        fun times(perDay: Int?, vararg days: List<Int>) = ScheduleSuggestions.usualTimes(days.toList(), perDay)
        assertEquals(listOf("08:00", "22:00"), times(2, listOf(475, 1310), listOf(482, 1325), listOf(490, 1318), listOf(480)))
        assertEquals(listOf("00:00"), times(1, listOf(1435), listOf(1436), listOf(1439)))
        assertEquals(emptyList(), times(1, listOf(300), listOf(1200), listOf(700), listOf(60)), "no usual time")
        assertEquals(emptyList(), times(2, listOf(480)), "never that often")
        assertEquals(emptyList(), times(null))
    }

    @Test
    fun `the analysis knows the plan but no day is observed for it`() = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        fun load() = services.db.read { AnalysisData.load(it, zone, LocalDate.parse("2026-07-24"), LocalDate.parse("2026-11-29"), Long.MAX_VALUE) }
        val medication = services.entries.createMedicationDef(MedicationDefInput("Desloratadin", "mg", 5.0)).id
        val before = load()
        services.schedules.create(ScheduleInput(medication, "2026-07-24", null, 5.0, times = listOf("22:00"), countsFrom = 1_780_000_000_000))
        services.schedules.note(IntakeExceptionInput(medication, "2026-11-25", "22:00", taken = false, baseRev = 0))
        val after = load()
        assertEquals(before.observed.toList(), after.observed.toList())
        assertEquals(before.meds, after.meds)
        assertFalse(after.isObserved(124), "nothing was entered on 25 November")
        assertEquals(Blocks.compute(before).map { it.start }, Blocks.compute(after).map { it.start }, "it was taken all the time")
    }

    @Test
    fun `adherence of a standing medication counts what was left out`() = withMedication { services, clock, medication ->
        val phase = services.schedules.create(ScheduleInput(medication, "2026-11-01", null, 10.0, times = listOf("08:00", "22:00"), countsFrom = at("2026-11-10", "12:00")))
        val other = services.entries.createMedicationDef(MedicationDefInput("Ibuprofen", "mg")).id
        fun entry(id: String, date: String, time: String) = services.entries.createMedicationEntry(MedicationEntryInput(date, at(date, time), id, 10.0))
        // Before it was set up: some days were logged, but that says nothing about this medication.
        entry(other, "2026-11-03", "09:00")
        entry(medication, "2026-11-04", "22:00")
        entry(medication, "2026-11-10", "08:00")
        // An extra one, and one left out and made up for later.
        entry(medication, "2026-11-12", "15:00")
        for (date in listOf("2026-11-13", "2026-11-14")) services.schedules.note(IntakeExceptionInput(medication, date, "08:00", taken = false, baseRev = 0))
        entry(medication, "2026-11-14", "10:30")
        val adherence = services.analysis.therapy().adherence.single { it.scheduleId == phase.id }
        // 10 November: the evening; 11 to 19: two a day; the 20th until noon: one.
        assertEquals(20, adherence.planned)
        assertEquals(listOf(19, 1, 18, 2), listOf(adherence.taken, adherence.extra, adherence.assumed, adherence.skipped))
        assertEquals(0.95, adherence.ratio)
        assertEquals(11 to 9, adherence.loggedDays to adherence.unloggedDays)
        assertEquals(listOf(false, false, true), listOf("2026-11-03", "2026-11-04", "2026-11-10").map { date -> adherence.days.single { it.date == date }.logged })
        clock.advance()
    }

    @Test
    fun `over http, with the merge mode of the app`() {
        val clock = TestClock(at("2026-11-20", "12:00"))
        apiTest(clock) { client, services ->
            val medication = services.entries.createMedicationDef(MedicationDefInput("Cetirizin", "mg", 10.0)).id
            val created = client.post("/api/medication-schedules") {
                contentType(ContentType.Application.Json)
                setBody(ScheduleInput(medication, "2026-11-01", null, 10.0, times = listOf("08:00", "22:00"), countsFrom = at("2026-11-15", "00:00")))
            }.body<ScheduleDto>()
            val noted = client.put("/api/intake-exceptions") {
                contentType(ContentType.Application.Json)
                headers.append("X-Mcas-Merge", "fields")
                setBody(IntakeExceptionInput(medication, "2026-11-20", "08:00", taken = false, baseRev = 0))
            }
            assertEquals(HttpStatusCode.OK, noted.status)
            val stale = client.put("/api/intake-exceptions") {
                contentType(ContentType.Application.Json)
                headers.append("X-Mcas-Merge", "fields")
                setBody(IntakeExceptionInput(medication, "2026-11-20", "08:00", taken = true, dose = 5.0, baseRev = 0))
            }
            assertEquals(HttpStatusCode.Conflict, stale.status, "taken and dose belong together and are never merged")
            val intakes = client.get("/api/days/2026-11-20").body<DayDetailDto>().standing
            assertEquals(listOf(false, true) to noted.body<IntakeExceptionDto>().rev, intakes.map { it.taken } to intakes.first().rev)

            val off = client.post("/api/medications/$medication/stop") {
                contentType(ContentType.Application.Json)
                setBody(ScheduleStopInput(created.rev, resumeOn = "2026-11-25"))
            }
            assertEquals(HttpStatusCode.OK, off.status)
            assertEquals(listOf("2026-11-20", null), off.body<List<ScheduleDto>>().map { it.endDate })
            val on = client.post("/api/medications/$medication/resume") {
                contentType(ContentType.Application.Json)
                setBody(ScheduleResumeInput(off.body<List<ScheduleDto>>().maxOf { it.rev }))
            }
            assertNull(on.body<List<ScheduleDto>>().single().endDate)
            assertTrue(client.get("/api/medication-schedules/suggestions").body<List<ScheduleSuggestionDto>>().isEmpty())
        }
    }
}
