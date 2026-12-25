package com.mcas.server

import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.AttachmentDto
import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.DoctorReportDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.LabResultInput
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.StandTestInput
import com.mcas.core.api.StandTestReadingDto
import com.mcas.core.api.SymptomEntryInput
import com.mcas.server.api.UploadParams
import com.mcas.core.api.VitalInput
import com.mcas.core.store.Seeds
import com.mcas.core.store.query
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReportTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    private fun png(): ByteArray {
        val image = BufferedImage(60, 40, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color(0xD0, 0x50, 0x50)
        g.fillRect(0, 0, 60, 40)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private val pdf = "%PDF-1.4\n1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n2 0 obj << /Type /Pages /Kids [] /Count 0 >> endobj\ntrailer << /Root 1 0 R >>\n%%EOF\n"
        .toByteArray()

    private fun maxRev(services: Services) = services.db.read { conn -> conn.query("SELECT COALESCE(MAX(rev), 0) FROM change_log") { it.getLong(1) }.first() }

    @Test
    fun `the standing medication is counted as planned, and what was left out is named`() {
        val clock = TestClock(at("2026-11-30", "12:00"))
        withServices(clock) { services, _ ->
            fun medication(name: String) = services.entries.createMedicationDef(MedicationDefInput(name = name, unit = "mg")).id
            val taken = medication("Cetirizin")
            val stopped = medication("Famotidin")
            for (id in listOf(taken, stopped)) {
                services.schedules.create(ScheduleInput(id, "2026-10-01", null, 10.0, times = listOf("08:00", "22:00"), countsFrom = at("2026-11-21", "00:00")))
            }
            services.schedules.note(IntakeExceptionInput(taken, "2026-11-25", "22:00", taken = false, baseRev = 0))
            services.entries.createMedicationEntry(MedicationEntryInput("2026-11-22", at("2026-11-22", "15:00"), taken, 10.0))
            val off = services.schedules.list().single { it.medicationDefId == stopped }
            services.schedules.stop(stopped, ScheduleStopInput(off.rev, ended = true))

            val report = services.reports.doctor("2026-11-01", "2026-11-30")
            // 21 to 29 November two a day, the 30th until noon one; one left out, one on top.
            val use = report.medications.single { it.medicationDefId == taken }
            assertEquals(listOf(19, 18, 10), listOf(use.intakes, use.assumed, use.days))
            val phase = report.phases.single { it.schedule.medicationDefId == taken }
            assertEquals(listOf(19, 18, 18, 1), listOf(phase.planned, phase.taken, phase.assumed, phase.skipped))
            assertEquals(10 to 30, phase.loggedDays to phase.days)
            assertEquals(0.947, phase.ratio)
            assertEquals(listOf(taken), report.runningPhases.map { it.medicationDefId }, "the other was switched off today")
            assertEquals(2, report.phases.size)
        }
    }

    @Test
    fun `the report puts the period together with the existing rules`() = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val catalog = services.entries.catalog()
        fun med(name: String) = catalog.medications.single { it.name == name }
        fun food(name: String) = catalog.foods.single { it.name == name }
        val day = "2026-11-10"

        val rescue = services.entries.createMedicationDef(MedicationDefInput(name = "Bedarfs-Antihistaminikum", unit = "mg", asNeeded = true))
        val emergency = services.entries.createMedicationDef(MedicationDefInput(name = "Notfall-Set", unit = "Stück", kind = "EMERGENCY"))
        val episode = services.entries.createEpisode(
            EpisodeInput(day, at(day, "14:00"), at(day, "15:30"), grade = 3, suspectedFoodIds = listOf(food("Tomate").id)),
        )
        services.entries.createSymptomEntry(
            SymptomEntryInput(day, at(day, "14:10"), symptomDefId = Seeds.symptomId("flush"), severity = 3, episodeId = episode.id),
        )
        // In the window: 25 min before the start and during it; outside: regular medication and 2 h 15 min after the end.
        services.entries.createMedicationEntry(MedicationEntryInput(day, at(day, "13:35"), rescue.id, 10.0))
        services.entries.createMedicationEntry(MedicationEntryInput(day, at(day, "14:20"), emergency.id, 1.0))
        services.entries.createMedicationEntry(MedicationEntryInput(day, at(day, "14:30"), med("Cetirizin").id, 10.0))
        services.entries.createMedicationEntry(MedicationEntryInput(day, at(day, "17:45"), rescue.id, 10.0))
        // A critical reaction without an episode (circulation), two days later.
        services.entries.createSymptomEntry(SymptomEntryInput("2026-11-12", at("2026-11-12", "10:00"), symptomDefId = Seeds.symptomId("tachycardia"), severity = 2))

        val tryptase = Seeds.labTestId(Seeds.TRYPTASE)
        services.labs.createResult(LabResultInput(labTestId = tryptase, date = "2026-10-01", value = 5.1, unit = "µg/l", context = "BASELINE"))
        val acute = services.labs.createResult(
            LabResultInput(labTestId = tryptase, date = day, timestamp = at(day, "15:00"), value = 9.4, unit = "µg/l", context = "ACUTE", episodeId = episode.id),
        )
        services.attachments.upload(png().inputStream(), UploadParams(fileName = "roetung.png", date = day, episodeId = episode.id))
        services.attachments.upload(pdf.inputStream(), UploadParams(fileName = "arztbrief.pdf", date = "2026-11-11"))

        val cromoglicin = med("Cromoglicinsaeure")
        services.schedules.create(ScheduleInput(cromoglicin.id, "2026-09-21", timesPerDay = 4))
        val rice = food("Reis")
        val done = services.challenges.create(
            ChallengeInput(rice.id, "2026-10-25", status = "DONE", steps = listOf(ChallengeStepDto(0, "1 Portion", outcome = "NONE")), verdict = "TOLERATED"),
        )
        services.challenges.create(ChallengeInput(food("Birne").id, "2026-12-01", steps = listOf(ChallengeStepDto(0, "1 Stück"))))
        services.challenges.applyVerdict(done.id, ApplyVerdictInput(services.entries.catalog().foods.single { it.id == rice.id }.rev))
        val tomato = food("Tomate")
        services.entries.updateFood(tomato.id, FoodInput(name = tomato.name, category = tomato.category, isHistamineRich = tomato.isHistamineRich, tolerance = "AVOID", baseRev = tomato.rev))
        services.standTests.create(
            StandTestInput(
                "2026-11-15", at("2026-11-15", "09:00"), "NASA_LEAN",
                readings = listOf(
                    StandTestReadingDto("SUPINE", 9, 70), StandTestReadingDto("SUPINE", 10, 73, 118, 78), StandTestReadingDto("SUPINE", 8, 68, 120, 80),
                    StandTestReadingDto("STANDING", 1, 88, 116, 80), StandTestReadingDto("STANDING", 3, 96, 114, 82),
                    StandTestReadingDto("STANDING", 5, 104, 115, 81), StandTestReadingDto("STANDING", 10, 107, 113, 82),
                ),
            ),
        )
        listOf(62, 64, 63, 66, 65).forEachIndexed { i, hr ->
            val date = LocalDate.parse("2026-11-01").plusDays(i.toLong()).toString()
            services.vitals.create(VitalInput(date, at(date, "07:30"), "SITTING", hr, 115 + i, 75))
        }

        val before = maxRev(services)
        val report = services.reports.doctor("2026-10-22", "2026-11-20")
        assertEquals(before, maxRev(services), "the report never writes")

        // Summary and weeks
        val summary = report.summary
        assertEquals(30, summary.days)
        assertTrue(summary.observedDays in 1..30)
        assertTrue(summary.reactions >= 2)
        assertEquals(listOf(0, 0, 1, 0), summary.episodesByGrade)
        val resting = assertNotNull(summary.resting)
        assertEquals("SITTING", resting.position)
        assertEquals(5, resting.days)
        assertEquals(64.0, resting.heartRate)
        assertEquals(listOf("2026-10-19", "2026-10-26", "2026-11-02", "2026-11-09", "2026-11-16"), report.weeks.map { it.weekStart })
        assertEquals(summary.reactions, report.weeks.sumOf { it.reactions })

        // Symptoms: entries by organ system first, unlinked fixture tags under "other"
        val flush = report.symptoms.single { it.symptomDefId == Seeds.symptomId("flush") }
        assertEquals("SKIN", flush.organSystem)
        assertEquals(3, flush.maxSeverity)
        assertTrue(report.symptoms.any { it.tagId != null && it.organSystem == "OTHER" })
        assertTrue(report.symptoms.indexOf(flush) < report.symptoms.indexOfFirst { it.organSystem == "OTHER" })

        // Reactions: the episode and the critical one without an episode, nothing else
        assertEquals(2, report.reactions.size, report.reactions.toString())
        val reaction = report.reactions.single { it.episodeId == episode.id }
        assertEquals(3, reaction.grade)
        assertTrue(reaction.critical)
        assertEquals(listOf(tomato.id), reaction.suspectedFoodIds)
        assertEquals(listOf(at(day, "13:35"), at(day, "14:20")), reaction.acuteMedications.map { it.timestamp })
        assertEquals(listOf(acute.id), reaction.tryptaseResultIds)
        assertEquals(1, reaction.photos)
        val critical = report.reactions.single { it.episodeId == null }
        assertTrue(critical.critical && "CARDIO" in critical.organSystems)

        // Medication: also without a phase; the phase with its adherence inside the period
        val uses = report.medications.associateBy { it.medicationDefId }
        assertTrue(uses.getValue(med("Cetirizin").id).intakes > 0)
        assertTrue(uses.getValue(med("Famotidin").id).intakes > 0)
        val rescueUse = uses.getValue(rescue.id)
        assertTrue(rescueUse.asNeeded)
        assertEquals(2, rescueUse.intakes)
        assertEquals(2.0, rescueUse.per30Days)
        val phase = report.phases.single { it.schedule.medicationDefId == cromoglicin.id }
        assertEquals(30, phase.days)
        assertTrue(phase.loggedDays in 1..30)
        assertNotNull(phase.ratio)
        assertEquals(listOf(cromoglicin.id), report.runningPhases.map { it.medicationDefId })

        // Labs and the tryptase rule
        assertEquals(listOf(acute.id), report.labs.single { it.labTestId == tryptase }.values.map { it.id })
        assertEquals("MET", report.tryptase.single().outcome)

        // Trigger hints: the documented fixture facts, "watch" exactly as on the analysis page
        assertTrue(report.triggers.available)
        val suspiciousFoods = report.triggers.suspicious.filter { it.kind == "FOOD" }.map { it.refId }.toSet()
        assertTrue(suspiciousFoods.containsAll(setOf(tomato.id, food("Kaese").id)), suspiciousFoods.toString())
        val page = services.analysis.triggers(services.analysis.params(null, null))
        assertEquals(page.candidates.filter { it.category == "WATCH" }.map { it.key }, report.triggers.watch.map { it.key })
        assertEquals("0-8", report.triggers.window)

        // Challenges (no planned ones, only the verdict the person set), foods by their own tolerance
        assertEquals(listOf(done.id), report.challenges.map { it.id })
        assertEquals("TOLERATED", report.challenges.single().verdict)
        assertTrue(rice.id in report.foods.safe)
        assertTrue(tomato.id in report.foods.avoid)

        // Stand tests and photos
        assertEquals("MET", report.standTests.single().overall)
        assertEquals(listOf("image/png"), report.photos.map { it.mime })
        assertEquals(services.profile.get(), report.profile)
    }

    @Test
    fun `period checks, defaults and photo filters over http`() = apiTest { client, services ->
        services.attachments.upload(png().inputStream(), UploadParams(fileName = "foto.png", date = "2026-11-10"))
        services.attachments.upload(pdf.inputStream(), UploadParams(fileName = "brief.pdf", date = "2026-11-10"))
        services.attachments.upload(png().inputStream(), UploadParams(fileName = "alt.png", date = "2026-09-01"))

        val report: DoctorReportDto = client.get("/api/reports/doctor?from=2026-11-01&to=2026-11-29").body()
        assertEquals(29, report.summary.days)
        assertEquals(listOf("foto.png"), report.photos.map { it.fileName })
        assertFalse(report.triggers.available, "no journal data, no trigger hints")

        val byDefault: DoctorReportDto = client.get("/api/reports/doctor").body()
        assertEquals("2026-11-30", byDefault.to)
        assertEquals(90, byDefault.summary.days)

        assertEquals(HttpStatusCode.BadRequest, client.get("/api/reports/doctor?from=2026-11-20&to=2026-11-01").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/reports/doctor?from=2010-01-01&to=2026-11-01").status)

        val photos: List<AttachmentDto> = client.get("/api/attachments?from=2026-11-01&to=2026-11-30&kind=PHOTO").body()
        assertEquals(listOf("foto.png"), photos.map { it.fileName })
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/attachments?kind=VIDEO").status)
    }
}
