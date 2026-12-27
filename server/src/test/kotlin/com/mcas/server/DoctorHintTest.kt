package com.mcas.server

import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.analysis.AnalysisData
import com.mcas.core.analysis.DayEngine
import com.mcas.core.analysis.DayOutcome
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reactions
import com.mcas.core.analysis.Safety
import com.mcas.core.analysis.TriggerEngine
import com.mcas.core.analysis.Window
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TagInput
import com.mcas.core.store.RowStore
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** When the analysis says "talk to a doctor" (ADR 0008): after everything severe, and never about a food a trial would not ask about. */
class DoctorHintTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val allSources = ReactionSource.entries.toSet()

    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    private fun load(services: Services, from: LocalDate, to: LocalDate) = services.db.read { AnalysisData.load(it, zone, from, to, Long.MAX_VALUE) }

    private fun triggers(data: AnalysisData, window: Window, sources: Set<ReactionSource> = allSources): Set<String> =
        TriggerEngine(data, window, sources, 2).run().results.filter { it.severe }.map { it.candidate.refId }.toSet()

    private fun days(data: AnalysisData, outcome: DayOutcome, lag: Int): Set<String> =
        DayEngine(data, outcome, allSources, 2).run().results.filter { it.severe && it.feature.lag == lag }.map { it.feature.refId }.toSet()

    /** Itching before the meal belongs to the same reaction, and that one begins with it – but it got severe only after the meal. */
    @Test
    fun `a reaction that began mildly before the meal counts by when it got severe`() = withServices { services, _ ->
        val (rice, peanut, crab, plum, bread) = listOf("Reis", "Erdnuss", "Krabben", "Pflaume", "Brot").map { services.entries.createFood(FoodInput(it)).id }
        val melon = services.entries.createFood(FoodInput("Melone")).id
        val breathless = services.entries.createTag(TagInput("Atemnot", "SYMPTOM", symptomDefId = Ids.symptomId("dyspnea"))).id
        val stress = services.entries.createTag(TagInput("Stress")).id
        val first = LocalDate.parse("2026-10-01")
        val peanuts = listOf(3, 11, 19, 27, 35)
        for (d in 0 until 40) {
            val date = first.plusDays(d.toLong()).toString()
            fun symptom(key: String, time: String, severity: Int) = services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, time), symptomDefId = Ids.symptomId(key), severity = severity))
            services.entries.createMeal(MealInput(date, at(date, "08:00"), foodIds = listOf(rice)))
            services.entries.createMeal(MealInput(date, at(date, "12:15"), foodIds = listOf(if (d in peanuts) peanut else if (d == 30) crab else if (d == 38) melon else rice)))
            // Eaten when it was over, and on the evening before.
            services.entries.createMeal(MealInput(date, at(date, "19:00"), foodIds = listOf(if (d in peanuts) plum else if (d + 1 in peanuts) bread else rice)))
            services.evenings.answer(date, EveningInput(0, 0, 0))
            if (d in peanuts) {
                symptom("itching", "12:00", 1)
                services.entries.createEpisode(EpisodeInput(date, at(date, "12:45"), at(date, "15:00"), grade = 4))
            }
            if (d == 30) {
                symptom("nausea", "12:00", 1)
                symptom("dyspnea", "13:00", 2)
            }
            // Nobody says when.
            if (d == 38) for (tag in listOf(breathless, stress)) services.entries.createDayTag(DayTagInput(date, tag))
        }
        val data = load(services, first, first.plusDays(39))
        for (sources in listOf(allSources, setOf(ReactionSource.TAG))) {
            assertEquals(setOf(peanut, crab, rice), triggers(data, Window.H0_8, sources), "rice was on the table that morning, melon on a day without a time")
        }
        for (outcome in DayOutcome.entries) for (lag in 0..1) {
            assertEquals(setOf(peanut, crab, rice, bread, melon, stress), days(data, outcome, lag), "the plum was eaten when all was over")
        }
    }

    /** Lunch at noon. The person looks at the first hours after it, sees that a reaction began there – and it was that one that got severe. */
    @Test
    fun `a reaction that began in the window counts, also if it got severe only after its end`() {
        class Case(val name: String, val windows: Set<Window>, val symptoms: List<Triple<String, String, Int>>, val episode: Triple<String, String, Int>? = null)
        val early = setOf(Window.H0_8, Window.H2_8, Window.H0_24)
        val cases = listOf(
            Case("itching after 7:30 h, short of breath an hour later", early, listOf(Triple("itching", "19:30", 2), Triple("dyspnea", "20:30", 3))),
            Case("itching after 7:30 h, an emergency from 8:15 h on", early, listOf(Triple("itching", "19:30", 2)), Triple("20:15", "22:00", 4)),
            Case("itching after 1:30 h, short of breath an hour later", setOf(Window.H0_2, Window.H2_8, Window.H0_8, Window.H0_24), listOf(Triple("itching", "13:30", 2), Triple("dyspnea", "14:30", 3))),
            Case("a moderate reaction after 3 h, short of breath after 9 h", early, listOf(Triple("dyspnea", "21:00", 3)), Triple("15:00", "23:00", 2)),
            // Only what is moderate counts as a reaction here: that one began after 1:30 h, and is listed as one with the airways.
            Case(
                "a little itching before lunch, more of it after 1:30 h, short of breath after 3:20 h", setOf(Window.H0_2, Window.H2_8, Window.H0_8, Window.H0_24),
                listOf(Triple("itching", "11:50", 1), Triple("itching", "13:30", 2), Triple("dyspnea", "15:20", 3)),
            ),
            Case("nothing but itching", emptySet(), listOf(Triple("itching", "13:30", 3)), Triple("14:00", "15:00", 2)),
        )
        for (case in cases) withServices { services, _ ->
            val peanut = services.entries.createFood(FoodInput("Erdnuss")).id
            val date = "2026-10-05"
            services.entries.createMeal(MealInput(date, at(date, "12:00"), foodIds = listOf(peanut)))
            for ((key, time, severity) in case.symptoms) services.entries.createSymptomEntry(SymptomEntryInput(date, at(date, time), symptomDefId = Ids.symptomId(key), severity = severity))
            case.episode?.let { (start, end, grade) -> services.entries.createEpisode(EpisodeInput(date, at(date, start), at(date, end), grade = grade)) }
            val data = load(services, LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-10"))
            assertEquals(case.windows, Window.PRIMARY.filter { peanut in triggers(data, it) }.toSet(), case.name)
        }
    }

    /** "On the day before" goes on until the end of the next day, and so does the hint about a severe reaction; a trial asks about it for 72 hours. */
    @Test
    fun `days look at the next one to its end for a severe reaction, and 24 hours ahead for the airways`() = withServices { services, _ ->
        val (peanut, crab, plum) = listOf("Erdnuss", "Krabben", "Pflaume").map { services.entries.createFood(FoodInput(it)).id }
        services.entries.createMeal(MealInput("2026-10-05", at("2026-10-05", "07:30"), foodIds = listOf(peanut)))
        services.entries.createEpisode(EpisodeInput("2026-10-06", at("2026-10-06", "23:30"), at("2026-10-07", "01:00"), grade = 3))
        services.entries.createMeal(MealInput("2026-10-12", at("2026-10-12", "07:30"), foodIds = listOf(crab)))
        services.entries.createSymptomEntry(SymptomEntryInput("2026-10-13", at("2026-10-13", "13:00"), symptomDefId = Ids.symptomId("dyspnea"), severity = 3))
        // A long mild one that began right after the meal, but for a little itching before it. Short of breath on the next evening.
        services.entries.createSymptomEntry(SymptomEntryInput("2026-10-16", at("2026-10-16", "07:15"), symptomDefId = Ids.symptomId("itching"), severity = 1))
        services.entries.createMeal(MealInput("2026-10-16", at("2026-10-16", "07:30"), foodIds = listOf(plum)))
        services.entries.createEpisode(EpisodeInput("2026-10-16", at("2026-10-16", "08:00"), at("2026-10-18", "08:00"), grade = 1))
        services.entries.createSymptomEntry(SymptomEntryInput("2026-10-17", at("2026-10-17", "20:00"), symptomDefId = Ids.symptomId("dyspnea"), severity = 2))
        val data = load(services, LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-20"))
        for (lag in 0..1) assertEquals(setOf(peanut, plum), days(data, DayOutcome.REACTION, lag))
        // A trial with the plum asks nothing: breath got short more than 24 hours after it.
        val asked = services.db.read { conn -> listOf(peanut, crab, plum).filter { Safety(conn, zone).aboutFood(it).isNotEmpty() } }
        assertEquals(listOf(peanut), asked)
    }

    /**
     * Blocks of twelve made-up days with foods of their own, far enough apart not to touch. A reaction with anything severe that began in the window
     * always was one for a doctor, and has to stay one. And what the analysis says about a food, a trial with it has to ask about as well; only a
     * reaction that began in time and had its symptoms of the airways after more than 24 hours is none for the trial.
     */
    @Test
    fun `in random diaries the hint is never missing, and a trial asks about the same foods`() = withServices { services, _ ->
        val first = LocalDate.parse("2020-01-01")
        val random = Random(20261226)
        val store = RowStore({ 1_800_000_000_000L })
        val (critical, other) = SeedCatalog.symptoms.partition { it.organSystem in Safety.CRITICAL_ORGANS }
        fun chance(p: Double) = random.nextDouble() < p
        services.db.write { conn ->
            var n = 0
            fun put(spec: TableSpec, vararg values: Pair<String, Any?>, id: String = "x${n++}", foods: List<String>? = null) {
                store.put(conn, spec, Values.complete(spec, mapOf("id" to id, *values), null, store.now()), "web", foodIds = foods)
            }
            put(Tables.tags, "name" to "Atemnot", "category" to "SYMPTOM", "symptomDefId" to Ids.symptomId("dyspnea"), id = "breathless")
            for (block in 0 until BLOCKS) {
                val foods = List(4) { "f$block-$it" }.onEach { put(Tables.foodItems, "name" to it, id = it) }
                // Some have hardly anything severe, others much of it. Half hours, so that windows end exactly with something again and again.
                val much = random.nextDouble(0.05, 0.6)
                for (day in 0 until DAYS) {
                    val date = first.plusDays(block * APART + day)
                    fun moment() = date.atStartOfDay(zone).toInstant().toEpochMilli() + random.nextInt(0, 48) * Reactions.HOUR / 2
                    repeat(random.nextInt(0, 3)) { put(Tables.mealEntries, "date" to "$date", "timestamp" to moment(), foods = foods.shuffled(random).take(random.nextInt(1, 3))) }
                    val start = moment()
                    if (chance(much / 3)) {
                        val end = if (chance(0.3)) null else start + random.nextInt(0, 60) * Reactions.HOUR / 2
                        put(Tables.episodes, "date" to "$date", "startTime" to start, "endTime" to end, "grade" to random.nextLong(1, 5))
                    }
                    if (chance(0.4)) repeat(random.nextInt(1, 4)) {
                        val symptom = (if (chance(much / 2)) critical else other).random(random)
                        val time = if (chance(0.7)) start + random.nextInt(-3, 20) * Reactions.HOUR / 2 else moment()
                        val on = java.time.Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
                        put(Tables.symptomEntries, "date" to "$on", "timestamp" to time, "symptomDefId" to Ids.symptomId(symptom.key), "severity" to random.nextLong(1, 4))
                    }
                    if (chance(much / 10)) put(Tables.dayTags, "date" to "$date", "tagId" to "breathless", "timestamp" to moment().takeIf { chance(0.5) })
                }
            }
        }
        val seen = HashMap<String, Int>()
        services.db.read { conn ->
            val safety = Safety(conn, zone)
            for (block in 0 until BLOCKS) {
                val from = first.plusDays(block * APART - 1)
                val data = AnalysisData.load(conn, zone, from, from.plusDays(DAYS + 2L), Long.MAX_VALUE)
                val began = data.reactions(allSources, 1).filter { Safety.critical(it) }.map { it.start }
                val moments = data.severe + data.events.mapNotNull { Safety.Moment.of(it) }
                val asked = List(4) { "f$block-$it" }.filter { safety.aboutFood(it).isNotEmpty() }.toSet()
                val eaten = data.meals.flatMap { meal -> meal.foods.map { it to meal.time } }.groupBy({ it.first }, { it.second })
                for (window in Window.PRIMARY) {
                    val engine = TriggerEngine(data, window, allSources, random.nextInt(1, 4))
                    val hints = engine.run().results.filter { it.severe }.map { it.candidate.refId }.toSet()
                    for ((food, times) in eaten) {
                        val before = times.any { time -> began.any { it > time + window.fromMs && it <= time + window.toMs } }
                        val itself = times.any { time -> moments.any { it.follows(time + window.fromMs, time + window.toMs) } }
                        // Every time it was eaten is listed with the reaction that followed, as it is counted here.
                        val listed = engine.details(engine.candidates.single { it.refId == food }).any { it.onset >= 0 && Safety.critical(engine.reactions[engine.realOutcomes.reactionIndex[it.onset]]) }
                        if (listed && !before && !itself) seen.merge("listed", 1, Int::plus)
                        assertEquals(before || itself || listed, food in hints, "$food, ${window.key} h, listed=$listed")
                        if (window.toMs <= Safety.CRITICAL_WINDOW_MS && itself) assertTrue(food in asked, "a trial does not ask about $food, ${window.key} h")
                        seen.merge(if (before && itself) "both" else if (before) "began" else if (itself) "itself" else "neither", 1, Int::plus)
                    }
                }
                val day = days(data, DayOutcome.REACTION, 1)
                val untimed = moments + data.untimedCritical
                for ((food, times) in eaten) {
                    if (times.any { time -> untimed.any { it.follows(time, time + Safety.CRITICAL_WINDOW_MS) } }) assertTrue(food in day && food in asked, "$food within a day")
                    if (food in day && food !in asked) seen.merge("a day alone", 1, Int::plus)
                }
            }
        }
        for (kind in listOf("both", "began", "itself", "neither")) assertTrue(seen.getValue(kind) >= 20, "too little to say anything: $seen")
        assertTrue(seen.getOrDefault("a day alone", 0) <= seen.getValue("both") / 20, "$seen")
    }

    private companion object {
        const val BLOCKS = 500
        const val DAYS = 12
        const val APART = 21L
    }
}
