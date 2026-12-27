package com.mcas.core.service

import com.mcas.core.analysis.AnalysisData
import com.mcas.core.analysis.CandidateResult
import com.mcas.core.analysis.DayEngine
import com.mcas.core.analysis.DayOutcome
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Stats
import com.mcas.core.analysis.TriggerEngine
import com.mcas.core.analysis.TriggerReport
import com.mcas.core.analysis.Window
import com.mcas.core.api.AnalysisBlockDto
import com.mcas.core.api.CoExposureDto
import com.mcas.core.api.DayFeatureDto
import com.mcas.core.api.DayReportDto
import com.mcas.core.api.LatencyBinDto
import com.mcas.core.api.TriggerCandidateDto
import com.mcas.core.api.TriggerDetailDto
import com.mcas.core.api.TriggerOccurrenceDto
import com.mcas.core.api.TriggerReportDto
import com.mcas.core.api.WithoutDto
import com.mcas.core.api.badRequest
import com.mcas.core.api.notFound
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.query
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** What to analyse: range, window and which observations count as reactions. */
data class AnalysisParams(
    val from: LocalDate,
    val to: LocalDate,
    val window: Window = Window.H0_8,
    val sources: Set<ReactionSource> = ReactionSource.entries.toSet(),
    val minSeverity: Int = 2,
)

/**
 * What stands out in the data (docs/analysis.md, ADR 0026): what reactions follow more often than expected, and what goes along
 * with bad days. The server and a phone that keeps its own data calculate the same. Nothing here ever writes, least of all how
 * well a food is tolerated.
 *
 * Results are cached per parameters as long as the data is the same, so the permutation tests only rerun after a change (or after
 * ten minutes, because open windows close). The data is read in one go and analysed after that, so nobody waits for the database.
 */
class FindingsService(
    private val db: SqlDatabase,
    private val zone: ZoneId,
    private val clock: () -> Long,
    /** How many results are kept; each holds the data it was made from, about 10 MB for two years. */
    private val cacheSize: Int = 24,
) {
    private class Cached(val version: String, val withVitals: Boolean, val at: Long, val value: Any)

    private val cache = object : LinkedHashMap<Any, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, Cached>?) = size > cacheSize
    }

    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()

    /**
     * Data version for the cache: the newest change with its time, for a restored backup counts on from an earlier one. Challenges,
     * lab values, files and stand tests are no analysis input, so their edits do not count; vital signs only count for the
     * correlations ([withVitals]).
     */
    fun version(conn: Sql, withVitals: Boolean = false): String {
        val ignored = (if (withVitals) IGNORED_TABLES - "vital_entries" else IGNORED_TABLES).joinToString { "'$it'" }
        return conn.query("SELECT rev, at FROM change_log WHERE tbl NOT IN ($ignored) ORDER BY rev DESC LIMIT 1") { "${it.getLong(1)}:${it.getLong(2)}" }.firstOrNull() ?: "0"
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> cached(key: Any, withVitals: Boolean = false, compute: () -> T): T {
        val version = db.read { version(it, withVitals) }
        val now = clock()
        // The clock may have been set back since.
        fun Cached.fresh() = now - at in 0 until CACHE_MS
        synchronized(cache) {
            cache[key]?.takeIf { it.version == version && it.fresh() }?.let { return it.value as T }
        }
        val value = compute()
        synchronized(cache) {
            // What was found in data that has changed since is of no use to anyone any more, and big.
            cache.values.removeAll { !it.fresh() || it.withVitals == withVitals && it.version != version }
            cache[key] = Cached(version, withVitals, now, value)
        }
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
        val span = days?.let { value -> value.toLongOrNull()?.takeIf { it in 1..MAX_DAYS } ?: badRequest("validation", "days must be 1-$MAX_DAYS") } ?: DEFAULT_DAYS
        // Begun just after midnight, a diary lies in the future for a clock further west.
        val start = from?.let { parse(it, "from") } ?: minOf(end, maxOf(bounds?.first ?: end, end.minusDays(span - 1)))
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

    /** The parameters of a call to one of the analysis endpoints. */
    fun params(p: Params): AnalysisParams = params(p.query("from"), p.query("to"), p.query("window"), p.query("sources"), p.query("minSeverity"), p.query("days"))

    fun load(params: AnalysisParams): AnalysisData =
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
            candidates = report.results.map { toDto(it, data) },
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
        return TriggerDetailDto(toDto(result, engine.data), params.window.key, report.threshold?.let { Stats.round(it, 2) }, occurrences)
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
                    severe = result.severe,
                )
            },
        )
    }

    fun toDto(result: CandidateResult, data: AnalysisData): TriggerCandidateDto = with(result) {
        val interval = ratioInterval
        TriggerCandidateDto(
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

        private const val DEFAULT_DAYS = 730L
        private const val MAX_DAYS = 3660L
        private const val CACHE_MS = 10 * 60 * 1000L
        private val SOURCE_NAMES = mapOf("symptoms" to ReactionSource.SYMPTOM, "episodes" to ReactionSource.EPISODE, "tags" to ReactionSource.TAG)

        fun sourceName(source: ReactionSource) = SOURCE_NAMES.entries.first { it.value == source }.key
    }
}
