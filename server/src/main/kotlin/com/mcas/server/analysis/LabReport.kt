package com.mcas.server.analysis

import com.mcas.server.api.DayService
import com.mcas.server.api.LabPointDto
import com.mcas.server.api.LabReportDto
import com.mcas.server.api.LabResultDto
import com.mcas.server.api.LabSeriesDto
import com.mcas.server.api.LabTestDto
import com.mcas.server.api.LabTestReportDto
import com.mcas.server.api.TryptaseBaselineDto
import com.mcas.server.api.TryptaseRuleDto
import com.mcas.server.api.toLabResultDto
import com.mcas.server.api.toLabTestDto
import com.mcas.server.db.RowStore
import com.mcas.server.db.Seeds
import com.mcas.server.db.Tables
import com.mcas.server.db.query
import java.math.BigDecimal
import java.sql.Connection
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lab values per test (series per group of comparable units, reference flags) and the tryptase
 * 20 % + 2 rule (Valent et al. 2012 consensus, algorithm 2019): an event-related tryptase of at least
 * 1.2 × baseline + 2 ng/ml meets the consensus criterion for mast cell activation. The report only
 * shows the arithmetic and its caveats – the assessment belongs to a doctor.
 */
object LabReport {
    const val MET = "MET"
    const val NOT_MET = "NOT_MET"
    const val UNCLEAR = "UNCLEAR"
    const val NO_BASELINE = "NO_BASELINE"
    const val UNIT_NOT_COMPARABLE = "UNIT_NOT_COMPARABLE"
    const val NO_VALUE = "NO_VALUE"

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private val NG_PER_ML = LabUnits.parse("ng/ml")!!
    private val FACTOR = BigDecimal("1.2")
    private val OFFSET = BigDecimal(2)

    fun build(conn: Connection, store: RowStore, zone: ZoneId): LabReportDto {
        val tests = store.list(conn, Tables.labTests, "deleted = 0").map { it.toLabTestDto() }
        val results = store.list(conn, Tables.labResults, "deleted = 0", orderBy = "date, COALESCE(timestamp, 0), rowid")
            .map { it.toLabResultDto() }
        val byTest = results.groupBy { it.labTestId }
        val reports = tests.mapNotNull { test -> byTest[test.id]?.let { testReport(test, it, zone) } }
        val tryptase = tests.firstOrNull { it.seedKey == Seeds.TRYPTASE }?.let { test ->
            val values = byTest[test.id].orEmpty()
            val episodes = episodeStarts(conn, values.filter { it.context == "ACUTE" }.mapNotNull { it.episodeId }.toSet())
            val reactions = values.filter { it.context == "BASELINE" && it.value != null }.associate { baseline ->
                baseline.id to reactionWindows(conn, baseline.date)
            }
            tryptaseRules(test, values, episodes, reactions, zone)
        }.orEmpty()
        return LabReportDto(reports, tryptase)
    }

    // ---- Series ------------------------------------------------------------------------------

    fun testReport(test: LabTestDto, values: List<LabResultDto>, zone: ZoneId): LabTestReportDto {
        val sorted = values.sortedWith(compareBy({ plotTime(it, zone) }, { it.createdAt }))
        val latest = sorted.lastOrNull()
        return LabTestReportDto(test.id, values.size, latest, latest?.let(::flag), series(test, sorted, zone))
    }

    fun series(test: LabTestDto, values: List<LabResultDto>, zone: ZoneId): List<LabSeriesDto> {
        val target = LabUnits.parse(test.unit)
        val numeric = values.filter { it.value != null }
        val groups = numeric.groupBy { value ->
            LabUnits.parse(value.unit)?.let { "dim:${it.dimension}" } ?: "raw:${value.unit?.trim().orEmpty()}"
        }
        return groups.map { (key, members) ->
            val parsedGroup = key.startsWith("dim:")
            val unit: String? = when {
                !parsedGroup -> members.first().unit?.trim()?.takeIf { it.isNotEmpty() }
                target != null && "dim:${target.dimension}" == key -> test.unit
                else -> members.groupingBy { it.unit!!.trim() }.eachCount().maxByOrNull { it.value }!!.key
            }
            val to = if (parsedGroup) LabUnits.parse(unit) else null
            val points = members.map { value ->
                val from = if (parsedGroup) LabUnits.parse(value.unit) else null
                fun conv(x: Double?): Double? =
                    x?.let { if (from != null && to != null) LabUnits.convert(BigDecimal.valueOf(it), from, to)!!.toDouble() else it }
                LabPointDto(
                    resultId = value.id,
                    date = value.date,
                    time = plotTime(value, zone),
                    timed = value.timestamp != null,
                    value = conv(value.value)!!,
                    comparator = value.comparator,
                    converted = from != null && to != null && from.exp10 != to.exp10,
                    refLow = conv(value.refLow),
                    refHigh = conv(value.refHigh),
                    context = value.context,
                    flag = flag(value),
                )
            }
            LabSeriesDto(unit, points)
        }.sortedWith(compareBy({ if (target != null && it.unit == test.unit) 0 else 1 }, { -it.points.size }))
    }

