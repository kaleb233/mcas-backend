package com.mcas.server.analysis

import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reactions
import com.mcas.core.api.AdherenceDayDto
import com.mcas.core.store.string
import com.mcas.core.api.AdherenceDto
import com.mcas.core.api.AdherenceWeekDto
import com.mcas.core.api.AnalysisBlockDto
import com.mcas.core.api.CoExposureDto
import com.mcas.core.api.CorrelationDto
import com.mcas.core.api.CorrelationReportDto
import com.mcas.core.api.DayFeatureDto
import com.mcas.core.api.DayReportDto
import com.mcas.core.service.DayService
import com.mcas.core.service.Trials
import com.mcas.core.api.FoodStatDto
import com.mcas.core.api.FoodStatsDto
import com.mcas.core.api.KpiDto
import com.mcas.core.api.LatencyBinDto
import com.mcas.core.api.OverviewDto
import com.mcas.core.api.RecentReactionDto
import com.mcas.core.api.TherapyChangeDto
import com.mcas.core.api.TherapyConfounderDto
import com.mcas.core.api.TherapyEffectDto
import com.mcas.core.api.TherapyReportDto
import com.mcas.core.api.TherapyWeekDto
import com.mcas.core.api.TriggerCandidateDto
import com.mcas.core.api.TriggerDetailDto
import com.mcas.core.api.TriggerOccurrenceDto
import com.mcas.core.api.TriggerReportDto
import com.mcas.core.api.WithoutDto
import com.mcas.core.api.badRequest
import com.mcas.core.api.notFound
import com.mcas.server.db.Database
import com.mcas.server.db.SettingsStore
import com.mcas.core.store.query
import com.mcas.core.store.Sql
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** What to analyse: range, window and which observations count as reactions. */
data class AnalysisParams(
    val from: LocalDate,
    val to: LocalDate,
    val window: Window = Window.H0_8,
    val sources: Set<ReactionSource> = ReactionSource.entries.toSet(),
    val minSeverity: Int = 2,
)

/**
 * Entry point for all analyses. Results are cached per parameters and data version, so the
 * permutation tests only rerun after a change (or after ten minutes, because open windows close).
 */
