package com.mcas.core.service

import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.analysis.Safety
import com.mcas.core.analysis.Sign
import com.mcas.core.analysis.SignDays
import com.mcas.core.analysis.TrialEvaluator
import com.mcas.core.analysis.TrialOutcome
import com.mcas.core.analysis.TrialSpan
import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodDto
import com.mcas.core.api.McasJson
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialClearSignDto
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialDayValuesDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialNumbersDto
import com.mcas.core.api.TrialOtherDto
import com.mcas.core.api.TrialPartDto
import com.mcas.core.api.TrialReportDto
import com.mcas.core.api.TrialResultDto
import com.mcas.core.api.TrialSignDaysDto
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import com.mcas.core.api.badRequest
import com.mcas.core.api.conflict
import com.mcas.core.api.notFound
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.doubleOrNull
import com.mcas.core.store.intOrNull
import com.mcas.core.store.query
import com.mcas.core.store.string
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.encodeToJsonElement

/**
 * Trials (ADR 0025): the person starts one, says on which days they did without, ends it and judges it. One with a medication
 * stands beside the regular medication and never changes its plan: the intakes of its days follow from both
 * ([StandingIntakes]), and afterwards everything is as it always was. Reading, the days of a trial are compared with those
 * around it ([TrialEvaluator]); that writes nothing and proposes nothing, neither what to try nor a dose.
 */
