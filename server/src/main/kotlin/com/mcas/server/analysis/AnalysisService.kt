package com.mcas.server.analysis

import com.mcas.core.analysis.AnalysisData
import com.mcas.core.analysis.CandidateKind
import com.mcas.core.analysis.Category
import com.mcas.core.analysis.IntakeRecord
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reactions
import com.mcas.core.analysis.Stats
import com.mcas.core.analysis.TriggerEngine
import com.mcas.core.analysis.Window
import com.mcas.core.api.AdherenceDayDto
import com.mcas.core.store.string
import com.mcas.core.api.AdherenceDto
import com.mcas.core.api.AdherenceWeekDto
import com.mcas.core.api.CorrelationDto
import com.mcas.core.api.CorrelationReportDto
import com.mcas.core.service.AnalysisParams
import com.mcas.core.service.DayService
import com.mcas.core.service.FindingsService
import com.mcas.core.service.Trials
import com.mcas.core.api.FoodStatDto
import com.mcas.core.api.FoodStatsDto
import com.mcas.core.api.KpiDto
import com.mcas.core.api.OverviewDto
import com.mcas.core.api.RecentReactionDto
import com.mcas.core.api.TherapyChangeDto
import com.mcas.core.api.TherapyConfounderDto
import com.mcas.core.api.TherapyEffectDto
import com.mcas.core.api.TherapyReportDto
import com.mcas.core.api.TherapyWeekDto
import com.mcas.server.db.Database
import com.mcas.core.store.query
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * The analyses that only the server has: correlations, how foods did, the therapy phases and the overview. What stands out by itself
 * comes from [findings], which phones share; results are kept in its cache.
 */
