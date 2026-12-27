package com.mcas.core.analysis

import com.mcas.core.Rules
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.SafetyReasonDto
import com.mcas.core.api.badRequest
import com.mcas.core.service.Challenges
import com.mcas.core.service.DayService
import com.mcas.core.service.SyncZone
import com.mcas.core.service.Trial
import com.mcas.core.service.TrialThing
import com.mcas.core.service.Trials
import com.mcas.core.store.Row
import com.mcas.core.store.Sql
import com.mcas.core.store.Tables
import com.mcas.core.store.longOrNull
import com.mcas.core.store.query
import com.mcas.core.store.string
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * When something is only to be tried after talking to a doctor (ADR 0008): after it was eaten there was a reaction of grade
 * ≥ 3 (within 72 h) or an airway/circulation symptom of any severity (within 24 h), a grade ≥ 3 reaction names it as a
 * suspect, a challenge step with it was confirmed as severe, or something of the kind happened while it was tried (ADR
 * 0025). The windows cover every analysis window up to 24 h, and what counts is the same ([Moment]), so neither challenges nor
 * trials are laxer than the "talk to a doctor" badge of the analysis. That one only says so more often where it is coarser: it
 * also goes by when a reaction began, however much later the critical part of it came; it takes a food of a trial for part of a
 * meal up to two hours away, and knows nothing but the day of one without a time. Cheap: no permutation test involved.
 *
 * The reactions are read once, so one instance answers many questions – within one transaction, it never reads them again.
 */
class Safety(private val conn: Sql, own: ZoneId) {
    /** What phone and server conclude and store has to come out the same: both go by the clock of the server. */
    private val shared = Clock(SyncZone.of(conn, own))

    /**
     * "At eight" and "today" mean the clock of the place where the person is. Far from home a phone warns and asks by both of
     * them: with that of the server alone, a food would seem to be eaten long after the reaction it was followed by.
     */
    private val clocks: List<Clock> = if (own == shared.zone) listOf(shared) else listOf(Clock(own), shared)

    /**
     * When something critical was, as far as anybody knows: the moment of a symptom, or a time it lay in. That is the whole
     * day for a tag without a time, and for a reaction of grade ≥ 3 as long as it lasted: nobody says when it got that far.
     * [entry] is what tells of it and [severity] how bad it was.
     */
    data class Moment(val from: Long, val until: Long, val entry: String, val severity: Int) {
        /** Whether it may have been in the time from [start] up to [end]. */
        fun within(start: Long, end: Long): Boolean = from < end && (from >= start || until > start)

        /** Whether it may have come later than [after], and [upTo] at the latest: what was there with a meal does not follow it. */
        fun follows(after: Long, upTo: Long): Boolean = from <= upTo && until > after

        companion object {
            /** A reaction of grade ≥ 3; null if it was milder. */
            fun of(episode: EpisodeSpan): Moment? =
                if (Rules.discussWithDoctor(episode.grade, emptyList())) Moment(episode.start, episode.end ?: (episode.start + Reactions.OPEN_EPISODE_MS), episode.id, episode.grade) else null

            /** A symptom of the airways or the circulation, however severe; null for any other. */
            fun of(event: ReactionEvent): Moment? = if (critical(event)) Moment(event.time, event.time, event.refId, event.severity) else null

            /** The beginning of a reaction with anything critical in it, however mildly it began; null for any other. */
            fun beginning(reaction: Reaction): Moment? =
                if (critical(reaction)) Moment(reaction.start, reaction.start, reaction.episodeId ?: reaction.events.first().refId, reaction.maxSeverity) else null

            /** What a tag tells that was not logged live: some time of its day ([first] to [last]), up to the [time] it has or the moment it was [entered]. */
            fun sometime(first: Long, last: Long, time: Long?, entered: Long, entry: String): Moment {
                val latest = time ?: entered.takeIf { it in first..last } ?: last
                return Moment(minOf(first, latest), latest, entry, 0)
            }
        }
    }

    /**
     * A doctor knows, as the person has said [at] that moment. It covers what was over by then, and whatever else they were
     * told of, as severe as it was: [known] names that. What is added or gets worse has to be asked anew.
     */
    class Confirmation private constructor(val at: Long, private val known: Map<String, Int>) {
        constructor(at: Long, known: Collection<String>) : this(at, known.associate { it.split(':').let { (entry, severity) -> entry to severity.toInt() } })