class TrialService(
    private val db: SqlDatabase,
    private val store: RowStore,
    private val entries: EntryService,
    private val schedules: ScheduleService,
    private val zone: ZoneId,
) {
    private val spec = Tables.trials

    init {
        entries.follow(HELD_BY) { holdBack(it, store, zone) }
    }

    // ---- Writing -------------------------------------------------------------------------

    /**
     * With [TrialInput.start] the person starts it, now or on a later day, or writes down one that is over: its days are
     * checked, and so is whether a doctor has to know. Without, the row is only stored.
     */
    fun create(input: TrialInput): TrialDto {
        val values = values(input, null)
        return db.write { conn ->
            val start = input.start
            fun insert(row: Row) = entries.insert(conn, spec, row, id = input.id, createdAt = input.createdAt).toTrialDto()
            // The same request once more: nothing is started twice, and what the server has added since is no other content.
            if (input.id?.let { store.get(conn, spec, it) } != null) return@write insert(values - HELD_BACK - if (start == null) emptySet() else CONFIRMED + BEGINS)
            if (start == null) return@write insert(values)
            // The moment at which the person did that, also if it arrives only now.
            val begins = minOf(input.createdAt ?: store.now(), store.now()).takeIf { SchedulePlan.date(it, zone).toString() == values["startDate"] }
            val row = judged(values + Safety.Confirmation.fields(null) + mapOf(BEGINS to begins, ENDS to null), null)
            val trial = Trial(Stored(Values.complete(spec, row + mapOf("id" to (input.id ?: Ids.newId())), null, store.now()), 0, deleted = false, updatedBy = null, origin = null))
            checkDays(conn, trial, trial.start..trial.end)
            // What happened on its first day before it began, or since then if it is written down later, is no reason not to.
            insert(row + Safety.Confirmation.fields(confirmed(conn, trial, start, own = emptyList())))
        }
    }

    /** The row as the person corrects it, with what follows from that. What kind of trial it is never changes. */
    fun update(id: String, input: TrialInput): TrialDto = db.write { conn ->
        val before = store.get(conn, spec, id)
        if (before != null && before.data["kind"] != input.kind) badRequest(ErrorCodes.VALIDATION, "the kind of a trial cannot change")
        val values = values(input, before?.data)
        if (before == null || WriteContext.current.pushed) return@write entries.change(conn, spec, id, input.baseRev, values).toTrialDto()
        entries.change(conn, spec, id, input.baseRev, values - FOLLOWS + (SKIPPED to skipped(conn, before, input)), follows = { row ->
            corrected(conn, Trial(before), row, input.start ?: TrialStartInput())
        }).toTrialDto()
    }

    /**
     * What follows when the person corrects [was] to [row]. Days it gets, and whatever makes it one with something else or
     * gives one that did not begin another beginning, are checked like those of a new one.
     */
    private fun corrected(conn: Sql, was: Trial, row: Row, said: TrialStartInput): Row {
        val (start, end) = listOf("startDate", "endDate").map { LocalDate.parse(row[it] as String) }
        val today = today()
        val same = Safety(conn, zone).concerns(was.thing, thing(row))
        // One that did not begin only does if it is planned anew. Whatever else is said about it, its days stay what they were.
        val held = was.isHeld && start == was.start && (same || start <= today)
        val moments = mapOf(
            BEGINS to when {
                // Moved to today before it had begun, it begins now.
                start == today && (was.start > start || was.isHeld && !held) -> WriteContext.current.editedAt(store.now())
                start == was.start -> was.beginsAt
                else -> null
            },
            ENDS to was.endsAt.takeIf { end == was.end },
        )
        val changed = judged(row + moments + (HELD_BACK to held) + Safety.Confirmation.fields(was.confirmation.takeIf { same }), was)
        val trial = Trial(was.stored.copy(data = was.stored.data + changed))
        val added = listOf(start..minOf(end, was.start.minusDays(1)), maxOf(start, was.end.plusDays(1))..end).filterNot { it.isEmpty() }
        // The plan has nothing to say about what was taken instead of it on days that the trial had before.
        for (days in if (same && trial.medicationDefId == was.medicationDefId) added else listOf(start..end)) checkDays(conn, trial, days)
        // Let begin later than it did, it leaves days behind: what happened in them is not to be asked about any less, whatever it is called now.
        val left = was.takeIf { !it.isHeld && it.start <= today && it.start < start }?.let { Trial(it.stored.copy(data = it.stored.data + ("title" to row["title"]))) }
        val anew = was.isHeld || left != null || added.any { it.endInclusive >= today }
        val confirmation = when {
            held || same && !anew && !said.safetyConfirmed -> trial.confirmation
            else -> confirmed(conn, trial, said, listOfNotNull(trial.takeIf { anew || said.safetyConfirmed }, left))
        }
        return moments + mapOf(HELD_BACK to held, "verdict" to changed["verdict"]) + Safety.Confirmation.fields(confirmation)
    }

    /**
     * The days left out as [input] says them. Those outside of the trial, which nobody sees ([toTrialDto]), stay: they count
     * again as soon as it gets these days back.
     */
    private fun skipped(conn: Sql, before: Stored, input: TrialInput): List<String> {
        fun days(row: Row) = (row[SKIPPED] as List<*>).map { it.toString() }
        val said = input.skippedDates ?: return days(before.data)
        val seen = input.baseRev?.takeIf { it != before.rev }?.let { store.snapshotAt(conn, spec.name, before.id, it) } ?: before.data
        return (said + days(seen).filter { it !in (seen["startDate"] as String)..(seen["endDate"] as String) }).distinct().sorted()
    }

    /** A verdict is about a trial that is over: one that goes on although it has one is to be judged anew. */
    private fun judged(row: Row, was: Trial?): Row {
        val verdict = row["verdict"]
        if (verdict == null || LocalDate.parse(row["endDate"] as String) < today() || row[ENDS] != null) return row
        if (verdict != was?.stored?.data?.get("verdict")) badRequest(ErrorCodes.VALIDATION, "a verdict needs a trial that is over")
        return row + ("verdict" to null)
    }

    /**
     * Whether [trial] may have [days]: only one at a time, a new medication is not taken regularly then, and another dose or
     * none needs one that is.
     */
    private fun checkDays(conn: Sql, trial: Trial, days: ClosedRange<LocalDate>) {
        if (Trials.between(conn, days.start, days.endInclusive).any { it.id != trial.id }) conflict(ErrorCodes.TRIAL_OVERLAP, "another trial has some of these days")
        trial.medicationDefId?.let { medication ->
            val plan = StandingIntakes.plan(conn, medication)
            val taken = generateSequence(days.start) { it.plusDays(1) }.takeWhile { it <= days.endInclusive }.map { day -> plan.any { it.isTaken(day, zone) } }
            val fits = if (trial.kind == Rules.Trials.MEDICATION) taken.none { it } else taken.all { it }
            if (!fits) conflict(ErrorCodes.TRIAL_PLAN, "it does not go with the regular medication")
        }
    }

    /**
     * That a doctor knows of everything severe about the same thing, as a trial with days to come needs it (ADR 0008): the
     * person has said so before, or it is [said] with this change. Otherwise the answer names what there is to discuss. What
     * happened in the trial itself counts on the days of [own].
     */
    private fun confirmed(conn: Sql, trial: Trial, said: TrialStartInput, own: List<Trial>): Safety.Confirmation? {
        if (trial.isOver(today(), zone)) return trial.confirmation
        val reasons = Safety(conn, zone).about(trial.thing, Trials.all(conn).filter { it.id != trial.id } + own)
        if (Safety.confirmed(reasons, listOfNotNull(trial.confirmation))) return trial.confirmation
        val confirmation = if (said.safetyConfirmed) Safety.confirm(reasons, said.safetyConfirmedFor, store.now()) else null
        return confirmation ?: conflict(
            ErrorCodes.SAFETY_CONFIRMATION_REQUIRED, "discuss with a doctor and confirm before starting", McasJson.encodeToJsonElement(Safety.toDto(reasons, emptyList())),
        )
    }

    /** Ends a trial: right now if its last day is today, otherwise with the end of that day. */
    fun end(id: String, input: TrialEndInput): TrialDto {
        val last = LocalDate.parse(Validation.date(input.lastDate, "lastDate"))
        val now = store.now()
        val at = Validation.range(input.at, "at", Rules.TIMESTAMP.first, now + Rules.MAX_CLOCK_SKEW_MS) ?: now
        val today = SchedulePlan.date(at, zone)
        return db.write { conn ->
            val trial = live(conn, id)
            if (last < trial.start || last > trial.end) badRequest(ErrorCodes.VALIDATION, "lastDate must lie within the trial")
            if (last == trial.end && (last != today || trial.ended(zone) != null)) return@write trial.stored.toTrialDto()
            entries.change(conn, spec, id, input.baseRev, mapOf("endDate" to last.toString(), ENDS to at.takeIf { last == today })).toTrialDto()
        }
    }

    /** Says that the person did without on [dateRaw], or not after all. With a medication the usual plan is what counts then. */
    fun setDay(id: String, dateRaw: String, input: TrialDayInput): TrialDto {
        val date = LocalDate.parse(Validation.date(dateRaw))
        return db.write { conn ->
            val trial = live(conn, id)
            if (!trial.covers(date)) badRequest(ErrorCodes.VALIDATION, "$date is no day of the trial")
            if ((date in trial.skipped) == !input.done) return@write trial.stored.toTrialDto()
            val said = (trial.stored.data[SKIPPED] as List<*>).map { it.toString() }
            val skipped = if (input.done) said - "$date" else (said + "$date").sorted()
            entries.change(conn, spec, id, input.baseRev, mapOf(SKIPPED to skipped)).toTrialDto()
        }
    }

    fun setVerdict(id: String, input: TrialVerdictInput): TrialDto = db.write { conn ->
        val trial = live(conn, id)
        val verdict = Validation.oneOf(input.verdict, "verdict", Rules.Trials.verdicts(trial.kind), nullable = true)
        if (verdict == trial.stored.data["verdict"]) return@write trial.stored.toTrialDto()
        if (verdict != null && (trial.isHeld || !trial.isOver(today(), zone))) badRequest(ErrorCodes.VALIDATION, "a verdict needs a trial that is over")
        entries.change(conn, spec, id, input.baseRev, mapOf("verdict" to verdict)).toTrialDto()
    }

    /** Takes the person's verdict over as the food's tolerance – only on this explicit request. */
    fun applyVerdict(id: String, input: ApplyVerdictInput): FoodDto = db.write { conn ->
        val trial = live(conn, id)
        val tolerance = Rules.Trials.TOLERANCES[trial.stored.data["verdict"] as String?] ?: conflict(ErrorCodes.NO_VERDICT, "no verdict that maps to a tolerance")
        val food = store.get(conn, Tables.foodItems, trial.foodItemId!!)
        if (food?.deleted == false && food.data["tolerance"] == tolerance) return@write food.toFoodDto()
        entries.change(conn, Tables.foodItems, trial.foodItemId, input.foodBaseRev, mapOf("tolerance" to tolerance)).toFoodDto()
    }

    /** Deletes a trial that never was, and with it what was noted about intakes that only it had planned. */
    fun delete(id: String, baseRev: Long?) = db.write { conn ->
        if (!entries.startDelete(conn, spec, id, baseRev)) return@write
        val trial = Trial(store.get(conn, spec, id)!!)
        store.tombstone(conn, spec, id, WriteContext.current.source)
        if (trial.kind == Rules.Trials.MEDICATION) schedules.forget(conn, trial.medicationDefId!!, trial::covers)
    }

    private fun live(conn: Sql, id: String): Trial = Trial(store.get(conn, spec, id)?.takeUnless { it.deleted } ?: notFound("trials/$id"))

    private fun today(): LocalDate = SchedulePlan.date(store.now(), zone)

    // ---- Reading -------------------------------------------------------------------------

    fun list(): List<TrialGroupDto> = db.read { conn ->
        val trials = Trials.all(conn)
        if (trials.isEmpty()) return@read emptyList()
        val calendar = Calendar(conn, trials)
        trials.groupBy { it.thing }.values.map { calendar.group(it) }
    }

    fun report(id: String): TrialReportDto = db.read { conn ->
        val trials = Trials.all(conn)
        val thing = trials.find { it.id == id }?.thing ?: notFound("trials/$id")
        val calendar = Calendar(conn, trials)
        val same = trials.filter { it.thing == thing }
        TrialReportDto(calendar.group(same), same.filter(calendar::hasBegun).map(calendar::part))
    }

    /** What is to be known before [thing] is tried from [from] to [until]. */
    fun check(kind: String?, foodItemId: String?, medicationDefId: String?, title: String?, dose: Double?, from: String, until: String): TrialCheckDto {
        val thing = TrialThing.of(Validation.oneOf(kind, "kind", Rules.Trials.KINDS)!!, foodItemId, medicationDefId, title, dose)
        val first = LocalDate.parse(Validation.date(from, "startDate"))
        val last = LocalDate.parse(Validation.date(until, "endDate"))
        return db.read { conn ->
            val trials = Trials.all(conn)
            val safety = Safety(conn, zone)
            fun free(from: LocalDate, until: LocalDate) = (ChronoUnit.DAYS.between(from, until).toInt() - 1).takeIf { it < TrialEvaluator.AFTER + TrialEvaluator.GAP + TrialEvaluator.SIDE }
            TrialCheckDto(
                safety = Safety.toDto(safety.about(thing, trials), emptyList()),
                trials = trials.count { it.thing == thing },
                overlaps = trials.firstOrNull { it.start <= last && it.end >= first }?.stored?.toTrialDto(),
                freeDays = trials.filter { it.end < first && !it.isHeld }.maxOfOrNull { it.end }?.let { free(it, first) },
                freeDaysAfter = trials.filter { it.start > last && !it.isHeld }.minOfOrNull { it.start }?.let { free(last, it) },
                challenge = Challenges.all(conn).any { it.status == "ACTIVE" },
            )
        }
    }

    /** What the person said about their days, and the trials among them. */
    private inner class Calendar(private val conn: Sql, private val trials: List<Trial>) {
        val today: LocalDate = today()
        private val first: LocalDate = minOf(trials.minOf { it.start }, today).minusDays(HISTORY_DAYS)
        private val values: Map<Sign, Array<Int?>>
        private val safety = Safety(conn, zone)

        /** The days of each trial that counts; those of one that did not begin are like any other. */
        private val spans: Map<String, TrialSpan> = trials.filter { !it.isHeld }.groupBy { it.thing }.values.flatMap(::together)
            .flatMap { same -> span(same).let { span -> same.map { it.id to span } } }.toMap()
        private val evaluator: TrialEvaluator

        init {
            val size = index(maxOf(today, trials.maxOf { it.end })) + 1
            values = Sign.entries.associateWith { arrayOfNulls<Int>(size) }
            conn.query(
                "SELECT date, energyLevel, thirst, nightRating, complaints FROM daily_logs WHERE deleted = 0 AND date BETWEEN ? AND ?", first.toString(), today.toString(),
            ) { row -> Sign.entries.forEachIndexed { i, sign -> values.getValue(sign)[index(LocalDate.parse(row.string(1)))] = row.intOrNull(i + 2) } }
            // Whoever never answered in the evening is compared by their energy alone.
            val said = values.filter { (sign, series) -> sign == Sign.ENERGY || series.any { it != null } }
            evaluator = TrialEvaluator(said, spans.values.distinct(), index(today))
        }

        private fun index(day: LocalDate): Int = ChronoUnit.DAYS.between(first, day).toInt()

        /** Trials of the [same] thing that share days, because it was started on two devices, belong together. */
        private fun together(same: List<Trial>): List<List<Trial>> = same.sortedBy { it.start }.fold(ArrayList<ArrayList<Trial>>()) { groups, trial ->
            groups.apply { if (lastOrNull()?.any { it.end >= trial.start } == true) last() += trial else this += arrayListOf(trial) }
        }

        /** The days of a trial, or of several of them that belong [together]: each counts once, unless one of them was left out on it. */
        private fun span(same: List<Trial>): TrialSpan {
            val end = same.maxOf { it.end }
            val done = same.associateWith { Trials.withoutIt(conn, it, today, zone) }.let { without ->
                generateSequence(same.first().start) { it.plusDays(1) }.takeWhile { it <= end }.filter { day -> same.none { it.covers(day) && day in without.getValue(it) } }.toSet()
            }
            val skipped = generateSequence(same.first().start) { it.plusDays(1) }.takeWhile { it <= end }.filter { it !in done }
            return TrialSpan(index(same.first().start), index(end), skipped.map(::index).toSet(), ended = same.filter { it.end == end }.all { it.ended(zone) != null })
        }

        fun hasBegun(trial: Trial): Boolean = trial.start <= today && !trial.isHeld

        private fun state(trial: Trial): String = when {
            trial.isHeld -> HELD
            trial.start > today -> PLANNED
            !trial.isOver(today, zone) -> RUNNING
            !evaluator.isComplete(spans.getValue(trial.id)) -> WAITING
            else -> OVER
        }

        /** [same] are all trials of one thing, the latest first. */
        fun group(same: List<Trial>): TrialGroupDto {
            // The next one may be planned already: what goes on now, or waits for its result, is what matters. One that will
            // begin comes before one that does not.
            val states = same.associateWith(::state)
            val current = same.firstOrNull { states[it] == RUNNING } ?: same.firstOrNull { states[it] == WAITING } ?: same.lastOrNull { states[it] == PLANNED } ?: same.first()
            val state = states.getValue(current)
            val span = spans[current.id]
            val after = span?.let(evaluator::after).orEmpty()
            val begun = same.filter(::hasBegun)
            val result = if (begun.isEmpty()) null else evaluator.compare(begun.map { spans.getValue(it.id) }.distinct())
            val comparable = span == null || evaluator.hasRoom(span)
            return TrialGroupDto(
                trials = same.map { it.stored.toTrialDto() },
                trialId = current.id,
                state = state,
                day = when (state) {
                    RUNNING -> index(today) - index(current.start) + 1
                    WAITING -> after.count { it < index(today) }
                    else -> null
                },
                days = when (state) {
                    OVER -> null
                    WAITING -> after.size
                    else -> current.days
                },
                comparable = comparable,
                resultOn = if (state == OVER || state == HELD || !comparable) null else first.plusDays((after.lastOrNull() ?: span!!.last ?: span!!.end) + 1L).toString(),
                result = result?.let {
                    TrialResultDto(it.outcome.name, it.signs.map(Sign::name), it.leading.map(Sign::name), it.clear.map { (sign, worse) -> TrialClearSignDto(sign.name, worse) }, it.trials)
                } ?: TrialResultDto(TrialOutcome.RUNNING.name),
                verdict = begun.firstOrNull { it.isOver(today, zone) }?.stored?.data?.get("verdict") as String?,
                safety = Safety.toDto(safety.about(current.thing, trials), same.mapNotNull { it.confirmation }),
            )
        }

        fun part(trial: Trial): TrialPartDto {
            val span = spans.getValue(trial.id)
            val around = evaluator.around(span).toSet()
            val last = span.last ?: span.end
            val from = span.start - TrialEvaluator.SIDE
            val until = minOf(index(today), last + TrialEvaluator.GAP + TrialEvaluator.SIDE)
            return TrialPartDto(
                trialId = trial.id,
                days = (from..until).map { day ->
                    fun said(sign: Sign) = values.getValue(sign)[day]
                    val part = when {
                        // It may be a day left out itself, and is compared all the same.
                        day == last -> if (day in span.done) "TRIAL" else "NEXT"
                        day in span.start..span.end -> if (day in span.skipped) "SKIPPED" else "TRIAL"
                        day !in around -> "LEFT_OUT"
                        day < span.start -> "BEFORE"
                        else -> "AFTER"
                    }
                    TrialDayValuesDto(first.plusDays(day.toLong()).toString(), part, said(Sign.ENERGY), said(Sign.THIRST), said(Sign.NIGHT), said(Sign.COMPLAINTS))
                },
                numbers = evaluator.numbers(span).map { TrialNumbersDto(it.sign.name, it.trial.toDto(), it.around.toDto()) },
                critical = safety.during(trial).map { it.toDto() },
                others = (others(first.plusDays(from.toLong()), first.plusDays(until.toLong())) + beside(trial, first.plusDays(last.toLong()))).sortedBy { it.date },
                alike = around.filter { it < index(today) }.map { first.plusDays(it.toLong()) }.let { days -> if (days.isEmpty()) 0 else alike(trial, days) },
            )
        }

        /** On how many of the [days] it was as in the [trial] all the same; of a habit nobody knows. */
        private fun alike(trial: Trial, days: List<LocalDate>): Int {
            val (from, to) = days.min() to days.max()
            if (trial.foodItemId != null) {
                val eaten = conn.query(
                    "SELECT DISTINCT m.date FROM meal_entries m JOIN ${Tables.MEAL_FOODS} x ON x.mealEntryId = m.id WHERE m.deleted = 0 AND x.foodItemId = ? AND m.date BETWEEN ? AND ?",
                    trial.foodItemId, from.toString(), to.toString(),
                ) { LocalDate.parse(it.string(1)) }.toSet()
                return days.count { it in eaten }
            }
            val medication = trial.medicationDefId ?: return 0
            val doses = StandingIntakes.between(conn, from, to, zone).filter { it.medicationDefId == medication && it.taken }.map { LocalDate.parse(it.date) to it.dose } +
                conn.query("SELECT date, dose FROM medication_entries WHERE deleted = 0 AND medicationDefId = ? AND date BETWEEN ? AND ?", medication, from.toString(), to.toString()) {
                    LocalDate.parse(it.string(1)) to it.doubleOrNull(2)
                }
            val taken = doses.groupBy({ it.first }, { it.second })
            val plan = StandingIntakes.plan(conn, medication)
            return days.count { day ->
                when (trial.kind) {
                    // Not on the days between two intakes, and only entries tell whether it was taken where they have to.
                    Rules.Trials.OMIT -> day !in taken && plan.none { it.covers(day) && (!it.standing || !it.inRhythm(day)) }
                    Rules.Trials.DOSE -> trial.dose in taken[day].orEmpty()
                    else -> day in taken
                }
            }
        }

        private fun SignDays.toDto() = TrialSignDaysDto(days, mean?.let { (it * 100).roundToLong() / 100.0 }, more, less)

        /** Other things that were tried on days of [trial], up to its [last] one: two devices did not know of each other. */
        private fun beside(trial: Trial, last: LocalDate): List<TrialOtherDto> = trials.filter { !it.isHeld && it.thing != trial.thing && it.start <= last && it.end >= trial.start }
            .map { TrialOtherDto("TRIAL", it.start.toString(), it.id, it.stored.toTrialDto()) }

        /** What else changed from [from] to [until]: the regular medication, also the one that is tried, and food challenges. */
        private fun others(from: LocalDate, until: LocalDate): List<TrialOtherDto> {
            val changes = store.list(conn, Tables.medicationSchedules, "deleted = 0", orderBy = "startDate, rowid")
                .groupBy { it.data["medicationDefId"] as String }
                .flatMap { (medication, rows) -> changes(rows.map { it.toPhase() }).filter { it in from..until }.map { TrialOtherDto("MEDICATION", it.toString(), medication) } }
            val challenges = Challenges.all(conn).filter { it.status != "PLANNED" && it.startDate in "$from".."$until" }
            return changes + challenges.map { TrialOtherDto("CHALLENGE", it.startDate, it.foodItemId) }
        }

        /** The days on which a medication began, ended or changed. */
        private fun changes(phases: List<Phase>): List<LocalDate> {
            val plan = SchedulePlan.untangle(phases)
            return plan.flatMapIndexed { i, phase ->
                val before = plan.getOrNull(i - 1)
                val after = plan.getOrNull(i + 1)
                fun goesOn(a: Phase, b: Phase) = ChronoUnit.DAYS.between(a.end!!, b.start) <= a.everyDays
                listOfNotNull(
                    phase.start.takeUnless { before != null && goesOn(before, phase) && before.sameAs(phase) },
                    phase.end?.plusDays(1)?.takeUnless { after != null && goesOn(phase, after) },
                )
            }.distinct()
        }
    }

    // ---- Input ---------------------------------------------------------------------------

    private fun thing(row: Row) = TrialThing.of(
        row["kind"] as String, row["foodItemId"] as String?, row["medicationDefId"] as String?, row["title"] as String?, (row["dose"] as Number?)?.toDouble(),
    )

    private fun values(input: TrialInput, current: Row?): Row {
        val startDate = Validation.date(input.startDate, "startDate")
        val endDate = Validation.date(input.endDate, "endDate")
        val skipped = input.skippedDates?.map { Validation.date(it, "skippedDates") }?.distinct()?.sorted()
        // Only a phone that syncs has decided this already; it sends every field of its row. The clock of one that is ahead
        // confirms nothing that is still to come.
        val pushed = WriteContext.current.pushed
        fun moment(value: Long?, field: String) = if (pushed) value?.let { Validation.timestamp(it, field) } else current?.get(field)
        val row = mapOf(
            "kind" to Validation.oneOf(input.kind, "kind", Rules.Trials.KINDS),
            "foodItemId" to input.foodItemId,
            "medicationDefId" to input.medicationDefId,
            "title" to Validation.text(input.title, "title", Rules.NAME_MAX),
            "dose" to Validation.range(input.dose, "dose", Rules.DOSE),
            "times" to (input.times?.let { clockJson(Validation.clockTimes(it)) } ?: current?.get("times") ?: clockJson(emptyList())),
            "everyDays" to (Validation.range(input.everyDays?.toLong(), "everyDays", Rules.EVERY_DAYS) ?: current?.get("everyDays") ?: 1L),
            "startDate" to startDate,
            "endDate" to endDate,
            BEGINS to moment(input.beginsAt, BEGINS),
            ENDS to moment(input.endsAt, ENDS),
            "amount" to Validation.text(input.amount, "amount", Rules.Trials.AMOUNT_MAX),
            "time" to input.time?.let { Validation.clockTime(it, "time").toString() },
            // Also of days it does not have any more: the other side may move it just when someone leaves out a day here.
            SKIPPED to (skipped ?: current?.get(SKIPPED) ?: emptyList<String>()),
            "verdict" to input.verdict,
            Safety.Confirmation.AT to moment(input.safetyConfirmedAt?.coerceAtMost(store.now()), Safety.Confirmation.AT),
            Safety.Confirmation.FOR to (if (pushed) input.safetyConfirmedFor?.also(Safety.Confirmation::check) else current?.get(Safety.Confirmation.FOR)).let { it ?: emptyList<String>() },
            HELD_BACK to (if (pushed) input.held else current?.get(HELD_BACK)).let { it ?: false },
            "comment" to Validation.text(input.comment, "comment", Rules.COMMENT_MAX),
        )
        checkRow(row)
        return row
    }

    companion object {
        const val PLANNED = "PLANNED"
        const val HELD = "HELD"
        const val RUNNING = "RUNNING"
        const val WAITING = "WAITING"
        const val OVER = "OVER"
        private val CONFIRMED = setOf(Safety.Confirmation.AT, Safety.Confirmation.FOR)
        private const val BEGINS = "beginsAt"
        private const val ENDS = "endsAt"
        private const val SKIPPED = "skippedDates"

        /** Of a row; as a state it is another word ([HELD]). */
        private const val HELD_BACK = "held"

        /** What nobody says when they correct a trial: it follows from the rest. */
        private val FOLLOWS = CONFIRMED + setOf(BEGINS, ENDS, HELD_BACK)

        /** What [holdBack] goes by: when something was eaten or tried, what happened then, and what belongs together. */
        private val HELD_BY = with(Tables) {
            setOf(trials, mealEntries, episodes, symptomEntries, dayTags, foodChallenges, foodItems, medicationDefs, tags, symptomDefs)
        }

        /**
         * Holds back the trials that were planned ahead and must not begin by themselves: something severe had happened with
         * the same thing by then, and nobody has said since that a doctor knows ([Safety.speaksAgainst]). It follows every
         * write that may change the answer ([HELD_BY]), as long as their first day is not over, and is stored. A trial that
         * has begun is not undone by what is entered or put right later. And one that was held back stays so until the person
         * plans it anew: a phone and its server know different things, and each would undo what the other had decided.
         */
        fun holdBack(conn: Sql, store: RowStore, own: ZoneId) {
            val zone = SyncZone.of(conn, own)
            val ahead = Trials.from(conn, SchedulePlan.date(store.now(), zone)).filter { it.isAhead(zone) && !it.isHeld }
            if (ahead.isEmpty()) return
            val safety = Safety(conn, zone)
            val trials = Trials.all(conn).associateByTo(LinkedHashMap()) { it.id }
            for (trial in ahead) {
                if (!safety.speaksAgainst(trial, trials.values.toList())) continue
                val held = trial.stored.data + mapOf(HELD_BACK to true, "updatedAt" to maxOf(store.now(), trial.stored.updatedAt + 1))
                store.put(conn, Tables.trials, held, WriteContext.current.source)
                trials[trial.id] = Trial(store.get(conn, Tables.trials, trial.id)!!)
            }
        }

        /** So far back the calendar goes that tells which differences are usual. */
        private const val HISTORY_DAYS = 365L

        /** Rules between the fields of a trial, also after a merge of two versions. */
        fun checkRow(row: Row) {
            val kind = row["kind"] as String
            fun need(field: String, wanted: Boolean) {
                if ((row[field] != null) != wanted) badRequest(ErrorCodes.VALIDATION, if (wanted) "$field is required for $kind" else "$field does not belong to $kind")
            }
            need("foodItemId", kind == Rules.Trials.FOOD)
            need("medicationDefId", kind in Rules.Trials.OF_MEDICATION)
            need("title", kind == Rules.Trials.HABIT)
            need("dose", kind == Rules.Trials.MEDICATION || kind == Rules.Trials.DOSE)
            val times = (row["times"] as JsonArray).size
            if (kind == Rules.Trials.MEDICATION && times == 0) badRequest(ErrorCodes.VALIDATION, "times are required for $kind")
            if (kind != Rules.Trials.MEDICATION && kind != Rules.Trials.DOSE && times > 0) badRequest(ErrorCodes.VALIDATION, "times do not belong to $kind")
            if (kind != Rules.Trials.MEDICATION && (row["everyDays"] as Number).toInt() != 1) badRequest(ErrorCodes.VALIDATION, "everyDays does not belong to $kind")
            if (kind != Rules.Trials.FOOD) listOf("amount", "time").forEach { need(it, false) }
            val days = ChronoUnit.DAYS.between(LocalDate.parse(row["startDate"] as String), LocalDate.parse(row["endDate"] as String)) + 1
            if (days !in Rules.Trials.DAYS) badRequest(ErrorCodes.VALIDATION, "a trial lasts ${Rules.Trials.DAYS.first} to ${Rules.Trials.DAYS.last} days")
            Validation.oneOf(row["verdict"] as String?, "verdict", Rules.Trials.verdicts(kind), nullable = true)
        }
    }
}