class AnalysisService(
    private val db: Database,
    private val zone: ZoneId,
    private val clock: () -> Long,
    private val findings: FindingsService,
) {
    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()

    fun correlations(params: AnalysisParams): CorrelationReportDto = findings.cached("correlations" to params.copy(window = Window.H0_8), withVitals = true) {
        val data = findings.load(params)
        val series = Correlations.series(data, params.sources, params.minSeverity)
        val pairs = Correlations.compute(series)
        CorrelationReportDto(
            from = params.from.toString(),
            to = params.to.toString(),
            series = series.map { it.key },
            outcomes = series.filter { it.outcome }.map { it.key },
            pairs = pairs.map { CorrelationDto(it.x, it.y, it.lag, it.n, it.nEff, it.rho, it.low, it.high, it.robust) },
            vitalsPosition = data.vitalsPosition.takeIf { series.any { it.key == "restingHr" || it.key == "systolic" } },
        )
    }

    fun foods(): FoodStatsDto {
        val params = findings.params(null, null)
        val report = findings.triggerReport(params)
        val byFood = report.results.filter { it.candidate.kind == CandidateKind.FOOD }.associateBy { it.candidate.refId }
        val usage = db.read { conn ->
            conn.query(
                """
                SELECT x.foodItemId, COUNT(*), MAX(m.date) FROM meal_food_cross_ref x
                JOIN meal_entries m ON m.id = x.mealEntryId
                WHERE m.deleted = 0 GROUP BY x.foodItemId
                """.trimIndent(),
            ) { Triple(it.string(1), it.getInt(2), it.string(3)) } + Trials.foods(conn, EARLIEST, today(), zone).groupBy { it.foodItemId }.map { (food, days) -> Triple(food, days.size, days.maxOf { it.date }.toString()) }
        }.groupBy { it.first }.map { (food, parts) -> Triple(food, parts.sumOf { it.second }, parts.maxOf { it.third }) }
        return FoodStatsDto(
            from = params.from.toString(),
            to = params.to.toString(),
            window = params.window.key,
            foods = usage.map { (foodId, eaten, last) ->
                val result = byFood[foodId]
                FoodStatDto(
                    foodId = foodId,
                    eaten = eaten,
                    lastEaten = last,
                    n = result?.tally?.n ?: 0,
                    observed = result?.tally?.observed ?: 0,
                    expected = Stats.round(result?.tally?.expected ?: 0.0, 2),
                    ratio = result?.ratio?.let { Stats.round(it, 2) },
                    category = (result?.category ?: Category.TOO_LITTLE_DATA).name,
                    severe = result?.severe ?: false,
                )
            },
        )
    }

    /**
     * Candidates that reach "watch" (z ≥ 2, O ≥ 2, n ≥ 5) in a single real pass without the day-shift
     * test: a cheap screen for challenge checks that does not wait for the permutation report.
     */
    fun watchList(): Set<String> = findings.cached("watch") {
        val params = findings.params(null, null)
        val engine = TriggerEngine(findings.load(params), params.window, params.sources, params.minSeverity)
        engine.evaluate(engine.context(params.window), engine.realOutcomes)
            .filter { (_, tally) -> tally.n >= TriggerEngine.MIN_N && tally.observed >= 2 && tally.z >= TriggerEngine.WATCH_Z }
            .keys.map { it.key }.toSet()
    }

    /** Adherence and before/after comparisons for all recorded therapy phases. */
    fun therapy(): TherapyReportDto = findings.cached("therapy") {
        val params = findings.params(null, null)
        val today = today()
        db.read { conn ->
            val data = AnalysisData.load(conn, zone, params.from, params.to, clock())
            val engine = TherapyEngine(data, ChallengeExposures.load(conn))
            // What is planned for later has no "after" yet.
            val effects = engine.effects().filter { !data.date(it.change.day).isAfter(today) }
            val intakes = IntakeRecord.load(conn, zone, data.schedules.minOfOrNull { it.phase.start } ?: today, today, clock())
            val adherence = data.schedules.map { phase ->
                val result = intakes.adherence(phase.medicationId, phase.phase, phase.phase.start, today)
                AdherenceDto(
                    scheduleId = phase.id,
                    planned = result.planned,
                    taken = result.taken,
                    extra = result.extra,
                    loggedDays = result.loggedDays,
                    unloggedDays = result.unloggedDays,
                    ratio = result.ratio?.let { Stats.round(it, 3) },
                    last28Ratio = result.last28Ratio?.let { Stats.round(it, 3) },
                    weeks = result.weeks.map { AdherenceWeekDto(it.start.toString(), it.planned, it.taken, it.ratio?.let { r -> Stats.round(r, 3) }) },
                    days = result.days.map { AdherenceDayDto(it.date.toString(), it.planned, it.taken, it.logged) },
                    assumed = result.assumed,
                    skipped = result.skipped,
                )
            }
            fun date(day: Int) = data.date(day).toString()
            fun effectDto(metric: String, result: EffectResult, digits: Int) = TherapyEffectDto(
                metric = metric,
                before = result.comparison.before.rate?.let { Stats.round(it, digits) },
                after = result.comparison.after.rate?.let { Stats.round(it, digits) },
                beforeTotal = Stats.round(result.comparison.before.total, 1),
                afterTotal = Stats.round(result.comparison.after.total, 1),
                diff = result.comparison.diff?.let { Stats.round(it, digits) },
                low = result.comparison.low?.let { Stats.round(it, digits) },
                high = result.comparison.high?.let { Stats.round(it, digits) },
                category = result.comparison.category.name,
                beforeAboveUsual = result.beforeAboveUsual,
                daySelectionSensitive = result.daySelectionSensitive,
            )
            val changes = effects.map { effect ->
                TherapyChangeDto(
                    scheduleId = effect.change.scheduleId!!,
                    medicationDefId = effect.change.medicationId,
                    kind = effect.change.kind.name,
                    date = date(effect.change.day),
                    rampUpDays = effect.change.rampUpDays,
                    beforeFrom = effect.before.firstOrNull()?.let { date(it.first) },
                    beforeTo = effect.before.lastOrNull()?.let { date(it.last) },
                    afterFrom = effect.after.firstOrNull()?.let { date(it.first) },
                    afterTo = effect.after.lastOrNull()?.let { date(it.last) },
                    beforeDays = effect.reactions.comparison.before.calendarDays,
                    beforeIncluded = effect.reactions.comparison.before.includedDays,
                    afterDays = effect.reactions.comparison.after.calendarDays,
                    afterIncluded = effect.reactions.comparison.after.includedDays,
                    reactions = effectDto("REACTIONS", effect.reactions, 1),
                    burden = effectDto("BURDEN", effect.burden, 2),
                    confounders = effect.confounders.map { TherapyConfounderDto(it.kind, it.day?.let(::date), it.refId, it.detail, it.value) },
                    weeks = effect.weeks.map { TherapyWeekDto(date(it.startDay), it.segment, it.burden, it.reactionsPer30, it.energy) },
                    energy = effectDto("ENERGY", effect.energy, 2),
                    energyDaysBefore = effect.energy.comparison.before.includedDays,
                    energyDaysAfter = effect.energy.comparison.after.includedDays,
                )
            }
            val withRange = changes.sumOf { change -> listOfNotNull(change.reactions, change.burden, change.energy).count { it.low != null } }
            TherapyReportDto(params.from.toString(), params.to.toString(), TherapyEngine.WEEKS * 7, withRange, adherence, changes)
        }
    }

    fun overview(): OverviewDto {
        val today = today()
        val from = today.minusDays(36)
        val data = db.read { AnalysisData.load(it, zone, from, today, clock()) }
        val reactions = data.reactions(ReactionSource.entries.toSet(), 2)
        val reactionsPerDay = IntArray(data.days)
        reactions.forEach { r -> data.dayOf(r.start).takeIf { it in 0 until data.days }?.let { reactionsPerDay[it]++ } }

        fun values(key: String, day: Int): Double? = when (key) {
            "energy" -> data.logs[day]?.energy?.toDouble()
            "reactions" -> if (data.observed[day] || reactionsPerDay[day] > 0) {
                (reactionsPerDay[day] + if (reactionsPerDay[day] == 0 && data.untimedSymptomDays[day]) 1 else 0).toDouble()
            } else {
                null
            }
            "burden" -> data.burden[day]?.toDouble()
            "fluid" -> data.fluid[day]?.toDouble()
            "nightWakes" -> data.wakes(day)?.toDouble()
            else -> null
        }
        val last = data.days - 1
        fun aggregate(key: String, sum: Boolean, fromDay: Int, toDay: Int): Double? {
            val list = (maxOf(0, fromDay)..toDay).mapNotNull { values(key, it) }
            if (list.isEmpty()) return null
            return Stats.round(if (sum) list.sum() else list.average(), 2)
        }
        // A mean stands next to that of the week before only if both have about as many days. The quiet ones are those that
        // are missing: whoever begins to answer every evening would see everything get better.
        fun comparable(key: String): Boolean {
            val (now, before) = listOf(last - 6..last, last - 13..last - 7).map { week -> week.count { it >= 0 && values(key, it) != null } / 7.0 }
            return minOf(now, before) >= BeforeAfter.MIN_FILLED && abs(now - before) <= BeforeAfter.MAX_FILLED_GAP
        }
        val kpis = listOf("energy" to false, "reactions" to true, "burden" to false, "fluid" to false, "nightWakes" to false).map { (key, sum) ->
            KpiDto(
                key = key,
                aggregate = if (sum) "sum" else "avg",
                last7 = aggregate(key, sum, last - 6, last),
                previous7 = if (sum || comparable(key)) aggregate(key, sum, last - 13, last - 7) else null,
                last30 = aggregate(key, sum, last - 29, last),
            )
        }
        val sparkDays = (last - 29..last)
        val recent = db.read { conn ->
            val inputs = DayService.reactionInputs(conn, today.minusDays(90).toString(), today.toString())
            Reactions.cluster(inputs.events, inputs.episodes)
        }.sortedByDescending { it.start }.take(5)

        val hintParams = findings.params(null, null)
        val bounds = db.read(FindingsService::dataBounds)
        val hintReport = if (bounds != null) findings.triggerReport(hintParams) else null
        return OverviewDto(
            today = today.toString(),
            kpis = kpis,
            sparkDates = sparkDays.map { data.date(it).toString() },
            spark = kpis.map { it.key }.associateWith { key -> sparkDays.map { values(key, it) } },
            recentReactions = recent.map { reaction ->
                RecentReactionDto(
                    start = reaction.start,
                    date = reaction.date,
                    episodeId = reaction.episodeId,
                    grade = reaction.grade,
                    maxSeverity = reaction.maxSeverity,
                    organSystems = reaction.organSystems.sorted(),
                    approximate = reaction.approximate,
                    events = reaction.events.size,
                )
            },
            hints = hintReport?.results
                ?.filter { it.category == Category.SUSPICIOUS || it.category == Category.WATCH }
                ?.take(5)
                ?.map { findings.toDto(it, hintReport.engine.data) }
                .orEmpty(),
            hintsFrom = hintReport?.let { hintParams.from.toString() },
            hintsTo = hintReport?.let { hintParams.to.toString() },
            hintsTested = hintReport?.results?.count { it.tally.n >= TriggerEngine.MIN_N } ?: 0,
            hasData = bounds != null,
        )
    }

    private companion object {
        val EARLIEST: LocalDate = LocalDate.of(2000, 1, 1)
    }
}