        fun covers(moment: Moment): Boolean = moment.until <= at || names(moment)

        /** Whether the person was told of [moment], as severe as it is now. */
        fun names(moment: Moment): Boolean = known[moment.entry]?.let { it >= moment.severity } == true

        /** The person has said both, of the same thing: whatever one of them covers is covered. */
        operator fun plus(other: Confirmation) =
            Confirmation(maxOf(at, other.at), (known.keys + other.known.keys).associateWith { maxOf(known[it] ?: 0, other.known[it] ?: 0) })

        companion object {
            const val AT = "safetyConfirmedAt"
            const val FOR = "safetyConfirmedFor"
            private val KNOWN = Regex("[^:]{1,100}:[0-9]")

            /** The names of [moments] as they are stored and sent: `<entry>:<severity>`, sorted. */
            fun names(moments: List<Moment>): List<String> = moments.groupBy { it.entry }.map { (entry, told) -> "$entry:${told.maxOf { it.severity }}" }.sorted()

            fun check(names: List<String>) {
                if (!names.all(KNOWN::matches)) badRequest(ErrorCodes.VALIDATION, "$FOR must be a list of <entry>:<severity>")
            }

            /** From the row of a trial or a challenge; null if the person has not said it. */
            fun of(row: Row): Confirmation? = (row[AT] as Number?)?.let { at -> Confirmation(at.toLong(), (row[FOR] as? List<*>).orEmpty().map(Any?::toString)) }

            fun fields(confirmation: Confirmation?): Row =
                mapOf(AT to confirmation?.at, FOR to confirmation?.known.orEmpty().map { (entry, severity) -> "$entry:$severity" }.sorted())
        }
    }

    data class Reason(
        val kind: String,
        val time: Long,
        val date: String,
        val grade: Int? = null,
        val organSystems: List<String> = emptyList(),
        val delayMin: Int? = null,
        val episodeId: String? = null,
        val challengeId: String? = null,
        val trialId: String? = null,
        /** When the reaction that is meant began; the reason may be about a later moment of it. */
        val began: Long? = null,
        /** Everything critical about it, as far as it has to do with what was asked for. */
        val moments: List<Moment>,
    ) {
        /** The same for whatever tells of the same reaction. */
        internal val reaction: String get() = challengeId ?: episodeId ?: began?.toString() ?: date

        fun toDto() = SafetyReasonDto(kind, time, date, grade, organSystems, delayMin, episodeId, challengeId, trialId)
    }

    private class Critical(val reaction: Reaction, episode: EpisodeSpan?) {
        val severe: Moment? = episode?.let { Moment.of(it) }
        val symptoms: List<Moment> = reaction.events.mapNotNull { Moment.of(it) }.sortedBy { it.from }
    }

    /** Every critical reaction there is. */
    private val reactions: List<Critical> by lazy {
        val days = conn.query(CRITICAL_DAYS) { it.string(1) }
        if (days.isEmpty()) return@lazy emptyList()
        val (from, to) = days.min() to days.max()
        // From the weeks before on: a reaction that a symptom belongs to may have begun long before it.
        val inputs = DayService.reactionInputs(conn, LocalDate.parse(from).minusDays(LONG_REACTION_DAYS).toString(), LocalDate.parse(to).plusDays(1).toString(), minSeverity = 1)
        val episodes = inputs.episodes.associateBy { it.id }
        Reactions.cluster(inputs.events, inputs.episodes).filter { critical(it) }.map { Critical(it, episodes[it.episodeId]) }
    }

    private val challenges by lazy { Challenges.all(conn) }
    private val foodNames by lazy { names(Tables.foodItems.name) }
    private val medicationNames by lazy { names(Tables.medicationDefs.name) }

    private fun names(table: String): Map<String, String> = conn.query("SELECT id, name FROM $table") { it.string(1) to it.string(2).trim().lowercase(Locale.ROOT) }.toMap()

    /** Entered in the catalogue anew, a thing is the same all the same: it would have no history otherwise. */
    private fun same(names: Map<String, String>, a: String?, b: String?): Boolean = a == b || a != null && b != null && names[a] != null && names[a] == names[b]

