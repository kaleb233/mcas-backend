package com.mcas.core.analysis

import com.mcas.core.api.ScheduleDto
import com.mcas.core.service.DayService
import com.mcas.core.service.Phase
import com.mcas.core.service.Trial
import com.mcas.core.service.TrialFood
import com.mcas.core.service.Trials
import com.mcas.core.service.toPhase
import com.mcas.core.service.toScheduleDto
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.string
import com.mcas.core.store.toMap
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class FoodInfo(
    val id: String,
    val name: String,
    val histamine: Boolean,
    val liberator: Boolean,
    val daoBlocker: Boolean,
    val tolerance: String,
)

data class TagInfo(val id: String, val name: String, val category: String)

data class MedicationInfo(val id: String, val name: String, val asNeeded: Boolean, val kind: String? = null)

/**
 * [entered]: false for a food that was eaten as part of a trial (ADR 0025) and is no meal of the journal. [tried]: the
 * foods of a meal that the journal does not name, because they belong to a trial.
 */
data class MealObs(
    val id: String,
    val day: Int,
    val time: Long,
    val foods: List<String>,
    val preparation: String?,
    val entered: Boolean = true,
    val tried: Set<String> = emptySet(),
)

/** A non-symptom tag on a day; [time] is null for untimed tags. */
data class TagObs(val id: String, val tagId: String, val day: Int, val time: Long?)

data class MedObs(val id: String, val medicationId: String, val day: Int, val time: Long)

/** A trial (ADR 0025); days are indices into the range (may lie outside it), both ends included. */
class TrialObs(val trial: Trial, val startDay: Int, val endDay: Int) {
    val medicationId: String? get() = trial.medicationDefId
}

/** A recorded therapy phase; days are indices into the range (may lie outside it), [endDay] inclusive or open. */
class ScheduleObs(val dto: ScheduleDto, val phase: Phase, val startDay: Int, val endDay: Int?) {
    val medicationId: String get() = dto.medicationDefId
    val id: String get() = phase.id!!
    val dose: Double? get() = phase.dose
    val timesPerDay: Int? get() = phase.timesPerDay
    val rampUpDays: Int get() = phase.rampUpDays ?: 0

    /** Intakes per day on average; less than [timesPerDay] when it is taken every few days only. */
    val dailyIntakes: Double? get() = timesPerDay?.let { it.toDouble() / phase.everyDays }
}

data class DayLog(
    val energy: Int?,
    val symptomFree: Boolean?,
    val sleepStart: Long?,
    val weightMorning: Double?,
    val urineSg: Double?,
    val urineVolume: Int?,
    /** The evening answer: more (1) or fewer (-1) complaints than on a usual day, or as many. */
    val complaints: Int? = null,
    val nightRating: Int? = null,
)

/** What the person said in the evenings (ADR 0024), by day of the range. */
class EveningObs(
    /** Days on which they said how their complaints compared with a usual day. */
    val answered: BooleanArray,
    /** Days with more complaints than usual that no reaction with a clock time explains: bad days, known only as a day. */
    val worse: BooleanArray,
    /** Days with more complaints than usual and no symptom that says which: their burden is a guess. */
    val guessed: BooleanArray,
) {
    companion object {
        fun none(days: Int) = EveningObs(BooleanArray(days), BooleanArray(days), BooleanArray(days))
    }
}

/**
 * Everything the analyses need for a date range, indexed by day (0 = [from]). Days outside the
 * range count as unobserved, so windows reaching past the range are never assessed.
 */