    /** HIGH/LOW against the value's own reference; values at a limit ("< 5") only when that settles it. */
    fun flag(value: LabResultDto): String? {
        val v = value.value ?: return null
        val low = value.refLow
        val high = value.refHigh
        return when (value.comparator) {
            "<" -> if (low != null && v <= low) "LOW" else null
            "<=" -> if (low != null && v < low) "LOW" else null
            ">" -> if (high != null && v >= high) "HIGH" else null
            ">=" -> if (high != null && v > high) "HIGH" else null
            else -> when {
                high != null && v > high -> "HIGH"
                low != null && v < low -> "LOW"
                else -> null
            }
        }
    }

    private fun plotTime(value: LabResultDto, zone: ZoneId): Long =
        value.timestamp ?: LocalDate.parse(value.date).atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()

    // ---- Tryptase rule -----------------------------------------------------------------------

    /** Start and end of a symptomatic stretch: an episode (open = 6 h) or a symptom/live tag (+ its duration). */
    data class Window(val start: Long, val end: Long)

    data class ReactionWindows(val windows: List<Window>, val untimedSymptomDates: Set<String>)

    data class EpisodeStart(val start: Long)

    private data class Bound(val value: BigDecimal?, val open: Boolean)

    private data class Interval(val low: Bound, val high: Bound)

    private data class Candidate(val result: LabResultDto, val ngPerMl: BigDecimal, val afterReaction: Boolean, val hoursAfter: Double?)

    fun tryptaseRules(
        test: LabTestDto,
        values: List<LabResultDto>,
        episodes: Map<String, EpisodeStart>,
        reactions: Map<String, ReactionWindows>,
        zone: ZoneId,
    ): List<TryptaseRuleDto> {
        val display = test.unit?.takeIf { LabUnits.parse(it)?.dimension == NG_PER_ML.dimension } ?: "ng/ml"
        val displayUnit = LabUnits.parse(display)!!
        fun shown(ngPerMl: BigDecimal): Double = LabUnits.convert(ngPerMl, NG_PER_ML, displayUnit)!!.toDouble()

        val numericBaselines = values.filter { it.context == "BASELINE" && it.value != null }
        val baselines = numericBaselines.mapNotNull { baseline ->
            val unit = LabUnits.parse(baseline.unit)?.takeIf { it.dimension == NG_PER_ML.dimension } ?: return@mapNotNull null
            val (after, hours) = afterReaction(baseline, reactions[baseline.id], zone)
            Candidate(baseline, LabUnits.convert(BigDecimal.valueOf(baseline.value!!), unit, NG_PER_ML)!!, after, hours)
        }

        return values.filter { it.context == "ACUTE" }.sortedByDescending { plotTime(it, zone) }.map { acute ->
            val (timing, latency) = timing(acute, episodes)
            val unit = LabUnits.parse(acute.unit)?.takeIf { it.dimension == NG_PER_ML.dimension }
            val acuteNg = if (acute.value != null && unit != null) LabUnits.convert(BigDecimal.valueOf(acute.value), unit, NG_PER_ML) else null
            fun result(outcome: String, baseline: TryptaseBaselineDto? = null, alternatives: List<TryptaseBaselineDto> = emptyList(), notes: List<String> = emptyList()) =
                TryptaseRuleDto(
                    resultId = acute.id, date = acute.date, timestamp = acute.timestamp, episodeId = acute.episodeId,
                    unit = display, value = acuteNg?.let(::shown) ?: acute.value, comparator = acute.comparator,
                    outcome = outcome, baseline = baseline, alternatives = alternatives,
                    timing = timing, latencyMin = latency, notes = notes,
                )
            when {
                acute.value == null -> result(NO_VALUE)
                acuteNg == null -> result(UNIT_NOT_COMPARABLE)
                baselines.isEmpty() -> result(if (numericBaselines.isEmpty()) NO_BASELINE else UNIT_NOT_COMPARABLE)
                else -> {
                    val acuteInterval = interval(acuteNg, acute.comparator)
                    val distance = { c: Candidate -> abs(plotTime(c.result, zone) - plotTime(acute, zone)) }
                    val order = compareBy<Candidate>(distance).thenBy { plotTime(it.result, zone) }
                    val pool = baselines.filter { !it.afterReaction }.ifEmpty { baselines }
                    val chosen = pool.minWith(order)
                    fun dto(c: Candidate): TryptaseBaselineDto {
                        val threshold = thresholdOf(interval(c.ngPerMl, c.result.comparator))
                        val bound = threshold.high.value ?: threshold.low.value!!
                        return TryptaseBaselineDto(
                            resultId = c.result.id, date = c.result.date, timestamp = c.result.timestamp,
                            value = shown(c.ngPerMl), comparator = c.result.comparator,
                            threshold = shown(bound), thresholdComparator = c.result.comparator,
                            outcome = outcome(acuteInterval, threshold),
                            afterReaction = c.afterReaction, hoursAfterReaction = c.hoursAfter,
                        )
                    }
                    val chosenDto = dto(chosen)
                    val depends = pool.map { dto(it).outcome }.distinct().size > 1
                    val notes = buildList {
                        if (chosenDto.outcome == MET && timing in setOf("LATE", "BEFORE_ONSET")) add("OUTSIDE_WINDOW")
                        if (chosenDto.outcome == NOT_MET && timing in setOf("EARLY", "LATE", "BEFORE_ONSET")) add("LOW_INFORMATIVE")
                        if (chosen.afterReaction) add("BASELINE_AFTER_REACTION")
                        if (depends) add("DEPENDS_ON_BASELINE")
                    }
                    val alternatives = baselines.filter { it !== chosen }.sortedWith(order).take(5).map(::dto)
                    result(chosenDto.outcome, chosenDto, alternatives, notes)
                }
            }
        }
    }