    /** Whether both are about the same thing as far as safety goes: another dose of a medication is no other medication. */
    fun concerns(thing: TrialThing, other: TrialThing): Boolean = when (thing.kind) {
        Rules.Trials.FOOD -> other.kind == thing.kind && same(foodNames, thing.foodItemId, other.foodItemId)
        Rules.Trials.HABIT -> other.kind == thing.kind && thing.title == other.title
        else -> other.medicationDefId != null && (thing.kind == Rules.Trials.OMIT) == (other.kind == Rules.Trials.OMIT) && same(medicationNames, thing.medicationDefId, other.medicationDefId)
    }

    /**
     * Why [thing] is only to be tried after talking to a doctor: what is known about a food, and what happened in those of
     * the [trials] that were about the same thing. The latest first, every reaction once.
     */
    fun about(thing: TrialThing, trials: List<Trial> = Trials.all(conn)): List<Reason> = once(clocks.flatMap { it.about(thing, trials) })

    /** What is known about a food, as [about] a trial with it. */
    fun aboutFood(foodId: String): List<Reason> = about(TrialThing.of(Rules.Trials.FOOD, foodId, null, null, null))

    /** What was critical from the beginning of [trial] to the end of the day after it, also of a reaction that had begun before. */
    fun during(trial: Trial): List<Reason> = once(clocks.flatMap { it.during(trial) }).sortedBy { it.time }

    /**
     * Whether something severe had happened with the same thing before [trial] would begin, and the person has not said since
     * that a doctor knows. [trials] are all there are; those that begin no earlier are left out, or each of two would ask for
     * the other.
     */
    fun speaksAgainst(trial: Trial, trials: List<Trial>): Boolean =
        !confirmed(shared.about(trial.thing, trials.filter { it.start < trial.start }, before = trial.since(shared.zone)), listOfNotNull(trial.confirmation))

    /** Every reaction once, whatever tells of it, and all there is to say about it. */
    private fun once(reasons: List<Reason>): List<Reason> = reasons.groupBy { it.reaction }.values
        .map { told -> told.first().copy(trialId = told.firstNotNullOfOrNull { it.trialId }, moments = told.flatMap { it.moments }.distinct()) }.sortedByDescending { it.time }

    /** Steps of a challenge with one of the foods [ids] that went badly. Both sides name them by their day, which is that of the server. */
    private fun severeSteps(ids: Set<String>, before: Long): List<Reason> = challenges.filter { it.foodItemId in ids }.flatMap { challenge ->
        challenge.steps.withIndex().filter { (_, step) -> step.outcome == "SEVERE" }.mapNotNull { (index, step) ->
            val at = step.time ?: shared.midnight(LocalDate.parse(challenge.startDate).plusDays(step.dayOffset.toLong()))
            val date = shared.dateOf(at).toString()
            // How it went is said some time in the days after it. The same step may be taken once more on another day.
            val moment = Moment(at, at + SEVERE_WINDOW_MS, "${challenge.id}#$index@$date", 0)
            if (at < before) Reason("CHALLENGE_SEVERE", at, date, challengeId = challenge.id, moments = listOf(moment)) else null
        }
    }

    /** When a food was eaten: at that moment, or some time [from] then [until] then. */
    private class Exposure(val from: Long, val until: Long = from)

