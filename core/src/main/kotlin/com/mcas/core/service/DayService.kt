package com.mcas.core.service

import com.mcas.core.api.badRequest
import com.mcas.core.analysis.EpisodeSpan
import com.mcas.core.store.string
import com.mcas.core.analysis.NightNormalization
import com.mcas.core.analysis.ReactionEvent
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reactions
import com.mcas.core.analysis.RestingVitals
import com.mcas.core.analysis.StandTestEvaluator
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.RowStore
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.Sql
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayMedicationDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.TimelineDto
import com.mcas.core.analysis.Safety
import com.mcas.core.Rules

/** A SYMPTOM tag that was not logged live: it has no [time], or one that was entered later. */
data class UntimedSymptom(val id: String, val date: String, val organSystem: String, val time: Long?, val createdAt: Long)

/** What the reaction logic needs for a date range, loaded in one go. */
data class ReactionInputs(
    val events: List<ReactionEvent>,
    val episodes: List<EpisodeSpan>,
    /** Day-level symptom observations: entries of any severity and all SYMPTOM tags (timed or not). */
    val symptomsByDate: Map<String, List<Pair<String, Int>>>,
    val untimedSymptoms: List<UntimedSymptom>,
) {
    /** Dates that have a SYMPTOM tag without time (only usable at day level). */
    val untimedSymptomDates: Set<String> = untimedSymptoms.map { it.date }.toSet()
}

/**
 * Days, episodes and the timeline as the journal shows them. [fileExists] tells whether an attachment's file (by
 * SHA-256) is still on disk; the phone has no files and answers false.
 */
