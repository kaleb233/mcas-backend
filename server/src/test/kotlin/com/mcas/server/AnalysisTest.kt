package com.mcas.server

import com.mcas.server.analysis.AnalysisData
import com.mcas.server.analysis.Blocks
import com.mcas.server.analysis.CandidateKind
import com.mcas.server.analysis.Category
import com.mcas.server.analysis.DayEngine
import com.mcas.server.analysis.DayFeatureKind
import com.mcas.server.analysis.DayOutcome
import com.mcas.server.analysis.ExposureStatus
import com.mcas.server.analysis.ReactionShifter
import com.mcas.server.analysis.ReactionSource
import com.mcas.server.analysis.Reactions
import com.mcas.server.analysis.TriggerEngine
import com.mcas.server.analysis.Window
import com.mcas.core.api.CorrelationReportDto
import com.mcas.core.api.DayReportDto
import com.mcas.core.api.FoodStatsDto
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.OverviewDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.TriggerDetailDto
import com.mcas.core.api.TriggerReportDto
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AnalysisTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val from = LocalDate.parse("2026-07-24")
    private val to = LocalDate.parse("2026-11-20")
    private val allSources = ReactionSource.entries.toSet()

    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    private fun load(services: Services, start: LocalDate = from, end: LocalDate = to) =
        services.db.read { AnalysisData.load(it, zone, start, end, Long.MAX_VALUE) }

    private fun fixture(services: Services): AnalysisData {
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        return load(services)
    }

    private fun AnalysisData.food(name: String) = "food:" + foods.values.single { it.name == name }.id

    private fun AnalysisData.tag(name: String) = "tag:" + tags.values.single { it.name == name }.id

    @Test
    fun `planted food triggers are suspicious and no other food is`() = withServices { services, _ ->
        val data = fixture(services)
        val report = TriggerEngine(data, Window.H0_8, allSources, 2).run()
        val byKey = report.results.associateBy { it.candidate.key }
        val names = data.foods.values.associate { "food:${it.id}" to it.name }

        val suspiciousFoods = report.results
            .filter { it.candidate.kind == CandidateKind.FOOD && it.category == Category.SUSPICIOUS }
            .map { names.getValue(it.candidate.key) }
        // Haferflocken is the known trap: by chance its breakfasts precede many reactions.
        assertEquals(setOf("Tomate", "Kaese"), suspiciousFoods.toSet())
        assertTrue(report.threshold!! >= 2.0)

        val tomato = byKey.getValue(data.food("Tomate"))
        val latency = tomato.latency.toMap()
        assertTrue(latency.getValue(Window.H2_8).observed > 3 * latency.getValue(Window.H2_8).expected, "Tomate reacts after 2-8 h")
        assertTrue(tomato.medianLatencyMin!! in 120..300)

        // "Histamine-rich" carries the signal of its strongest food; without Tomate it is weaker.
        val histamine = byKey.getValue("flag:histamine")
        val (withoutKey, without) = assertNotNull(histamine.without)
        assertEquals(data.food("Tomate"), withoutKey)
        assertTrue(without.observed / without.expected < histamine.ratio!!)
    }

    @Test
    fun `random reaction days rarely produce a suspicious candidate`() = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        // A year-long range: most of it has no entries, which must not distort the chance test.
        assertNullCalibration(load(services, to.minusDays(364), to))
    }

    @Test
    fun `the null calibration also holds with therapy phases as block boundaries`() = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val meds = services.entries.catalog().medications.associate { it.name to it.id }
        services.schedules.create(ScheduleInput(meds.getValue("Cromoglicinsaeure"), "2026-09-22", null, 200.0, 4, 28))
        services.schedules.create(ScheduleInput(meds.getValue("Famotidin"), "2026-07-24", "2026-10-14", 20.0, 1))
        services.schedules.create(ScheduleInput(meds.getValue("Famotidin"), "2026-10-15", null, 20.0, 2))
        val data = load(services, to.minusDays(364), to)
        val reasons = Blocks.compute(data).map { it.reason }
        assertTrue("MEDICATION_CHANGE" in reasons && "MEDICATION_START" in reasons, reasons.toString())
        assertNullCalibration(data)
    }

    /** Moves all reactions to random observed days: at most 10 % of the runs may show a suspicious candidate. */
    private fun assertNullCalibration(data: AnalysisData) {
        val observedDays = (0 until data.days).filter { data.observed[it] }
        val runs = 100
        var falseAlarms = 0
        var dayFalseAlarms = 0
        repeat(runs) { seed ->
            val random = Random(seed)
            val events = data.events.map { event ->
                val day = data.dayOf(event.time)
                val target = observedDays[random.nextInt(observedDays.size)]
                event.copy(time = data.dayStart[target] + (event.time - data.dayStart[day]), date = data.date(target).toString())
            }
            val nullData = data.withEvents(events)
            val report = TriggerEngine(nullData, Window.H0_8, allSources, 2).run()
            if (report.results.any { it.category == Category.SUSPICIOUS }) falseAlarms++
            val days = DayEngine(nullData, DayOutcome.REACTION, allSources, 2).run()
            if (days.results.any { it.category == Category.SUSPICIOUS }) dayFalseAlarms++
        }
        assertTrue(falseAlarms <= runs / 10, "false alarms in $falseAlarms of $runs runs without triggers")
        assertTrue(dayFalseAlarms <= runs / 10, "false day alarms in $dayFalseAlarms of $runs runs without triggers")
    }

    @Test
    fun `stress shows up on bad days and on low-energy days`() = withServices { services, _ ->
        val data = fixture(services)
        val stress = data.tag("Stress")
        val reactionDays = DayEngine(data, DayOutcome.REACTION, allSources, 2).run()
        val topTag = reactionDays.results.first { it.feature.kind == DayFeatureKind.TAG }
        assertEquals(stress, topTag.feature.key)
        assertEquals(0, topTag.feature.lag)
        assertTrue(topTag.category == Category.SUSPICIOUS || topTag.category == Category.WATCH)

        val energy = DayEngine(data, DayOutcome.ENERGY, allSources, 2).run()
        val stressEnergy = energy.results.first { it.feature.key == stress && it.feature.lag == 0 }
        assertTrue(stressEnergy.category == Category.SUSPICIOUS || stressEnergy.category == Category.WATCH)
    }

    @Test
    fun `meals during a reaction are left out, the day after is compared separately`() = withServices { services, _ ->
        val data = fixture(services)
        val engine = TriggerEngine(data, Window.H0_8, allSources, 2)
        val tomato = engine.candidates.single { it.key == data.food("Tomate") }
        val details = engine.details(tomato)
        for (detail in details) {
            val during = engine.reactions.any { reaction ->
                detail.time >= reaction.start && detail.time < reaction.start + ReactionShifter.activeLength(data, reaction)
            }
            assertEquals(during, detail.status == ExposureStatus.DURING_REACTION, "meal at ${detail.time}")
        }
        assertTrue(details.any { it.status == ExposureStatus.DURING_REACTION })
        assertTrue(details.any { it.recent && it.status == ExposureStatus.COUNTED })
    }

    @Test
    fun `a candidate without comparison meals is not assessable`() = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        services.db.write { conn ->
            conn.exec(
                "UPDATE meal_entries SET preparation = 'LEFTOVER' WHERE id IN (SELECT id FROM meal_entries WHERE date >= '2026-10-01' ORDER BY timestamp LIMIT 30)",
            )
        }
        val report = TriggerEngine(load(services), Window.H0_8, allSources, 2).run()
        val leftovers = report.results.single { it.candidate.key == "prep:LEFTOVER" }
        assertEquals(Category.NOT_ASSESSABLE, leftovers.category)
        assertEquals(0, leftovers.tally.n)
    }

    @Test
    fun `night wake-ups belong to the following day, also with the old date bug`() = withServices { services, _ ->
        val evening = "2026-11-10"
        services.entries.createNightEntry(NightEntryInput(evening, at("2026-11-11", "02:00")))
        val buggyWake = at(evening, "03:00")
        val buggy = services.entries.createNightEntry(NightEntryInput(evening, buggyWake))
        services.db.write { conn ->
            conn.exec("UPDATE night_entries SET createdAt = ?, origin = 'import' WHERE id = ?", buggyWake + 24 * Reactions.HOUR + 5 * 60_000, buggy.id)
        }
        val data = load(services, LocalDate.parse("2026-11-09"), LocalDate.parse("2026-11-12"))
        assertEquals(listOf(0, 0, 2, 0), data.nightWakes.toList())
    }

    @Test
    fun `analysis endpoints over http`() = apiTest { client, services ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val (tomato, lastMeal, lastDate) = services.db.read { conn ->
            conn.query(
                """
                SELECT f.id, m.timestamp, m.date FROM food_items f
                JOIN meal_food_cross_ref x ON x.foodItemId = f.id JOIN meal_entries m ON m.id = x.mealEntryId
                WHERE f.name = 'Tomate' ORDER BY m.timestamp DESC LIMIT 1
                """.trimIndent(),
            ) { Triple(it.getString(1), it.getLong(2), it.getString(3)) }.single()
        }
        val episode = client.post("/api/episodes") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", lastDate); put("startTime", lastMeal + 3 * Reactions.HOUR); put("endTime", lastMeal + 5 * Reactions.HOUR); put("grade", 3)
            })
        }
        assertEquals(HttpStatusCode.Created, episode.status)

        val report = client.get("/api/analysis/triggers").body<TriggerReportDto>()
        assertEquals(from.toString(), report.from)
        assertEquals(to.toString(), report.to)
        val tomatoDto = report.candidates.single { it.key == "food:$tomato" }
        assertEquals("SUSPICIOUS", tomatoDto.category)
        assertTrue(tomatoDto.severe, "a grade-3 reaction after Tomate means: doctor first")
        assertTrue(report.tested >= 10)

        val detail = client.get("/api/analysis/triggers/food:$tomato").body<TriggerDetailDto>()
        assertEquals(tomatoDto.exposures, detail.occurrences.size)
        assertTrue(detail.occurrences.any { it.status == "COUNTED" && it.delayMin != null && it.reactionStart != null })
        assertTrue(detail.occurrences.any { it.grade == 3 })

        assertEquals(HttpStatusCode.BadRequest, client.get("/api/analysis/triggers?window=5-9").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/analysis/triggers?sources=dreams").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/analysis/triggers/food:nope").status)
        val tagsOnly = client.get("/api/analysis/triggers?sources=tags&window=0-24").body<TriggerReportDto>()
        assertEquals(listOf("tags"), tagsOnly.sources)
        assertEquals("0-24", tagsOnly.window)
        val lastMonth = client.get("/api/analysis/triggers?days=30").body<TriggerReportDto>()
        assertEquals("2026-10-22", lastMonth.from)
        assertEquals(30, lastMonth.days)

        val days = client.get("/api/analysis/days?outcome=energy").body<DayReportDto>()
        assertEquals("ENERGY", days.outcome)
        assertTrue(days.features.isNotEmpty())
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/analysis/days?outcome=mood").status)

        val correlations = client.get("/api/analysis/correlations").body<CorrelationReportDto>()
        assertTrue("energy" in correlations.series)
        assertTrue(correlations.pairs.any { it.robust && setOf(it.x, it.y) == setOf("energy", "reactions") })

        val foods = client.get("/api/analysis/foods").body<FoodStatsDto>()
        assertEquals("SUSPICIOUS", foods.foods.single { it.foodId == tomato }.category)

        val overview = client.get("/api/overview").body<OverviewDto>()
        assertTrue(overview.hasData)
        assertEquals(listOf("energy", "reactions", "burden", "fluid", "nightWakes"), overview.kpis.map { it.key })
        assertEquals(30, overview.sparkDates.size)
        assertTrue(overview.hints.any { it.key == "food:$tomato" })
        assertTrue(overview.recentReactions.isNotEmpty())
    }
}