    /** What there is to say where the clocks go by [zone]: when a day begins, and which moment "at eight" is. */
    private inner class Clock(val zone: ZoneId) {
        /** The days with a tag for airways or circulation that was not logged live, so that it belongs to no reaction. */
        private val untimed: Map<LocalDate, List<Moment>> by lazy {
            conn.query(
                """
                SELECT t.date, t.timestamp, t.createdAt, t.id FROM day_tags t
                JOIN tags g ON g.id = t.tagId JOIN symptom_defs d ON d.id = g.symptomDefId
                WHERE t.deleted = 0 AND g.category = 'SYMPTOM' AND d.organSystem IN ($ORGANS)
                  AND (t.timestamp IS NULL OR ABS(t.timestamp - t.createdAt) > 120000)
                """.trimIndent(),
            ) {
                val date = LocalDate.parse(it.string(1))
                date to Moment.sometime(midnight(date), midnight(date.plusDays(1)) - 1, it.longOrNull(2), it.getLong(3), it.string(4))
            }.groupBy({ it.first }, { it.second })
        }

        fun midnight(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

        fun dateOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

        /** [Safety.about], only what had begun by [before]. */
        fun about(thing: TrialThing, trials: List<Trial>, before: Long = Long.MAX_VALUE): List<Reason> {
            val tried = trials.filter { !it.isHeld && concerns(thing, it.thing) }
            val eaten = if (thing.kind == Rules.Trials.FOOD && thing.foodItemId != null) eaten(thing.foodItemId, tried, before) else emptyList()
            return eaten + tried.flatMap { during(it, before) }
        }

        /** [Safety.during], only what had begun by [before]. */
        fun during(trial: Trial, before: Long = Long.MAX_VALUE): List<Reason> {
            val (start, end) = trial.since(zone) to minOf(before, midnight(trial.end.plusDays(TrialEvaluator.AFTER + 1L)))
            val timed = reactions.mapNotNull { critical ->
                val moments = (listOfNotNull(critical.severe) + critical.symptoms).filter { it.within(start, end) }
                if (moments.isEmpty()) null else reason("TRIAL_REACTION", critical.reaction, moments)
            }
            return (timed + untimed("TRIAL_REACTION") { it.within(start, end) }).map { it.copy(trialId = trial.id) }
        }

        private fun eaten(foodId: String, tried: List<Trial>, before: Long): List<Reason> {
            val ids = foodNames.keys.filter { same(foodNames, it, foodId) }.toSet() + foodId
            val marks = ids.joinToString(",") { "?" }
            val args = ids.toTypedArray()
            val exposures = ArrayList<Exposure>()
            for (challenge in challenges) if (challenge.foodItemId in ids) challenge.steps.forEach { step -> if (step.time != null && step.mealEntryId == null) exposures += Exposure(step.time) }
            val reasons = ArrayList(severeSteps(ids, before))
            if (reactions.isEmpty() && untimed.isEmpty()) return reasons

            exposures += conn.query(
                "SELECT m.timestamp FROM meal_entries m JOIN ${Tables.MEAL_FOODS} x ON x.mealEntryId = m.id WHERE m.deleted = 0 AND x.foodItemId IN ($marks)", *args,
            ) { Exposure(it.getLong(1)) }
            // A food that is tried is eaten without an entry; without a time, at any time of the day that belongs to the trial.
            for (trial in tried) {
                exposures += trial.eatenOn(zone).map { day ->
                    trial.moment(day, zone)?.let { Exposure(it) } ?: Exposure(maxOf(midnight(day), trial.begins(zone)), minOf(midnight(day.plusDays(1)), trial.ends(zone)) - 1)
                }
            }
            exposures.sortBy { it.from }
            // While something went on it may have been eaten just before that got severe.
            fun latest(moment: Moment, window: Long): Exposure? = exposures.lastOrNull { moment.follows(it.from, it.until + window) }
            fun delay(exposure: Exposure, moment: Moment): Int? =
                if (exposure.from == exposure.until && exposure.from <= moment.from) ((moment.from - exposure.from) / 60_000).toInt() else null

            val told = HashSet<String>()
            for (critical in reactions) {
                val severe = critical.severe?.takeIf { it.from < before }
                val symptoms = critical.symptoms.filter { it.from < before }
                val exposure = severe?.let { latest(it, SEVERE_WINDOW_MS) }
                if (exposure != null) {
                    reasons += reason("SEVERE_REACTION", critical.reaction, listOf(severe) + symptoms, delay(exposure, severe))
                } else {
                    // The first of them after which it had been eaten; one before that has nothing to do with it.
                    val first = symptoms.indexOfFirst { latest(it, CRITICAL_WINDOW_MS) != null }
                    if (first < 0) continue
                    val moments = symptoms.drop(first)
                    reasons += reason("CRITICAL_SYMPTOM", critical.reaction, moments, delay(latest(moments[0], CRITICAL_WINDOW_MS)!!, moments[0]))
                }
                critical.reaction.episodeId?.let { told += it }
            }
            reasons += untimed("CRITICAL_UNTIMED") { it.from < before && latest(it, CRITICAL_WINDOW_MS) != null }

            conn.query("SELECT id, date, startTime, endTime, grade, suspectedFoodIds FROM episodes WHERE deleted = 0 AND grade >= 3 AND startTime < ?", before) { rs ->
                val suspects = runCatching { Json.parseToJsonElement(rs.string(6)).jsonArray.map { it.jsonPrimitive.content } }.getOrDefault(emptyList())
                if (suspects.any { it in ids } && rs.string(1) !in told) {
                    val start = rs.getLong(3)
                    reasons += Reason(
                        "LINKED_EPISODE", start, rs.string(2), rs.getInt(5), episodeId = rs.string(1),
                        moments = listOf(Moment(start, rs.longOrNull(4) ?: (start + Reactions.OPEN_EPISODE_MS), rs.string(1), rs.getInt(5))),
                    )
                }
            }
            return reasons
        }

        private fun reason(kind: String, reaction: Reaction, moments: List<Moment>, delayMin: Int? = null): Reason {
            val time = moments.minOf { it.from }
            val date = if (time == reaction.start) reaction.date else dateOf(time).toString()
            return Reason(kind, time, date, reaction.grade, reaction.organSystems.sorted(), delayMin, reaction.episodeId, began = reaction.start, moments = moments)
        }

        private fun untimed(kind: String, which: (Moment) -> Boolean): List<Reason> = untimed.mapNotNull { (date, all) ->
            val moments = all.filter(which)
            if (moments.isEmpty()) null else Reason(kind, moments.maxOf { it.until }, date.toString(), moments = moments)
        }
    }

    companion object {
        val CRITICAL_ORGANS: Set<String> = Rules.CRITICAL_ORGANS
        const val CRITICAL_WINDOW_MS = 24 * Reactions.HOUR
        const val SEVERE_WINDOW_MS = 72 * Reactions.HOUR
        private const val LONG_REACTION_DAYS = 31L
        private val ORGANS = Rules.CRITICAL_ORGANS.joinToString(",") { "'$it'" }

        /** The days with an entry that tells of something critical: seldom there are many. */
        private val CRITICAL_DAYS = """
            SELECT date FROM episodes WHERE deleted = 0 AND grade >= 3
            UNION SELECT e.date FROM symptom_entries e JOIN symptom_defs d ON d.id = e.symptomDefId WHERE e.deleted = 0 AND d.organSystem IN ($ORGANS)
            UNION SELECT t.date FROM day_tags t JOIN tags g ON g.id = t.tagId JOIN symptom_defs d ON d.id = g.symptomDefId
                WHERE t.deleted = 0 AND g.category = 'SYMPTOM' AND d.organSystem IN ($ORGANS)
        """.trimIndent()

        fun critical(event: ReactionEvent) = event.organSystem in CRITICAL_ORGANS

        fun critical(reaction: Reaction) = Rules.discussWithDoctor(reaction.grade, reaction.organSystems)

        /** Whether the [confirmations] cover everything about all the [reasons]. */
        fun confirmed(reasons: List<Reason>, confirmations: List<Confirmation>): Boolean =
            reasons.all { reason -> reason.moments.all { moment -> confirmations.any { it.covers(moment) } } }

        /** Everything there is to say about the [reasons], and whether the person has said that a doctor knows. */
        fun toDto(reasons: List<Reason>, confirmations: List<Confirmation>) = ChallengeSafetyDto(
            required = reasons.isNotEmpty(),
            confirmed = reasons.isNotEmpty() && confirmed(reasons, confirmations),
            reasons = reasons.map { it.toDto() },
            known = Confirmation.names(reasons.flatMap { it.moments }),
        )

        /**
         * The person says [now] that a doctor knows of the [reasons]. [told] is what they were shown; if there is more by now, that
         * is no word about it, and the answer is null. Null: whatever there is.
         */
        fun confirm(reasons: List<Reason>, told: List<String>?, now: Long): Confirmation? {
            val moments = reasons.flatMap { it.moments }
            told?.let(Confirmation::check)
            return Confirmation(now, told ?: Confirmation.names(moments)).takeIf { moments.all(it::names) }
        }
    }
}
