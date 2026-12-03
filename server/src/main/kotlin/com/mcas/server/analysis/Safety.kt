package com.mcas.server.analysis

import com.mcas.server.api.DayService
import com.mcas.core.store.string
import com.mcas.core.store.query
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.mcas.core.store.Sql
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.mcas.core.Rules

/**
 * When re-testing a food needs a doctor first (ADR 0008): after an exposure to it came a reaction of
 * grade ≥ 3 (within 72 h) or an airway/circulation symptom of any severity (within 24 h), a grade ≥ 3
 * reaction names it as a suspect, or an earlier challenge step was confirmed as severe. The windows
 * cover every analysis window up to 24 h, so the challenge assistant is never laxer than the
 * "talk to a doctor" badge of the analysis. Cheap: no permutation test involved.
 */
object Safety {
    val CRITICAL_ORGANS: Set<String> = TriggerEngine.CRITICAL_ORGANS
    const val CRITICAL_WINDOW_MS = 24 * Reactions.HOUR
    const val SEVERE_WINDOW_MS = 72 * Reactions.HOUR

    data class Reason(
        val kind: String,
        val time: Long,
        val date: String,
        val grade: Int? = null,
        val organSystems: List<String> = emptyList(),
        val delayMin: Int? = null,
        val episodeId: String? = null,
        val challengeId: String? = null,
    )

    fun critical(event: ReactionEvent) = event.organSystem in CRITICAL_ORGANS

    fun critical(reaction: Reaction) = Rules.discussWithDoctor(reaction.grade, reaction.organSystems)

    fun reasons(conn: Sql, foodId: String, zone: ZoneId): List<Reason> {
        fun dateOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
        val exposures = conn.query(
            """
            SELECT m.timestamp FROM meal_entries m JOIN meal_food_cross_ref x ON x.mealEntryId = m.id
            WHERE m.deleted = 0 AND x.foodItemId = ?
            """.trimIndent(),
            foodId,
        ) { it.getLong(1) }.toMutableList()
        val reasons = mutableListOf<Reason>()

        val challenges = conn.query("SELECT id, startDate, steps FROM food_challenges WHERE deleted = 0 AND foodItemId = ?", foodId) {
            Triple(it.string(1), LocalDate.parse(it.string(2)), it.string(3))
        }
        for ((id, start, stepsJson) in challenges) {
            val steps = runCatching { Json.parseToJsonElement(stepsJson).jsonArray }.getOrNull() ?: continue
            for (element in steps) {
                val step = element as? JsonObject ?: continue
                val time = step["time"]?.jsonPrimitive?.longOrNull
                val linked = step["mealEntryId"]?.jsonPrimitive?.takeIf { it.isString } != null
                if (time != null && !linked) exposures += time
                if (step["outcome"]?.jsonPrimitive?.takeIf { it.isString }?.content == "SEVERE") {
                    val offset = step["dayOffset"]?.jsonPrimitive?.longOrNull ?: 0L
                    val at = time ?: start.plusDays(offset).atStartOfDay(zone).toInstant().toEpochMilli()
                    reasons += Reason("CHALLENGE_SEVERE", at, dateOf(at).toString(), challengeId = id)
                }
            }
        }
        exposures.sort()

        fun latestBefore(time: Long, window: Long): Long? {
            var best: Long? = null
            for (exposure in exposures) {
                if (exposure >= time) break
                if (time - exposure <= window) best = exposure
            }
            return best
        }

        val reported = HashSet<String>()
        if (exposures.isNotEmpty()) {
            val from = dateOf(exposures.first())
            val to = dateOf(exposures.last()).plusDays(3)
            val inputs = DayService.reactionInputs(conn, from.toString(), to.toString(), minSeverity = 1)
            val clusters = Reactions.cluster(inputs.events, inputs.episodes)
            for (cluster in clusters) {
                val episodeId = cluster.episodeId
                if ((cluster.grade ?: 0) >= 3) {
                    val exposure = latestBefore(cluster.start, SEVERE_WINDOW_MS) ?: continue
                    reported += episodeId ?: "c${cluster.start}"
                    reasons += Reason(
                        "SEVERE_REACTION", cluster.start, cluster.date, cluster.grade, cluster.organSystems.sorted(),
                        ((cluster.start - exposure) / 60_000).toInt(), episodeId,
                    )
                    continue
                }
                val criticalTime = cluster.events.filter(::critical).minOfOrNull { it.time } ?: continue
                val exposure = latestBefore(criticalTime, CRITICAL_WINDOW_MS) ?: continue
                reported += episodeId ?: "c${cluster.start}"
                reasons += Reason(
                    "CRITICAL_SYMPTOM", criticalTime, dateOf(criticalTime).toString(), cluster.grade, cluster.organSystems.sorted(),
                    ((criticalTime - exposure) / 60_000).toInt(), episodeId,
                )
            }
            val exposureDates = exposures.map(::dateOf).toSet()
            conn.query(
                """
                SELECT t.date FROM day_tags t
                JOIN tags g ON g.id = t.tagId JOIN symptom_defs d ON d.id = g.symptomDefId
                WHERE t.deleted = 0 AND g.category = 'SYMPTOM' AND d.organSystem IN ('RESPIRATORY', 'CARDIO')
                  AND (t.timestamp IS NULL OR ABS(t.timestamp - t.createdAt) > 120000) AND t.date BETWEEN ? AND ?
                """.trimIndent(),
                from.toString(), to.toString(),
            ) { LocalDate.parse(it.getString(1)) }.distinct().forEach { date ->
                if (date in exposureDates || date.minusDays(1) in exposureDates) {
                    reasons += Reason("CRITICAL_UNTIMED", date.atStartOfDay(zone).toInstant().toEpochMilli(), date.toString())
                }
            }
        }

        conn.query("SELECT id, date, startTime, grade, suspectedFoodIds FROM episodes WHERE deleted = 0 AND grade >= 3") { rs ->
            val suspects = runCatching { Json.parseToJsonElement(rs.string(5)).jsonArray.map { it.jsonPrimitive.content } }.getOrDefault(emptyList())
            if (foodId in suspects && rs.getString(1) !in reported) {
                reasons += Reason("LINKED_EPISODE", rs.getLong(3), rs.string(2), rs.getInt(4), episodeId = rs.getString(1))
            }
        }
        return reasons.sortedByDescending { it.time }
    }

    /** A confirmation counts when it is at least as recent as every reason. */
    fun confirmed(reasons: List<Reason>, confirmedAt: Long?): Boolean =
        reasons.isEmpty() || (confirmedAt != null && confirmedAt >= reasons.maxOf { it.time })
}
