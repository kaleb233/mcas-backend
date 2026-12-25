package com.mcas.server

import com.mcas.server.analysis.AnalysisData
import com.mcas.server.analysis.Blocks
import com.mcas.server.analysis.CandidateKind
import com.mcas.server.analysis.Category
import com.mcas.server.analysis.DayEngine
import com.mcas.server.analysis.DayFeatureKind
import com.mcas.server.analysis.DayOutcome
import com.mcas.server.analysis.ExposureStatus
import com.mcas.server.analysis.MealObs
import com.mcas.server.analysis.ReactionShifter
import com.mcas.server.analysis.Stretches
import com.mcas.server.analysis.TagObs
import com.mcas.core.analysis.ReactionEvent
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reactions
import com.mcas.server.analysis.TriggerEngine
import com.mcas.server.analysis.Window
import com.mcas.core.Ids
import com.mcas.core.api.CorrelationReportDto
import com.mcas.core.api.DayReportDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EveningInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.FoodStatsDto
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.OverviewDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.SymptomEntryInput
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

    /**
     * The fixture as someone keeps it who writes about every bad day, but about quiet ones only as often as [share] says,
     * before and after [turn]. They change what they eat, too: a few foods come only in the time with fewer quiet days.
     * Reactions happen on any day, whatever was eaten.
     */
    private fun AnalysisData.keptSelectively(random: Random, turn: Int, share: Pair<Double, Double>): AnalysisData {
        val otherwise = foods.keys.sorted().shuffled(random).take(6).toSet()
        val moved = events.map { event ->
            val target = random.nextInt(days)
            event.copy(time = dayStart[target] + (event.time - dayStart[dayOf(event.time)]), date = date(target).toString())
        }
        val reacted = BooleanArray(days).also { days -> moved.forEach { days[dayOf(it.time)] = true } }
        fun shareOn(day: Int) = if (day < turn) share.first else share.second
        val kept = BooleanArray(days) { reacted[it] || random.nextDouble() < shareOn(it) }
        return AnalysisData(
            zone, from, to, now, dayStart, foods, tags, medications,
            meals.filter { kept[it.day] }.map { if (shareOn(it.day) == maxOf(share.first, share.second)) it.copy(foods = it.foods - otherwise) else it },
            tagObs.filter { kept[it.day] }, meds, logs.filterKeys { kept[it] },
            fluid, nightWakes, moved, episodes, BooleanArray(days), kept, burden, firstSymptomEntryDay, schedules, intakes,
        )
    }

    /**
     * Quiet days that are missing for a while are no signal: with the evening question answered from some day on, until
     * some day, or less and less. If all days were compared, 9 to 23 % of the runs would show a suspicious candidate.
     */
    @Test
    fun `quiet days that count only for a while are no signal`() = withServices { services, _ ->
        val data = fixture(services)
        val shares = listOf(0.25 to 1.0, 1.0 to 0.25, 1.0 to 0.5, 0.5 to 1.0)
        val alarms = (0 until 160).toList().parallelStream().mapToInt { seed ->
            val kept = data.keptSelectively(Random(seed), turn = 40 + seed % 5 * 10, shares[seed % shares.size])
            val meals = TriggerEngine(kept, Window.H0_8, allSources, 2).run().results.any { it.category == Category.SUSPICIOUS }
            val days = DayEngine(kept, DayOutcome.REACTION, allSources, 2).run().results.any { it.category == Category.SUSPICIOUS }
            (if (meals) 1000 else 0) + if (days) 1 else 0
        }.sum()
        assertTrue(alarms / 1000 <= 16, "false alarms in ${alarms / 1000} of 160 runs without triggers")
        assertTrue(alarms % 1000 <= 16, "false day alarms in ${alarms % 1000} of 160 runs without triggers")
    }

    @Test
    fun `a stretch ends where more or fewer days count`() {
        fun stretches(vararg shares: Pair<Int, Double>): Stretches {
            val random = Random(7)
            return Stretches.of(shares.flatMap { (days, share) -> List(days) { random.nextDouble() < share } }.toBooleanArray())
        }
        assertEquals(emptyList(), stretches(120 to 1.0).cuts)
        assertEquals(emptyList(), stretches(120 to 0.7).cuts)
        // Answered every evening from some day on: found once a good week of it is there.
        val begun = stretches(100 to 0.5, 12 to 1.0)
        assertTrue(begun.cuts.single() in 97..100, "${begun.cuts}")
        assertTrue(begun.level(20) < begun.level(110))
        // Less and less, and then again: the first and the last stretch are alike.
        val faded = stretches(60 to 1.0, 40 to 0.4, 60 to 1.0)
        assertEquals(2, faded.cuts.size, "${faded.cuts}")
        assertTrue(faded.cuts[0] in 58..64 && faded.cuts[1] in 96..102, "${faded.cuts}")
        assertEquals(listOf(1, 0, 1), listOf(10, 80, 150).map(faded::level))
        assertEquals(emptyList(), Stretches.of(BooleanArray(3)).cuts)
    }

    /**
     * At first only a few days are kept, all of them bad. A food and a tag are on most of the first ones, so there are too few
     * others close by to compare with, and days further away are looked at. Those of the time in which every day is kept are
     * quiet, but no comparison.
     */
    @Test
    fun `nothing is compared with days of a time in which other days count`() = withServices { services, _ ->
        val data = fixture(services)
        val tag = data.tags.values.first { it.category != "SYMPTOM" }.id
        val (food, other) = data.foods.keys.sorted()
        val turn = 56
        fun at(day: Int, hour: Int) = data.dayStart[day] + hour * Reactions.HOUR
        val bad = (0 until 28 step 5) + (28 until turn step 2)
        val exposed = bad.take(5).toSet()
        val kept = (bad + (turn until data.days)).sorted()
        val journal = AnalysisData(
            zone, data.from, data.to, data.now, data.dayStart, data.foods, data.tags, data.medications,
            kept.map { MealObs("meal-$it", it, at(it, 13), listOf(if (it in exposed) food else other), null) },
            exposed.map { TagObs("tag-$it", tag, it, at(it, 13)) }, emptyList(), emptyMap(), data.fluid, IntArray(data.days),
            bad.map { ReactionEvent(at(it, 15), data.date(it).toString(), ReactionSource.SYMPTOM, 2, "SKIN", "event-$it") }, emptyList(), BooleanArray(data.days),
            BooleanArray(data.days) { it in kept }, arrayOfNulls(data.days), null, emptyList(), data.intakes,
        )
        assertEquals(1, journal.stretches.cuts.size)
        val triggers = TriggerEngine(journal, Window.H0_8, allSources, 2).run().results.associate { it.candidate.key to it.tally }
        val days = DayEngine(journal, DayOutcome.REACTION, allSources, 2).run().results.filter { it.feature.lag == 0 }.associate { it.feature.key to it.tally }
        for (tally in listOf(triggers, days).flatMap { listOf(it.getValue("food:$food"), it.getValue("tag:$tag")) }) {
            assertEquals(5 to 5.0, tally.observed to tally.expected, "as often as on the other days of that time")
        }
    }

    @Test
    fun `an answered evening makes a quiet day count, and more complaints a bad one`() = withServices { services, _ ->
        fun evening(date: String, complaints: Int, night: Int = 0) = services.evenings.answer(date, EveningInput(0, night, complaints))
        val flush = Ids.symptomId("flush")
        evening("2026-11-02", 0)
        evening("2026-11-03", 1, night = 1)
        // More complaints, and there is a reaction that says when.
        evening("2026-11-04", 1)
        services.entries.createSymptomEntry(SymptomEntryInput("2026-11-04", at("2026-11-04", "15:00"), symptomDefId = flush, severity = 2))
        // What is mild is no reaction, but it says what the complaints were.
        evening("2026-11-05", 1)
        services.entries.createSymptomEntry(SymptomEntryInput("2026-11-05", at("2026-11-05", "15:00"), symptomDefId = flush, severity = 1))
        services.entries.patchDailyLog("2026-11-06", buildJsonObject { put("energyLevel", 1) })
        services.entries.createNightEntry(NightEntryInput("2026-11-04", at("2026-11-04", "03:00")))
        val data = load(services, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-07"))

        assertEquals(listOf(false, true, true, true, true, false, false), data.observed.toList(), "the energy alone says nothing about reactions")
        assertEquals(listOf(false, true, true, true, true, false, false), data.routineDays().toList())
        assertEquals(listOf(false, false, true, false, true, false, false), data.untimedReactionDays.toList())
        assertEquals(listOf(null, 0, 2, 2, 1, null, null), data.burden.toList(), "more complaints without saying which are no zero")
        assertEquals(listOf(null, 0, null, 1, 0, null, null), (0..6).map(data::wakes), "a worse night without saying why, too")
        // Only if symptoms count at all; tags have untimed days of their own.
        assertTrue(data.untimedDays(setOf(ReactionSource.SYMPTOM))[2] && !data.untimedDays(setOf(ReactionSource.TAG))[2])
    }

    @Test
    fun `a reaction that goes on into the next day is no second one, and hides no trigger`() = withServices { services, _ ->
        val rice = services.entries.createFood(FoodInput("Reis")).id
        val crab = services.entries.createFood(FoodInput("Krabben")).id
        val first = LocalDate.parse("2026-10-01")
        val triggers = listOf(10, 20, 30, 40, 50)
        // Day 25 is bad, too, and nobody knows since when.
        for (d in 0 until 60) {
            val date = first.plusDays(d.toLong()).toString()
            services.entries.createMeal(MealInput(date, at(date, "12:30"), foodIds = listOf(rice)))
            services.entries.createMeal(MealInput(date, at(date, "19:00"), foodIds = listOf(if (d in triggers) crab else rice)))
            services.evenings.answer(date, EveningInput(0, 0, if (d in triggers || d - 1 in triggers || d == 25) 1 else 0))
            if (d in triggers) services.entries.createEpisode(EpisodeInput(date, at(date, "21:30"), at(first.plusDays(d + 1L).toString(), "16:00"), grade = 2))
        }
        val data = load(services, first, first.plusDays(59))
        assertEquals(listOf(25), (0 until 60).filter { data.evening.worse[it] })
        val engine = TriggerEngine(data, Window.H0_8, allSources, 2)
        val results = engine.run().results.associateBy { it.candidate.refId }
        val shrimps = results.getValue(crab)
        assertEquals(Triple(5, 5, Category.SUSPICIOUS), Triple(shrimps.tally.n, shrimps.tally.observed, shrimps.category))
        // Eight hours after the dinner before it are over in the night; its own meals say nothing.
        val unknown = engine.details(results.getValue(rice).candidate).filter { it.day in 24..25 }.map { it.status == ExposureStatus.UNOBSERVED }
        assertEquals(listOf(false, false, true, true), unknown)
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

    /** Whoever begins to answer every evening has quiet days all of a sudden: nothing got better. */
    @Test
    fun `the overview compares two weeks only if about as many days count in both`() {
        for (answeredBefore in listOf(false, true)) withServices(TestClock(at("2026-11-20", "22:00"))) { services, _ ->
            val today = LocalDate.parse("2026-11-20")
            for (back in 13L downTo 0L) {
                val date = today.minusDays(back).toString()
                if (back % 7 in listOf(1L, 4L)) services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, "09:00"), symptomDefId = Ids.symptomId("flush"), severity = 3))
                if (back < 7 || answeredBefore) services.evenings.answer(date, EveningInput(0, 0, 0))
            }
            val kpis = services.analysis.overview().kpis.associateBy { it.key }
            for (key in listOf("burden", "nightWakes")) assertEquals(answeredBefore, kpis.getValue(key).previous7 != null, key)
            assertEquals(0.86, kpis.getValue("burden").last7)
            // Reactions are counted, and every one of them is written down.
            assertEquals(2.0 to 2.0, kpis.getValue("reactions").let { it.last7 to it.previous7 })
        }
    }
}