class AnalysisData(
    val zone: ZoneId,
    val from: LocalDate,
    val to: LocalDate,
    /** Analysis end: windows reaching past this instant are incomplete. */
    val now: Long,
    /** Local midnight of each day, plus the midnight after [to] (size = days + 1). */
    val dayStart: LongArray,
    val foods: Map<String, FoodInfo>,
    val tags: Map<String, TagInfo>,
    val medications: Map<String, MedicationInfo>,
    val meals: List<MealObs>,
    val tagObs: List<TagObs>,
    val meds: List<MedObs>,
    val logs: Map<Int, DayLog>,
    /** Fluid per day in ml, null without any drink entry. */
    val fluid: Array<Int?>,
    /** Wake-ups in the night before a day (by corrected wake time, 18:00 to 12:00). */
    val nightWakes: IntArray,
    val events: List<ReactionEvent>,
    val episodes: List<EpisodeSpan>,
    val untimedSymptomDays: BooleanArray,
    val observed: BooleanArray,
    /** Burden per day (Σ of the worst severity per organ system), null on unobserved days. */
    val burden: Array<Int?>,
    /** First day with a symptom entry: from then on outcomes are measured differently. */
    val firstSymptomEntryDay: Int?,
    /** Recorded therapy phases (all of them, not only those overlapping the range). */
    val schedules: List<ScheduleObs>,
    /** Entries and what counts without one, to hold the phases against. */
    val intakes: IntakeRecord,
    /** Position the resting values below come from: the one with the most measurement days. */
    val vitalsPosition: String? = null,
    /** Resting pulse and systolic blood pressure per day (medians outside reactions); never part of [observed]. */
    val restingHr: Array<Double?> = arrayOfNulls(dayStart.size - 1),
    val restingSystolic: Array<Double?> = arrayOfNulls(dayStart.size - 1),
    val evening: EveningObs = EveningObs.none(dayStart.size - 1),
    /** All trials that have begun or will, not only those in the range. */
    val trials: List<TrialObs> = emptyList(),
    /** Foods eaten as part of a trial on a day of which the time is not known. */
    val untimedFoods: List<Pair<Int, String>> = emptyList(),
    /** Tags of the airways and the circulation that were not logged live; like all such tags, they only count at day level. */
    val untimedCritical: List<Safety.Moment> = emptyList(),
) {
    val days: Int get() = dayStart.size - 1

    fun date(day: Int): LocalDate = from.plusDays(day.toLong())

    /** Day index of an instant; -1 before the range, [days] after it. */
    fun dayOf(time: Long): Int {
        if (time < dayStart[0]) return -1
        var lo = 0
        var hi = dayStart.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (dayStart[mid] <= time) lo = mid else hi = mid - 1
        }
        return lo
    }

    fun isObserved(day: Int) = day in 0 until days && observed[day]

    /** Which days can be compared with each other. */
    val stretches: Stretches by lazy { Stretches.of(observed) }

    /**
     * Days with a check-in and at least two meals, or with an evening answer. Unlike [observed] this does not depend on
     * symptoms, so comparing periods is not biased when quiet days are logged less often than bad ones.
     */
    fun routineDays(): BooleanArray {
        val mealsPerDay = IntArray(days)
        meals.forEach { if (it.entered && it.day in 0 until days) mealsPerDay[it.day]++ }
        return BooleanArray(days) { logs[it] != null && mealsPerDay[it] >= MIN_MEALS_FOR_OBSERVED || evening.answered[it] }
    }

    /** Wake-ups in the night before an observed [day]; null when the person only said that the night was worse than usual. */
    fun wakes(day: Int): Int? = nightWakes[day].takeIf { observed[day] && (it > 0 || logs[day]?.nightRating != 1) }

    /** Days with a reaction that has no clock time: a SYMPTOM tag entered later, or more complaints than usual. */
    val untimedReactionDays: BooleanArray = BooleanArray(days) { untimedSymptomDays[it] || evening.worse[it] }

    /** Reactions of grade ≥ 3 as long as they lasted, whatever sources are chosen (ADR 0008). */
    val severe: List<Safety.Moment> by lazy { episodes.mapNotNull { Safety.Moment.of(it) } }

    /**
     * [severe], everything of the airways and the circulation, and when the reactions began that had any of it. Both matter: one may begin with
     * something mild before a meal and get severe after it, another begin within a time window and get severe only when that is over.
     */
    val critical: List<Safety.Moment> by lazy {
        severe + events.mapNotNull { Safety.Moment.of(it) } + Reactions.cluster(events, episodes).mapNotNull { Safety.Moment.beginning(it) }
    }

    /** Reactions from the chosen sources; symptoms count from [minSeverity]. */
    fun reactions(sources: Set<ReactionSource>, minSeverity: Int): List<Reaction> {
        val chosen = events.filter { event ->
            event.source in sources && (event.source != ReactionSource.SYMPTOM || event.severity >= minSeverity)
        }
        val spans = if (ReactionSource.EPISODE in sources) episodes else emptyList()
        return Reactions.cluster(chosen, spans).filter { it.start >= dayStart[0] && it.start < dayStart[days] }
    }

    /** Minutes after 18:00 on the evening before [day] (robust to the app's date bug after midnight). */
    fun bedtimeMinutes(day: Int): Double? {
        if (day <= 0 || day >= days) return null
        val sleep = logs[day - 1]?.sleepStart ?: return null
        val evening = dayStart[day - 1] + 18 * Reactions.HOUR
        return Math.floorMod(sleep - evening, 24 * Reactions.HOUR) / 60_000.0
    }

    /** Days whose reactions are only known at day level: untimed SYMPTOM tags and evening answers, if tags or symptoms count. */
    fun untimedDays(sources: Set<ReactionSource>): BooleanArray = BooleanArray(days) { untimedFrom(it, sources) != null }

    /**
     * From when on it is not known when the complaints of [day] began; null if it is, or there were none. An evening
     * answer is about the day: the night before is asked about on its own.
     */
    fun untimedFrom(day: Int, sources: Set<ReactionSource> = ReactionSource.entries.toSet()): Long? = when {
        ReactionSource.TAG in sources && untimedSymptomDays[day] -> dayStart[day]
        ReactionSource.SYMPTOM in sources && evening.worse[day] -> dayStart[day] + MORNING_MS
        else -> null
    }

    /** The same data with other reaction events (used to simulate "no trigger" scenarios). */
    fun withEvents(events: List<ReactionEvent>, episodes: List<EpisodeSpan> = this.episodes) = AnalysisData(
        zone, from, to, now, dayStart, foods, tags, medications, meals, tagObs, meds, logs, fluid, nightWakes,
        events, episodes, untimedSymptomDays, observed, burden, firstSymptomEntryDay, schedules, intakes,
        vitalsPosition, restingHr, restingSystolic, evening, trials, untimedFoods, untimedCritical,
    )

    companion object {
        const val MIN_MEALS_FOR_OBSERVED = 2

        /** Symptoms count as a reaction from here on (ADR 0006). */
        private const val MIN_REACTION_SEVERITY = 2

        /** The burden of a day with more complaints than usual, if nothing says which: that of a symptom tag without a symptom. */
        const val GUESSED_BURDEN = 2

        /** So near to a meal, a food that is tried was part of it. */
        private const val SAME_MEAL_MS = 2 * Reactions.HOUR

        /** Until then the night before is not over. */
        private const val MORNING_MS = 6 * Reactions.HOUR

        fun load(conn: Sql, zone: ZoneId, from: LocalDate, to: LocalDate, now: Long): AnalysisData {
            val days = (ChronoUnit.DAYS.between(from, to) + 1).toInt()
            require(days >= 1)
            val dayStart = LongArray(days + 1) { from.plusDays(it.toLong()).atStartOfDay(zone).toInstant().toEpochMilli() }
            fun dayIndex(date: String): Int = ChronoUnit.DAYS.between(from, LocalDate.parse(date)).toInt()
            val fromS = from.toString()
            val toS = to.toString()

            val foods = conn.query(
                "SELECT id, name, isHistamineRich, histamineLevel, isLiberator, isDaoBlocker, tolerance FROM food_items WHERE deleted = 0",
            ) { rs ->
                val level = rs.getInt(4).takeUnless { rs.wasNull() }
                val histamine = if (level != null) level >= 2 else rs.getInt(3) != 0
                FoodInfo(rs.string(1), rs.string(2), histamine, rs.getInt(5) != 0, rs.getInt(6) != 0, rs.getString(7) ?: "UNKNOWN")
            }.associateBy { it.id }

            val tags = conn.query("SELECT id, name, category FROM tags WHERE deleted = 0") { rs ->
                TagInfo(rs.string(1), rs.string(2), rs.string(3))
            }.associateBy { it.id }

            val medications = conn.query("SELECT id, name, asNeeded, kind FROM medication_defs WHERE deleted = 0") { rs ->
                MedicationInfo(rs.string(1), rs.string(2), rs.getInt(3) != 0, rs.getString(4))
            }.associateBy { it.id }

            val schedules = conn.query("SELECT * FROM medication_schedules WHERE deleted = 0 ORDER BY startDate") { rs ->
                val stored = RowStore.toStored(Tables.medicationSchedules, rs.toMap())
                val phase = stored.toPhase()
                ScheduleObs(stored.toScheduleDto(), phase, dayIndex(phase.start.toString()), phase.end?.let { dayIndex(it.toString()) })
            }

            val mealFoods = HashMap<String, MutableList<String>>()
            conn.query(
                """
                SELECT x.mealEntryId, x.foodItemId FROM ${Tables.MEAL_FOODS} x
                JOIN meal_entries m ON m.id = x.mealEntryId
                WHERE m.deleted = 0 AND m.date BETWEEN ? AND ?
                """.trimIndent(),
                fromS, toS,
            ) { rs -> if (rs.getString(2) in foods) mealFoods.getOrPut(rs.string(1)) { mutableListOf() } += rs.string(2) }

            val entered = conn.query(
                "SELECT id, date, timestamp, preparation FROM meal_entries WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY timestamp",
                fromS, toS,
            ) { rs ->
                MealObs(rs.string(1), dayIndex(rs.string(2)), rs.getLong(3), mealFoods[rs.getString(1)].orEmpty().sorted(), rs.getString(4))
            }
            val tried = Trials.foods(conn, from, to, zone).filter { it.foodItemId in foods && (it.timestamp ?: dayStart[dayIndex(it.date.toString())]) <= now }
            val meals = withTried(entered, tried.filter { it.timestamp != null }) { dayIndex(it.toString()) }

            val symptomTagDays = BooleanArray(days)
            val tagObs = ArrayList<TagObs>()
            conn.query(
                "SELECT id, tagId, date, timestamp FROM day_tags WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY COALESCE(timestamp, 0)",
                fromS, toS,
            ) { rs ->
                val tag = tags[rs.getString(2)] ?: return@query
                val day = dayIndex(rs.string(3))
                if (tag.category == "SYMPTOM") {
                    symptomTagDays[day] = true
                } else {
                    tagObs += TagObs(rs.string(1), tag.id, day, rs.getLong(4).takeUnless { rs.wasNull() })
                }
            }

            val meds = conn.query(
                "SELECT id, medicationDefId, date, timestamp FROM medication_entries WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY timestamp",
                fromS, toS,
            ) { rs -> MedObs(rs.string(1), rs.string(2), dayIndex(rs.string(3)), rs.getLong(4)) }

            val logs = HashMap<Int, DayLog>()
            conn.query(
                """
                SELECT date, energyLevel, symptomFree, sleepStartTime, weightMorningKg, urinSG, urinVolumeMl, complaints, nightRating
                FROM daily_logs WHERE deleted = 0 AND date BETWEEN ? AND ?
                """.trimIndent(),
                fromS, toS,
            ) { rs ->
                fun int(i: Int) = rs.getInt(i).takeUnless { rs.wasNull() }
                fun long(i: Int) = rs.getLong(i).takeUnless { rs.wasNull() }
                fun double(i: Int) = rs.getDouble(i).takeUnless { rs.wasNull() }
                logs[dayIndex(rs.string(1))] = DayLog(
                    energy = int(2),
                    symptomFree = int(3)?.let { it != 0 },
                    sleepStart = long(4),
                    weightMorning = double(5),
                    urineSg = double(6),
                    urineVolume = int(7),
                    complaints = int(8),
                    nightRating = int(9),
                )
            }

            val fluid = arrayOfNulls<Int>(days)
            conn.query(
                "SELECT date, SUM(volumeMl) FROM drink_entries WHERE deleted = 0 AND date BETWEEN ? AND ? GROUP BY date",
                fromS, toS,
            ) { rs -> fluid[dayIndex(rs.string(1))] = rs.getInt(2) }

            val nightWakes = IntArray(days)
            conn.query(
                "SELECT date, wakeTime, createdAt, drinkVolumeMl, origin FROM night_entries WHERE deleted = 0 AND date BETWEEN ? AND ?",
                from.minusDays(1).toString(), to.plusDays(1).toString(),
            ) { rs ->
                val date = LocalDate.parse(rs.getString(1))
                val wake = rs.getLong(2)
                val corrected = NightNormalization.correctedWakeTime(wake, rs.getLong(3), rs.getString(5)) ?: wake
                // The night before a day runs from 18:00 the evening before until noon.
                val shifted = corrected + 6 * Reactions.HOUR
                val day = dayStart.indexOfLast { it <= shifted }
                if (day in 0 until days && shifted - dayStart[day] < 18 * Reactions.HOUR) nightWakes[day]++
                val volume = rs.getInt(4).takeUnless { rs.wasNull() } ?: return@query
                val entryDay = ChronoUnit.DAYS.between(from, date).toInt()
                if (entryDay in 0 until days) fluid[entryDay] = (fluid[entryDay] ?: 0) + volume
            }

            val inputs = DayService.reactionInputs(conn, fromS, toS, minSeverity = 1)
            val untimed = BooleanArray(days)
            inputs.untimedSymptomDates.forEach { date -> dayIndex(date).takeIf { it in 0 until days }?.let { untimed[it] = true } }

            val firstSymptomEntry = conn.query(
                "SELECT MIN(date) FROM symptom_entries WHERE deleted = 0 AND date BETWEEN ? AND ?",
                fromS, toS,
            ) { it.getString(1) }.firstOrNull()?.let(::dayIndex)

            val mealsPerDay = IntArray(days)
            entered.forEach { mealsPerDay[it.day]++ }
            val episodeDays = BooleanArray(days)
            inputs.episodes.forEach { dayIndex(it.date).takeIf { d -> d in 0 until days }?.let { d -> episodeDays[d] = true } }
            val observed = BooleanArray(days) { day ->
                val log = logs[day]
                (mealsPerDay[day] >= MIN_MEALS_FOR_OBSERVED && log != null) ||
                    inputs.symptomsByDate.containsKey(from.plusDays(day.toLong()).toString()) ||
                    episodeDays[day] || symptomTagDays[day] || log?.symptomFree == true || log?.complaints != null
            }
            val timed = inputs.events.filter { it.source != ReactionSource.SYMPTOM || it.severity >= MIN_REACTION_SEVERITY }
            val timedReaction = BooleanArray(days)
            for (event in timed) dayIndex(event.date).takeIf { it in 0 until days }?.let { timedReaction[it] = true }
            // One that goes on into the day explains it, too: it is no second reaction.
            val spans = Reactions.windows(timed, inputs.episodes)
            fun explained(day: Int) = timedReaction[day] || episodeDays[day] || (dayStart[day] + MORNING_MS).let { morning -> spans.any { it.start < morning && it.end > morning } }
            fun symptoms(day: Int) = inputs.symptomsByDate[from.plusDays(day.toLong()).toString()].orEmpty()
            val evening = EveningObs(
                answered = BooleanArray(days) { logs[it]?.complaints != null },
                worse = BooleanArray(days) { logs[it]?.complaints == 1 && !explained(it) },
                guessed = BooleanArray(days) { logs[it]?.complaints == 1 && symptoms(it).isEmpty() },
            )
            // Left out, the bad days would make the others look better than they are.
            val burden = Array(days) { day -> if (!observed[day]) null else if (evening.guessed[day]) GUESSED_BURDEN else DayService.burden(symptoms(day)) }

            val vitalDays = RestingVitals.daily(RestingVitals.load(conn, fromS, toS), RestingVitals.reactionWindows(inputs.events, inputs.episodes))
            val vitalsPosition = RestingVitals.primaryPosition(vitalDays.values)
            val restingHr = arrayOfNulls<Double>(days)
            val restingSystolic = arrayOfNulls<Double>(days)
            for ((date, positions) in vitalDays) {
                val resting = positions.firstOrNull { it.position == vitalsPosition } ?: continue
                restingHr[dayIndex(date)] = resting.heartRate
                restingSystolic[dayIndex(date)] = resting.systolic
            }

            return AnalysisData(
                zone = zone,
                from = from,
                to = to,
                now = now,
                dayStart = dayStart,
                foods = foods,
                tags = tags,
                medications = medications,
                meals = meals,
                tagObs = tagObs,
                meds = meds,
                logs = logs,
                fluid = fluid,
                nightWakes = nightWakes,
                events = inputs.events,
                episodes = inputs.episodes,
                untimedSymptomDays = untimed,
                observed = observed,
                burden = burden,
                firstSymptomEntryDay = firstSymptomEntry,
                schedules = schedules,
                intakes = IntakeRecord.load(conn, zone, from, to, now),
                vitalsPosition = vitalsPosition,
                restingHr = restingHr,
                restingSystolic = restingSystolic,
                evening = evening,
                trials = Trials.all(conn).filterNot { it.isHeld }.map { TrialObs(it, dayIndex(it.start.toString()), dayIndex(it.end.toString())) },
                untimedFoods = tried.filter { it.timestamp == null }.map { dayIndex(it.date.toString()) to it.foodItemId },
                untimedCritical = inputs.untimedSymptoms.filter { it.organSystem in Safety.CRITICAL_ORGANS }.map { tag ->
                    dayIndex(tag.date).let { Safety.Moment.sometime(dayStart[it], dayStart[it + 1] - 1, tag.time, tag.createdAt, tag.id) }
                },
            )
        }

        /** [meals] with the foods that were [tried]: part of the meal around that time, otherwise eaten by themselves. */
        private fun withTried(meals: List<MealObs>, tried: List<TrialFood>, dayIndex: (LocalDate) -> Int): List<MealObs> {
            if (tried.isEmpty()) return meals
            val out = meals.toMutableList()
            for (food in tried) {
                val day = dayIndex(food.date)
                val time = food.timestamp!!
                val near = out.indices.filter { out[it].entered && out[it].day == day && abs(out[it].time - time) <= SAME_MEAL_MS }.minByOrNull { abs(out[it].time - time) }
                if (near != null) out[near] = out[near].let { it.copy(foods = (it.foods + food.foodItemId).distinct().sorted(), tried = it.tried + food.foodItemId) }
                else out += MealObs("${food.trialId}/${food.date}", day, time, listOf(food.foodItemId), null, entered = false, tried = setOf(food.foodItemId))
            }
            return out.sortedBy { it.time }
        }
    }
}