class DayService(
    private val db: SqlDatabase,
    private val store: RowStore,
    private val zone: ZoneId,
    private val fileExists: (String) -> Boolean,
) {

    fun detail(date: String): DayDetailDto = db.read { conn ->
        fun where() = "deleted = 0 AND date = ?"
        DayDetailDto(
            date = date,
            dailyLog = store.dailyLogByDate(conn, date)?.takeUnless { it.deleted }?.toDailyLogDto(),
            drinks = store.list(conn, Tables.drinkEntries, where(), listOf(date), "timestamp").map { it.toDrinkDto() },
            meals = store.list(conn, Tables.mealEntries, where(), listOf(date), "timestamp").map { it.toMealDto() },
            medications = store.list(conn, Tables.medicationEntries, where(), listOf(date), "timestamp").map { it.toMedicationEntryDto() },
            dayTags = store.list(conn, Tables.dayTags, where(), listOf(date), "COALESCE(timestamp, 0)").map { it.toDayTagDto() },
            nightEntries = store.list(conn, Tables.nightEntries, where(), listOf(date), "wakeTime").map { it.toNightEntryDto() },
            symptoms = store.list(conn, Tables.symptomEntries, where(), listOf(date), "timestamp").map { it.toSymptomEntryDto() },
            episodes = store.list(conn, Tables.episodes, where(), listOf(date), "startTime").map { it.toEpisodeDto() },
            labResults = store.list(conn, Tables.labResults, where(), listOf(date), "COALESCE(timestamp, 0), rowid").map { it.toLabResultDto() },
            attachments = store.list(conn, Tables.attachments, where(), listOf(date), "COALESCE(timestamp, 0), rowid")
                .map { it.toAttachmentDto(available = fileExists(it.data["sha256"] as String)) },
            vitals = store.list(conn, Tables.vitalEntries, where(), listOf(date), "timestamp, rowid").map { it.toVitalDto() },
            standTests = store.list(conn, Tables.standTests, where(), listOf(date), "startTime, rowid")
                .map { StandTestEvaluator.item(it.toStandTestDto()) },
            standing = LocalDate.parse(date).let { StandingIntakes.between(conn, it, it, zone) },
            usualMeals = UsualMeals.ofDay(conn, store, LocalDate.parse(date), zone),
            trials = LocalDate.parse(date).let { Trials.days(conn, it, it, SchedulePlan.date(store.now(), zone), zone) },
        )
    }

    /** One summary per date that has any data, ascending. */
    fun summaries(from: String, to: String): List<DaySummaryDto> {
        val start = LocalDate.parse(from)
        val end = LocalDate.parse(to)
        if (end.isBefore(start)) badRequest("validation", "to must not be before from")
        if (ChronoUnit.DAYS.between(start, end) > 3700) badRequest("validation", "range too large")

        return db.read { conn ->
            val logs = store.list(conn, Tables.dailyLogs, "deleted = 0 AND date BETWEEN ? AND ?", listOf(from, to))
                .associateBy({ it.data["date"] as String }, { it.toDailyLogDto() })

            val fluidDay = HashMap<String, Int>()
            val fluidNight = HashMap<String, Int>()
            conn.query(
                "SELECT date, isNight, SUM(volumeMl) FROM drink_entries WHERE deleted = 0 AND date BETWEEN ? AND ? GROUP BY date, isNight",
                from, to,
            ) { rs ->
                val target = if (rs.getInt(2) != 0) fluidNight else fluidDay
                target.merge(rs.string(1), rs.getInt(3), Int::plus)
            }
            val nightWakes = HashMap<String, Int>()
            conn.query(
                "SELECT date, COUNT(*), COALESCE(SUM(drinkVolumeMl), 0) FROM night_entries WHERE deleted = 0 AND date BETWEEN ? AND ? GROUP BY date",
                from, to,
            ) { rs ->
                nightWakes[rs.string(1)] = rs.getInt(2)
                fluidNight.merge(rs.string(1), rs.getInt(3), Int::plus)
            }
            val mealCount = HashMap<String, Int>()
            conn.query(
                "SELECT date, COUNT(*) FROM meal_entries WHERE deleted = 0 AND date BETWEEN ? AND ? GROUP BY date",
                from, to,
            ) { rs -> mealCount[rs.string(1)] = rs.getInt(2) }
            val foods = HashMap<String, LinkedHashSet<String>>()
            conn.query(
                """
                SELECT m.date, x.foodItemId FROM meal_entries m
                JOIN ${Tables.MEAL_FOODS} x ON x.mealEntryId = m.id
                WHERE m.deleted = 0 AND m.date BETWEEN ? AND ?
                ORDER BY m.timestamp
                """.trimIndent(),
                from, to,
            ) { rs -> foods.getOrPut(rs.string(1)) { LinkedHashSet() }.add(rs.string(2)) }
            val meds = HashMap<String, MutableList<DayMedicationDto>>()
            conn.query(
                "SELECT date, medicationDefId, dose FROM medication_entries WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY timestamp",
                from, to,
            ) { rs ->
                val dose = rs.getDouble(3).takeUnless { rs.wasNull() }
                meds.getOrPut(rs.string(1)) { mutableListOf() }.add(DayMedicationDto(rs.string(2), dose))
            }
            val tags = HashMap<String, LinkedHashSet<String>>()
            conn.query(
                "SELECT date, tagId FROM day_tags WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY COALESCE(timestamp, 0)",
                from, to,
            ) { rs -> tags.getOrPut(rs.string(1)) { LinkedHashSet() }.add(rs.string(2)) }

            // Only what was left out: that the rest was taken goes without saying and makes no day one with data.
            val skipped = if (store.list(conn, Tables.intakeExceptions, "deleted = 0 AND taken = 0 AND date BETWEEN ? AND ?", listOf(from, to)).isEmpty()) {
                emptyMap()
            } else {
                StandingIntakes.between(conn, start, end, zone).filter { !it.taken }.groupBy({ it.date }, { it.medicationDefId })
            }

            val inputs = reactionInputs(conn, from, to)
            val reactionsByDate = Reactions.cluster(inputs.events, inputs.episodes).groupingBy { it.date }.eachCount()
            val maxGrade = inputs.episodes.groupBy { it.date }.mapValues { (_, list) -> list.maxOf { it.grade } }
            val vitals = RestingVitals.daily(RestingVitals.load(conn, from, to), RestingVitals.reactionWindows(inputs.events, inputs.episodes))

            val dates = sortedSetOf<String>().apply {
                addAll(logs.keys); addAll(fluidDay.keys); addAll(fluidNight.keys); addAll(mealCount.keys)
                addAll(meds.keys); addAll(tags.keys); addAll(nightWakes.keys); addAll(inputs.symptomsByDate.keys)
                addAll(inputs.episodes.map { it.date }); addAll(vitals.keys); addAll(skipped.keys)
            }
            dates.filter { it in from..to }.map { date ->
                val timedReactions = reactionsByDate[date] ?: 0
                val reactionCount = if (timedReactions == 0 && date in inputs.untimedSymptomDates) 1 else timedReactions
                DaySummaryDto(
                    date = date,
                    dailyLog = logs[date],
                    fluidDayMl = fluidDay[date] ?: 0,
                    fluidNightMl = fluidNight[date] ?: 0,
                    mealCount = mealCount[date] ?: 0,
                    foodIds = foods[date]?.toList().orEmpty(),
                    medications = meds[date].orEmpty(),
                    tagIds = tags[date]?.toList().orEmpty(),
                    nightWakeCount = nightWakes[date] ?: 0,
                    symptomBurden = burden(inputs.symptomsByDate[date].orEmpty()),
                    reactionCount = reactionCount,
                    maxEpisodeGrade = maxGrade[date],
                    vitals = vitals[date].orEmpty(),
                    skippedMedicationIds = skipped[date].orEmpty(),
                )
            }
        }
    }

    /** Reactions with what belongs to them, newest first. */
    fun episodes(from: String, to: String): List<EpisodeSummaryDto> = db.read { conn ->
        val episodes = store.list(conn, Tables.episodes, "deleted = 0 AND date BETWEEN ? AND ?", listOf(from, to), "startTime DESC")
            .map { it.toEpisodeDto() }
        if (episodes.isEmpty()) return@read emptyList()
        fun reach(episode: EpisodeDto) = (episode.endTime ?: (episode.startTime + Reactions.OPEN_EPISODE_MS)) + Reactions.EPISODE_TAIL_MS
        // The doctor flag as the analysis sees it: loaded from a day before the range to a day after the longest
        // reaction, so symptoms around its edges count.
        val until = maxOf(LocalDate.parse(to), Instant.ofEpochMilli(episodes.maxOf(::reach)).atZone(zone).toLocalDate())
        val inputs = reactionInputs(conn, LocalDate.parse(from).minusDays(1).toString(), until.plusDays(1).toString())
        val critical = Reactions.cluster(inputs.events, inputs.episodes)
            .mapNotNull { reaction -> reaction.episodeId?.let { it to Safety.critical(reaction) } }
            .toMap()
        episodes.map { episode ->
            val end = reach(episode)
            val symptoms = conn.query(
                """
                SELECT id, symptomDefId FROM symptom_entries
                WHERE deleted = 0 AND (episodeId = ? OR (timestamp BETWEEN ? AND ?))
                ORDER BY timestamp
                """.trimIndent(),
                episode.id, episode.startTime - Reactions.EPISODE_LEAD_MS, end,
            ) { it.string(1) to it.string(2) }
            val medications = conn.query(
                "SELECT id FROM medication_entries WHERE deleted = 0 AND timestamp BETWEEN ? AND ? ORDER BY timestamp",
                episode.startTime - 30 * 60 * 1000, end,
            ) { it.string(1) }
            EpisodeSummaryDto(
                episode = episode,
                symptomEntryIds = symptoms.map { it.first },
                symptomDefIds = symptoms.map { it.second }.distinct(),
                medicationEntryIds = medications,
                critical = critical[episode.id] ?: Rules.discussWithDoctor(episode.grade, emptyList()),
            )
        }
    }

    /** Everything that happened between two instants, e.g. the 72 h before a reaction. */
    fun timeline(fromTs: Long, toTs: Long): TimelineDto {
        if (toTs < fromTs) badRequest("validation", "to must not be before from")
        if (toTs - fromTs > 15L * 24 * Reactions.HOUR) badRequest("validation", "range too large (max 15 days)")
        val fromDate = Instant.ofEpochMilli(fromTs).atZone(zone).toLocalDate().minusDays(1).toString()
        val toDate = Instant.ofEpochMilli(toTs).atZone(zone).toLocalDate().plusDays(1).toString()
        return db.read { conn ->
            fun timed(column: String) = "deleted = 0 AND $column BETWEEN ? AND ?"
            val shifted = HashSet<String>()
            val nights = store.list(conn, Tables.nightEntries, "deleted = 0 AND date BETWEEN ? AND ?", listOf(fromDate, toDate), "wakeTime")
                .map { stored ->
                    val dto = stored.toNightEntryDto()
                    val corrected = NightNormalization.correctedWakeTime(dto.wakeTime, dto.createdAt, stored.origin)
                    if (corrected != null) {
                        shifted += dto.id
                        dto.copy(wakeTime = corrected)
                    } else {
                        dto
                    }
                }
                .filter { it.wakeTime in fromTs..toTs }
                .sortedBy { it.wakeTime }
            TimelineDto(
                fromTs = fromTs,
                toTs = toTs,
                meals = store.list(conn, Tables.mealEntries, timed("timestamp"), listOf(fromTs, toTs), "timestamp").map { it.toMealDto() },
                drinks = store.list(conn, Tables.drinkEntries, timed("timestamp"), listOf(fromTs, toTs), "timestamp").map { it.toDrinkDto() },
                medications = store.list(conn, Tables.medicationEntries, timed("timestamp"), listOf(fromTs, toTs), "timestamp")
                    .map { it.toMedicationEntryDto() },
                dayTags = store.list(
                    conn,
                    Tables.dayTags,
                    "deleted = 0 AND ((timestamp BETWEEN ? AND ?) OR (timestamp IS NULL AND date BETWEEN ? AND ?))",
                    listOf(fromTs, toTs, fromDate, toDate),
                    "COALESCE(timestamp, 0)",
                ).map { it.toDayTagDto() },
                nightEntries = nights,
                symptoms = store.list(conn, Tables.symptomEntries, timed("timestamp"), listOf(fromTs, toTs), "timestamp")
                    .map { it.toSymptomEntryDto() },
                episodes = store.list(
                    conn,
                    Tables.episodes,
                    "deleted = 0 AND startTime <= ? AND COALESCE(endTime, startTime) >= ?",
                    listOf(toTs, fromTs),
                    "startTime",
                ).map { it.toEpisodeDto() },
                dailyLogs = store.list(conn, Tables.dailyLogs, "deleted = 0 AND date BETWEEN ? AND ?", listOf(fromDate, toDate))
                    .map { it.toDailyLogDto() },
                shiftedNightIds = nights.map { it.id }.filter { it in shifted },
                vitals = store.list(conn, Tables.vitalEntries, timed("timestamp"), listOf(fromTs, toTs), "timestamp").map { it.toVitalDto() },
                standing = StandingIntakes.between(conn, LocalDate.parse(fromDate), LocalDate.parse(toDate), zone)
                    .filter { it.timestamp in fromTs..minOf(toTs, store.now()) },
                // A day on which it was only eaten later, or before, has nothing to do with this time, nor has one that began later.
                trials = Trials.days(conn, SchedulePlan.date(fromTs, zone), SchedulePlan.date(minOf(toTs, store.now()), zone), SchedulePlan.date(store.now(), zone), zone).filter { day ->
                    val until = minOf(toTs, store.now())
                    day.timestamp?.let { it in fromTs..until }
                        ?: ((day.trial.beginsAt?.takeIf { day.date == day.trial.startDate } ?: 0L) <= until && (day.trial.endsAt?.takeIf { day.date == day.trial.endDate } ?: Long.MAX_VALUE) >= fromTs)
                },
            )
        }
    }

    companion object {
        /** Σ over organ systems of the highest severity in that system. */
        fun burden(observations: List<Pair<String, Int>>): Int =
            observations.groupBy({ it.first }, { it.second }).values.sumOf { it.max() }

        /**
         * Reaction inputs for dates [from]..[to]: symptom entries (severity ≥ [minSeverity] become
         * events), episodes and SYMPTOM tags. Tags logged live (timestamp within 2 min of createdAt)
         * are timed events at the logging time, flagged approximate; back-dated or untimed tags only
         * count at day level.
         */
        fun reactionInputs(conn: Sql, from: String, to: String, minSeverity: Int = 2): ReactionInputs {
            val events = mutableListOf<ReactionEvent>()
            val symptomsByDate = HashMap<String, MutableList<Pair<String, Int>>>()
            val untimed = mutableListOf<UntimedSymptom>()

            conn.query(
                """
                SELECT e.id, e.date, e.timestamp, e.severity, e.timeApprox, e.episodeId, d.organSystem, e.durationMin
                FROM symptom_entries e JOIN symptom_defs d ON d.id = e.symptomDefId
                WHERE e.deleted = 0 AND e.date BETWEEN ? AND ?
                """.trimIndent(),
                from, to,
            ) { rs ->
                val date = rs.string(2)
                val severity = rs.getInt(4)
                val organ = rs.string(7)
                symptomsByDate.getOrPut(date) { mutableListOf() } += organ to severity
                if (severity >= minSeverity) {
                    events += ReactionEvent(
                        time = rs.getLong(3),
                        date = date,
                        source = ReactionSource.SYMPTOM,
                        severity = severity,
                        organSystem = organ,
                        refId = rs.string(1),
                        episodeId = rs.getString(6),
                        approximate = rs.getInt(5) != 0,
                        durationMin = rs.getInt(8).takeUnless { rs.wasNull() },
                    )
                }
            }

            conn.query(
                """
                SELECT t.id, t.date, t.timestamp, t.createdAt, COALESCE(d.organSystem, 'OTHER')
                FROM day_tags t
                JOIN tags g ON g.id = t.tagId
                LEFT JOIN symptom_defs d ON d.id = g.symptomDefId
                WHERE t.deleted = 0 AND g.category = 'SYMPTOM' AND t.date BETWEEN ? AND ?
                """.trimIndent(),
                from, to,
            ) { rs ->
                val date = rs.string(2)
                val organ = rs.string(5)
                symptomsByDate.getOrPut(date) { mutableListOf() } += organ to 2
                val timestamp = rs.getLong(3).takeUnless { rs.wasNull() }
                val createdAt = rs.getLong(4)
                if (timestamp != null && kotlin.math.abs(timestamp - createdAt) <= 2 * 60 * 1000) {
                    events += ReactionEvent(timestamp, date, ReactionSource.TAG, 2, organ, rs.string(1), approximate = true)
                } else {
                    untimed += UntimedSymptom(rs.string(1), date, organ, timestamp, createdAt)
                }
            }

            val episodes = conn.query(
                "SELECT id, date, startTime, endTime, grade FROM episodes WHERE deleted = 0 AND date BETWEEN ? AND ?",
                from, to,
            ) { rs ->
                EpisodeSpan(
                    id = rs.string(1),
                    date = rs.string(2),
                    start = rs.getLong(3),
                    end = rs.getLong(4).takeUnless { rs.wasNull() },
                    grade = rs.getInt(5),
                )
            }
            return ReactionInputs(events, episodes, symptomsByDate, untimed)
        }
    }
}
