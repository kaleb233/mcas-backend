package com.mcas.server

import com.mcas.server.api.DayDetailDto
import com.mcas.server.api.DayService
import com.mcas.server.api.DrinkInput
import com.mcas.server.api.EpisodeInput
import com.mcas.server.api.MealInput
import com.mcas.server.api.StandTestInput
import com.mcas.server.api.StandTestReadingDto
import com.mcas.server.api.SymptomEntryInput
import com.mcas.server.api.TimelineDto
import com.mcas.server.api.VitalDto
import com.mcas.server.api.VitalInput
import com.mcas.server.api.VitalsReportDto
import com.mcas.server.db.Seeds
import io.ktor.client.call.body
import io.ktor.client.request.delete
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
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VitalsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    private fun vital(
        date: String,
        time: String,
        position: String = "SITTING",
        hr: Int? = null,
        bp: Pair<Int, Int>? = null,
        spo2: Int? = null,
    ) = VitalInput(date, at(date, time), position, hr, bp?.first, bp?.second, spo2)

    @Test
    fun `validation of single measurements`() = withServices { services, _ ->
        val ok = services.vitals.create(vital("2026-11-02", "08:00", hr = 64, bp = 118 to 76, spo2 = 98))
        assertEquals(64, ok.heartRate)
        assertEquals(76, ok.diastolic)
        assertApiError(400, "validation") { services.vitals.create(vital("2026-11-02", "08:00")) }
        assertApiError(400, "validation") { services.vitals.create(vital("2026-11-02", "08:00", hr = 19)) }
        assertApiError(400, "validation") { services.vitals.create(vital("2026-11-02", "08:00", hr = 251)) }
        assertApiError(400, "validation") { services.vitals.create(vital("2026-11-02", "08:00", spo2 = 101)) }
        assertApiError(400, "validation") { services.vitals.create(vital("2026-11-02", "08:00", bp = 80 to 80)) }
        assertApiError(400, "validation") { services.vitals.create(vital("2026-11-02", "08:00", position = "LYING", hr = 60)) }
        assertApiError(400, "validation") {
            services.vitals.create(VitalInput("2026-11-02", at("2026-11-02", "08:00"), "SITTING", systolic = 120))
        }
        val updated = services.vitals.update(ok.id, vital("2026-11-02", "08:05", hr = 66).copy(baseRev = ok.rev))
        assertEquals(66, updated.heartRate)
        assertNull(updated.systolic)
        assertApiError(409, "stale") { services.vitals.update(ok.id, vital("2026-11-02", "08:05", hr = 67).copy(baseRev = ok.rev)) }
    }

    @Test
    fun `resting values are medians per position without measurements during a reaction`() = withServices { services, _ ->
        val date = "2026-11-03"
        services.vitals.create(vital(date, "07:00", "SUPINE", hr = 58, bp = 112 to 70))
        services.vitals.create(vital(date, "08:00", hr = 64, bp = 118 to 76))
        services.vitals.create(vital(date, "12:00", hr = 70, bp = 122 to 80))
        services.vitals.create(vital(date, "20:00", hr = 66))
        // An episode from 14:00 to 15:30 and a symptom without duration at 17:00 (counts as one hour).
        services.entries.createEpisode(EpisodeInput(date, at(date, "14:00"), at(date, "15:30"), grade = 2))
        services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, "17:00"), symptomDefId = Seeds.symptomId("flush"), severity = 2))
        val during1 = services.vitals.create(vital(date, "14:30", hr = 112, bp = 98 to 60))
        val during2 = services.vitals.create(vital(date, "17:40", hr = 104))
        val after = services.vitals.create(vital(date, "18:10", hr = 68))

        val summary = services.days.summaries(date, date).single()
        val sitting = summary.vitals.single { it.position == "SITTING" }
        assertEquals(listOf("SITTING", "SUPINE"), summary.vitals.map { it.position })
        assertEquals(4, sitting.count)
        assertEquals(2, sitting.duringReaction)
        assertEquals(67.0, sitting.heartRate) // median of 64, 66, 68, 70
        assertEquals(120.0, sitting.systolic) // median of 118 and 122
        assertEquals(78.0, sitting.diastolic)
        assertNull(sitting.spo2)
        assertEquals(58.0, summary.vitals.single { it.position == "SUPINE" }.heartRate)

        val report = services.vitals.report(date, date)
        assertEquals(setOf(during1.id, during2.id), report.duringReactionIds.toSet())
        assertFalse(after.id in report.duringReactionIds)
        assertEquals("SITTING", report.primaryPosition)
        assertEquals(7, report.entries.size)
        assertEquals(after.id, report.entries[1].id, "newest first")
        assertEquals(listOf(date), report.days.map { it.date })
    }

    @Test
    fun `the primary position is the one with the most days, ties go to sitting`() = withServices { services, _ ->
        assertNull(services.vitals.report("2026-11-01", "2026-11-30").primaryPosition)
        services.vitals.create(vital("2026-11-04", "07:00", "SUPINE", hr = 58))
        services.vitals.create(vital("2026-11-05", "07:00", "SUPINE", hr = 59))
        services.vitals.create(vital("2026-11-04", "08:00", hr = 64))
        assertEquals("SUPINE", services.vitals.report("2026-11-01", "2026-11-30").primaryPosition)
        services.vitals.create(vital("2026-11-06", "08:00", hr = 65))
        assertEquals("SITTING", services.vitals.report("2026-11-01", "2026-11-30").primaryPosition)
    }

    @Test
    fun `days with only vital signs appear in the summaries and the timeline`() = withServices { services, _ ->
        services.entries.createMeal(MealInput(date = "2026-11-07", timestamp = at("2026-11-07", "12:00")))
        val created = services.vitals.create(vital("2026-11-08", "08:00", hr = 63, bp = 117 to 75))
        val summaries = services.days.summaries("2026-11-07", "2026-11-08")
        assertEquals(listOf("2026-11-07", "2026-11-08"), summaries.map { it.date })
        assertTrue(summaries.first().vitals.isEmpty())
        assertEquals(63.0, summaries.last().vitals.single().heartRate)

        assertEquals(listOf(created.id), services.days.detail("2026-11-08").vitals.map { it.id })
        val timeline = services.days.timeline(at("2026-11-07", "00:00"), at("2026-11-08", "23:00"))
        assertEquals(listOf(created.id), timeline.vitals.map { it.id })
    }

    @Test
    fun `stand test symptoms are no reactions`() = withServices { services, _ ->
        val date = "2026-11-09"
        services.standTests.create(
            StandTestInput(
                date = date,
                startTime = at(date, "09:00"),
                protocol = "NASA_LEAN",
                readings = listOf(
                    StandTestReadingDto("SUPINE", 9, heartRate = 64),
                    StandTestReadingDto("SUPINE", 10, heartRate = 66),
                    StandTestReadingDto("STANDING", 3, heartRate = 100, symptoms = listOf("DIZZINESS", "PALPITATIONS", "CHEST_PAIN")),
                ),
            ),
        )
        val inputs = services.db.read { DayService.reactionInputs(it, date, date, minSeverity = 1) }
        assertTrue(inputs.events.isEmpty())
        assertTrue(inputs.symptomsByDate.isEmpty())
        assertTrue(services.days.summaries(date, date).isEmpty(), "a stand test alone is no journal day")
        assertEquals(1, services.days.detail(date).standTests.size)
    }

    @Test
    fun `vital signs only change the cache version of the correlations, stand tests none`() = withServices { services, _ ->
        fun version(withVitals: Boolean) = services.db.read { services.analysis.version(it, withVitals) }
        val plain = version(false)
        val withVitals = version(true)
        services.vitals.create(vital("2026-11-10", "08:00", hr = 62))
        assertEquals(plain, version(false))
        assertNotEquals(withVitals, version(true))

        val afterVitals = version(true)
        services.standTests.create(
            StandTestInput("2026-11-10", at("2026-11-10", "09:00"), "SCHELLONG", readings = listOf(StandTestReadingDto("SUPINE", 10, heartRate = 60))),
        )
        assertEquals(plain, version(false))
        assertEquals(afterVitals, version(true))

        services.entries.createDrink(DrinkInput("2026-11-10", at("2026-11-10", "10:00"), volumeMl = 300))
        assertNotEquals(plain, version(false))
        assertNotEquals(afterVitals, version(true))
    }

    @Test
    fun `resting pulse is an outcome of the correlations, sparse series stay out`() = withServices { services, _ ->
        val random = Random(42)
        val start = LocalDate.parse("2026-05-01")
        val fluid = IntArray(110) { 1500 + random.nextInt(0, 1600) }
        for (day in 0 until 110) {
            val date = start.plusDays(day.toLong()).toString()
            services.entries.createDrink(DrinkInput(date, at(date, "10:00"), volumeMl = fluid[day]))
            if (day in 1..60) {
                // A lower pulse after a day with more fluid.
                val hr = 95 - fluid[day - 1] / 100 + random.nextInt(-2, 3)
                services.vitals.create(vital(date, "07:30", hr = hr))
            }
            if (day % 5 == 0 && day < 105) services.vitals.create(vital(date, "07:35", bp = 120 + random.nextInt(-8, 9) to 78))
        }
        val report = services.analysis.correlations(services.analysis.params(null, null))
        assertTrue("restingHr" in report.series, report.series.toString())
        assertTrue("restingHr" in report.outcomes)
        assertFalse("systolic" in report.series, "21 values, but too sparse for the trend removal")
        assertEquals("SITTING", report.vitalsPosition)
        val pair = report.pairs.single { it.x == "fluid" && it.y == "restingHr" && it.lag == 1 }
        assertTrue(pair.rho < -0.5 && pair.robust, pair.toString())
    }

    @Test
    fun `vitals api over http`() = apiTest { client, _ ->
        val created: VitalDto = client.post("/api/vitals") {
            contentType(ContentType.Application.Json)
            setBody(vital("2026-11-11", "08:00", hr = 61, bp = 116 to 74, spo2 = 97))
        }.body()
        val invalid = client.post("/api/vitals") {
            contentType(ContentType.Application.Json)
            setBody(vital("2026-11-11", "08:00", bp = 70 to 90))
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        val updated: VitalDto = client.put("/api/vitals/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(vital("2026-11-11", "08:00", "SUPINE", hr = 59).copy(baseRev = created.rev))
        }.body()
        assertEquals("SUPINE", updated.position)
        val report: VitalsReportDto = client.get("/api/vitals/report?from=2026-11-01&to=2026-11-30").body()
        assertEquals(listOf(created.id), report.entries.map { it.id })
        assertEquals("SUPINE", report.primaryPosition)
        val day: DayDetailDto = client.get("/api/days/2026-11-11").body()
        assertEquals(59, day.vitals.single().heartRate)
        val timeline: TimelineDto = client.get("/api/timeline?from=${at("2026-11-11", "00:00")}&to=${at("2026-11-11", "23:59")}").body()
        assertEquals(1, timeline.vitals.size)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/vitals/${created.id}?baseRev=${updated.rev}").status)
        val empty: VitalsReportDto = client.get("/api/vitals/report?from=2026-11-01&to=2026-11-30").body()
        assertTrue(empty.entries.isEmpty())
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/vitals/report?from=2026-11-30&to=2026-11-01").status)
    }
}