    private fun interval(value: BigDecimal, comparator: String?): Interval = when (comparator) {
        "<" -> Interval(Bound(BigDecimal.ZERO, false), Bound(value, true))
        "<=" -> Interval(Bound(BigDecimal.ZERO, false), Bound(value, false))
        ">" -> Interval(Bound(value, true), Bound(null, false))
        ">=" -> Interval(Bound(value, false), Bound(null, false))
        else -> Interval(Bound(value, false), Bound(value, false))
    }

    private fun thresholdOf(baseline: Interval): Interval {
        fun map(bound: Bound) = Bound(bound.value?.let { it.multiply(FACTOR).add(OFFSET) }, bound.open)
        return Interval(map(baseline.low), map(baseline.high))
    }

    /** MET when the acute value reaches the threshold for every value the "<"/">" ranges allow, NOT_MET when it never can. */
    private fun outcome(acute: Interval, threshold: Interval): String {
        val thresholdHigh = threshold.high.value
        if (thresholdHigh != null && acute.low.value!! >= thresholdHigh) return MET
        val acuteHigh = acute.high.value ?: return UNCLEAR
        val compared = acuteHigh.compareTo(threshold.low.value!!)
        if (compared < 0 || (compared == 0 && (acute.high.open || threshold.low.open))) return NOT_MET
        return UNCLEAR
    }

    private fun timing(acute: LabResultDto, episodes: Map<String, EpisodeStart>): Pair<String, Int?> {
        val time = acute.timestamp ?: return "UNKNOWN" to null
        val episode = acute.episodeId?.let { episodes[it] } ?: return "UNKNOWN" to null
        val latency = time - episode.start
        val band = when {
            latency < 0 -> "BEFORE_ONSET"
            latency < 30 * MINUTE -> "EARLY"
            latency <= 2 * HOUR -> "OPTIMAL"
            latency <= 4 * HOUR -> "WINDOW"
            else -> "LATE"
        }
        return band to (latency / MINUTE).toInt()
    }

    /** During a reaction or less than 24 h after its end (severity ≥ 2, all sources); untimed values are judged by day. */
    private fun afterReaction(baseline: LabResultDto, windows: ReactionWindows?, zone: ZoneId): Pair<Boolean, Double?> {
        if (windows == null) return false to null
        val date = LocalDate.parse(baseline.date)
        val untimedNear = baseline.date in windows.untimedSymptomDates || date.minusDays(1).toString() in windows.untimedSymptomDates
        val time = baseline.timestamp
        if (time == null) {
            val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val near = untimedNear || windows.windows.any { it.start < dayEnd && it.end + 24 * HOUR > dayStart }
            return near to null
        }
        if (windows.windows.any { time in it.start..it.end }) return true to 0.0
        val since = windows.windows.filter { it.end < time && time - it.end < 24 * HOUR }.minOfOrNull { time - it.end }
        if (since != null) return true to ((since.toDouble() / HOUR) * 10).roundToInt() / 10.0
        return untimedNear to null
    }

    private fun episodeStarts(conn: Connection, ids: Set<String>): Map<String, EpisodeStart> {
        if (ids.isEmpty()) return emptyMap()
        val placeholders = ids.joinToString(",") { "?" }
        return conn.query("SELECT id, startTime FROM episodes WHERE deleted = 0 AND id IN ($placeholders)", *ids.toTypedArray()) {
            it.getString(1) to EpisodeStart(it.getLong(2))
        }.toMap()
    }

    /** Reactions that could overlap the day of a baseline draw or the 24 h before it. */
    private fun reactionWindows(conn: Connection, date: String): ReactionWindows {
        val day = LocalDate.parse(date)
        val inputs = DayService.reactionInputs(conn, day.minusDays(3).toString(), day.toString(), minSeverity = 2)
        val windows = inputs.episodes.map { Window(it.start, it.end ?: (it.start + Reactions.OPEN_EPISODE_MS)) } +
            inputs.events.map { Window(it.time, it.time + (it.durationMin ?: 0) * MINUTE) }
        return ReactionWindows(windows, inputs.untimedSymptomDates)
    }
}