class AnalysisService(
    private val db: Database,
    private val zone: ZoneId,
    private val clock: () -> Long,
) {
    private class Cached(val at: Long, val value: Any)

    private val cache = object : LinkedHashMap<Any, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, Cached>?) = size > CACHE_SIZE
    }

    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()

    /**
     * Data version for the cache. Challenges, lab values, files and stand tests are no analysis input, so
     * their edits do not count; vital signs only count for the correlations ([withVitals]).
     */
    internal fun version(conn: Sql, withVitals: Boolean = false): String {
        val ignored = (if (withVitals) IGNORED_TABLES - "vital_entries" else IGNORED_TABLES).joinToString { "'$it'" }
        val rev = conn.query("SELECT COALESCE(MAX(rev), 0) FROM change_log WHERE tbl NOT IN ($ignored)") { it.getLong(1) }.first()
        return "$rev:${SettingsStore.get(conn, SettingsStore.SERVER_EPOCH)}"
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> cached(key: Any, withVitals: Boolean = false, compute: () -> T): T {
        val fullKey = listOf(key, db.read { version(it, withVitals) })
        val now = clock()
        synchronized(cache) {
            cache[fullKey]?.takeIf { now - it.at < CACHE_MS }?.let { return it.value as T }
        }
        val value = compute()
        synchronized(cache) { cache[fullKey] = Cached(now, value) }
        return value
    }

    /**
     * Defaults: up to the last day with data (not after today), at most two years back. [days]
     * counts back from the end but never before the first day with data.
     */
    fun params(
        from: String?,
        to: String?,
        window: String? = null,
        sources: String? = null,
        minSeverity: String? = null,
        days: String? = null,
    ): AnalysisParams {
        val today = today()
        val bounds = db.read(::dataBounds)
        fun parse(value: String, name: String) = try {
            LocalDate.parse(value)
        } catch (_: DateTimeParseException) {
            badRequest("validation", "$name must be an ISO date")
        }
        val end = to?.let { parse(it, "to") } ?: minOf(bounds?.second ?: today, today)
        val span = days?.let { value -> value.toLongOrNull()?.takeIf { it in 1..MAX_DAYS } ?: badRequest("validation", "days must be 1-$MAX_DAYS") }
        val start = from?.let { parse(it, "from") }
            ?: span?.let { maxOf(bounds?.first ?: end, end.minusDays(it - 1)) }
            ?: maxOf(bounds?.first ?: end, end.minusDays(DEFAULT_DAYS - 1L))
        if (end.isBefore(start)) badRequest("validation", "to must not be before from")
        if (ChronoUnit.DAYS.between(start, end) > MAX_DAYS) badRequest("validation", "range too large")
        val chosenWindow = Window.parse(window) ?: badRequest("validation", "unknown window")
        val chosenSources = sources?.split(',')?.filter { it.isNotBlank() }?.map { name ->
            SOURCE_NAMES[name] ?: badRequest("validation", "unknown source $name")
        }?.toSet() ?: ReactionSource.entries.toSet()
        if (chosenSources.isEmpty()) badRequest("validation", "at least one source is required")
        val severity = minSeverity?.toIntOrNull()?.takeIf { it in 1..3 } ?: if (minSeverity == null) 2 else badRequest("validation", "minSeverity must be 1-3")
        return AnalysisParams(start, end, chosenWindow, chosenSources, severity)
    }

    private fun load(params: AnalysisParams): AnalysisData =
        db.read { AnalysisData.load(it, zone, params.from, params.to, clock()) }

    fun triggerReport(params: AnalysisParams): TriggerReport = cached("triggers" to params) {
        TriggerEngine(load(params), params.window, params.sources, params.minSeverity).run()
    }

    fun triggers(params: AnalysisParams): TriggerReportDto {
        val report = triggerReport(params)
        val engine = report.engine
        val data = engine.data
        return TriggerReportDto(
            from = params.from.toString(),
            to = params.to.toString(),
            days = data.days,
            observedDays = data.observed.count { it },
            window = params.window.key,
            sources = params.sources.map { sourceName(it) }.sorted(),
            minSeverity = params.minSeverity,
            reactions = engine.reactions.size,
            approximateReactions = engine.reactions.count { it.approximate },
            tested = report.results.count { it.tally.n >= TriggerEngine.MIN_N },
            threshold = report.threshold?.let { Stats.round(it, 2) },
            shifts = report.shifts,
            chanceWatch = Stats.round(report.chanceWatch, 2),
            blocks = engine.blocks.map { block ->
                AnalysisBlockDto(data.date(block.start).toString(), data.date(block.end - 1).toString(), block.reason, block.refId)
            },
            candidates = report.results.map { it.toDto(data) },
        )
    }

    fun trigger(key: String, params: AnalysisParams): TriggerDetailDto {
        val report = triggerReport(params)
        val engine = report.engine
        val result = report.results.firstOrNull { it.candidate.key == key } ?: notFound()
        val out = engine.realOutcomes
        val occurrences = engine.details(result.candidate).sortedByDescending { it.time }.map { detail ->
            val reaction = if (detail.onset >= 0) engine.reactions[out.reactionIndex[detail.onset]] else null
            val tag = if (result.candidate.isTag) engine.tagOccurrences[detail.index] else null
            val meal = if (result.candidate.isTag) null else engine.meals[detail.index]
            TriggerOccurrenceDto(
                time = detail.time,
                date = engine.data.date(detail.day).toString(),
                mealId = meal?.id,
                dayTagId = tag?.id,
                foodIds = meal?.foods.orEmpty(),
                status = detail.status.name,
                recent = detail.recent,
                expected = detail.expected?.let { Stats.round(it, 3) },
                reactionStart = reaction?.start,
                reactionDate = reaction?.date,
                delayMin = reaction?.let { ((it.start - detail.time) / 60_000).toInt() },
                severity = reaction?.maxSeverity,
                grade = reaction?.grade,
                organSystems = reaction?.organSystems?.sorted().orEmpty(),
                approximate = reaction?.approximate ?: false,
                episodeId = reaction?.episodeId,
            )
        }
        return TriggerDetailDto(result.toDto(engine.data), params.window.key, report.threshold?.let { Stats.round(it, 2) }, occurrences)
    }

    fun days(params: AnalysisParams, outcome: DayOutcome): DayReportDto {
        val report = cached(Triple("days", params.copy(window = Window.H0_8), outcome)) {
            DayEngine(load(params), outcome, params.sources, params.minSeverity).run()
        }
        return DayReportDto(
            from = params.from.toString(),
            to = params.to.toString(),
            outcome = outcome.name,
            sources = params.sources.map { sourceName(it) }.sorted(),
            minSeverity = params.minSeverity,
            days = report.engine.analysedDays,
            badDays = report.engine.badDays,
            tested = report.results.count { it.tally.n >= TriggerEngine.MIN_N },
            threshold = report.threshold?.let { Stats.round(it, 2) },
            shifts = report.shifts,
            chanceWatch = Stats.round(report.chanceWatch, 2),
            features = report.results.map { result ->
                val interval = result.ratioInterval
                DayFeatureDto(
                    key = result.feature.key,
                    kind = result.feature.kind.name,
                    refId = result.feature.refId,
                    lag = result.feature.lag,
                    n = result.tally.n,
                    notAssessable = result.tally.notAssessable,
                    observed = result.tally.observed,
                    expected = Stats.round(result.tally.expected, 2),
                    ratio = result.ratio?.let { Stats.round(it, 2) },
                    ratioLow = interval?.first?.let { Stats.round(it, 2) },
                    ratioHigh = interval?.second?.let { Stats.round(it, 2) },
                    z = Stats.round(result.tally.z, 2),
                    category = result.category.name,
                    excessRiskUpper = result.excessRiskUpper?.let { Stats.round(it, 3) },
                )
            },
        )
    }

    fun correlations(params: AnalysisParams): CorrelationReportDto = cached("correlations" to params.copy(window = Window.H0_8), withVitals = true) {
        val data = load(params)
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
        val params = params(null, null)
        val report = triggerReport(params)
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
    fun watchList(): Set<String> = cached("watch") {
        val params = params(null, null)
        val engine = TriggerEngine(load(params), params.window, params.sources, params.minSeverity)
        engine.evaluate(engine.context(params.window), engine.realOutcomes)
            .filter { (_, tally) -> tally.n >= TriggerEngine.MIN_N && tally.observed >= 2 && tally.z >= TriggerEngine.WATCH_Z }
            .keys.map { it.key }.toSet()
    }

    /** Adherence and before/after comparisons for all recorded therapy phases. */
    fun therapy(): TherapyReportDto = cached("therapy") {
        val params = params(null, null)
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

        val hintParams = params(null, null)
        val bounds = db.read(::dataBounds)
        val hintReport = if (bounds != null) triggerReport(hintParams) else null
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
                ?.map { it.toDto(hintReport.engine.data) }
                .orEmpty(),
            hintsFrom = hintReport?.let { hintParams.from.toString() },
            hintsTo = hintReport?.let { hintParams.to.toString() },
            hintsTested = hintReport?.results?.count { it.tally.n >= TriggerEngine.MIN_N } ?: 0,
            hasData = bounds != null,
        )
    }

    private fun CandidateResult.toDto(data: AnalysisData): TriggerCandidateDto {
        val interval = ratioInterval
        return TriggerCandidateDto(
            key = candidate.key,
            kind = candidate.kind.name,
            refId = candidate.refId,
            exposures = exposures,
            n = tally.n,
            notAssessable = tally.notAssessable,
            observed = tally.observed,
            expected = Stats.round(tally.expected, 2),
            ratio = ratio?.let { Stats.round(it, 2) },
            ratioLow = interval?.first?.let { Stats.round(it, 2) },
            ratioHigh = interval?.second?.let { Stats.round(it, 2) },
            z = Stats.round(tally.z, 2),
            category = category.name,
            excessRiskUpper = excessRiskUpper?.let { Stats.round(it, 3) },
            latency = latency.map { (window, t) -> LatencyBinDto(window.key, t.n, t.observed, Stats.round(t.expected, 2)) },
            sameMeal = sameMeal.map { CoExposureDto(it.key, it.count, it.share) },
            before = before.map { CoExposureDto(it.key, it.count, it.share) },
            without = without?.let { (key, t) ->
                WithoutDto(key, t.n, t.observed, Stats.round(t.expected, 2), if (t.expected > 0) Stats.round(t.observed / t.expected, 2) else null)
            },
            severe = severe,
            masked = masked,
            lastSeen = lastSeenDay?.let { data.date(it).toString() },
            medianLatencyMin = medianLatencyMin,
        )
    }

    companion object {
        /** First and last date with any entry. */
        fun dataBounds(conn: Sql): Pair<LocalDate, LocalDate>? {
            val tables = listOf("meal_entries", "daily_logs", "day_tags", "drink_entries", "symptom_entries", "episodes")
            val sql = tables.joinToString(" UNION ALL ") { "SELECT MIN(date), MAX(date) FROM $it WHERE deleted = 0" }
            val bounds = conn.query(sql) { it.getString(1) to it.getString(2) }
                .mapNotNull { (first, last) -> if (first != null && last != null) first to last else null }
            if (bounds.isEmpty()) return null
            return LocalDate.parse(bounds.minOf { it.first }) to LocalDate.parse(bounds.maxOf { it.second })
        }

        /** Not analysed at all; vital_entries only by the correlations. */
        private val IGNORED_TABLES = listOf("food_challenges", "lab_tests", "lab_results", "attachments", "stand_tests", "profile", "usual_meals", "vital_entries")

        const val DEFAULT_DAYS = 730
        private val EARLIEST = LocalDate.of(2000, 1, 1)
        const val MAX_DAYS = 3660L
        private const val CACHE_SIZE = 24
        private const val CACHE_MS = 10 * 60 * 1000L
        val SOURCE_NAMES = mapOf("symptoms" to ReactionSource.SYMPTOM, "episodes" to ReactionSource.EPISODE, "tags" to ReactionSource.TAG)

        fun sourceName(source: ReactionSource) = SOURCE_NAMES.entries.first { it.value == source }.key
    }
}
