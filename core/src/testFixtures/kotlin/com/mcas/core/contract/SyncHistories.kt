package com.mcas.core.contract

import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.api.ApiException
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.SyncPageDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.SyncPushResultDto
import com.mcas.core.api.SyncResultDto
import com.mcas.core.api.SyncRowDto
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.store.Row
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.sync.Attached
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncContent
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncTable
import com.mcas.core.sync.SyncTables
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What a random history is made of. */
class SyncHistory(
    val name: String,
    val phones: Int = 1,
    /** How often a message gets lost or arrives late. */
    val loss: Double = 0.25,
    /** Catalogue entries share three names, so entries made on both sides become one. */
    val sameNames: Boolean = false,
    /** The server restores a backup on the way. */
    val restore: Boolean = false,
    /** Phones and server have data of their own before they meet. */
    val ownData: Boolean = false,
    /** Everyone keeps editing the same few rows. */
    val fewRows: Boolean = false,
    /** Where the phones are; the server is at home. */
    val zone: ZoneId = SYNC_ZONE,
    val steps: Int = 60,
) {
    override fun toString(): String = name
}

/** What came out of many histories. */
class SyncHistoryResult internal constructor(val runs: Int, val questions: Int, val unneeded: Int, val joined: Int, val failures: List<String>) {
    override fun toString(): String = String.format(
        Locale.ROOT, "%d histories: %.1f questions each, %d of them unneeded; %d entries joined; %d failed", runs, questions.toDouble() / runs, unneeded, joined, failures.size,
    )
}

/** The key of a row: its table and id. */
private typealias Key = Pair<String, String>

/**
 * One random history: people edit the same few rows in the web app and on the phones, connections break, a backup is
 * restored. Two checks run along:
 *
 * - With every message a phone takes, [Watch] compares each row with what the rules demand, from the last state both
 *   sides really had in common – which the test knows even when an answer was lost and the phone does not.
 * - At the end everything is in step, and [Ledger] finds every value that vanished although nobody who had seen it
 *   replaced it and nobody chose against it.
 */
internal class SyncHistoryRun(databases: List<SqlDatabase>, private val history: SyncHistory, seed: Long) {
    private val random = Random(seed)
    private val world = SyncWorld(databases, history.phones, history.zone) { (random.nextInt(9) - 4) * 3_600_000L }
    private val ledger = Ledger()
    private val watches = world.phones.map { Watch(it) }
    private val forms = arrayOfNulls<SyncWorld.Form>(history.phones)
    private var loss = history.loss
    private var version = 0
    var questions = 0
        private set

    /** The rows that were asked about although nobody had to decide anything. */
    private val needless = ArrayList<String>()
    val unneeded: Int get() = needless.size
    val joined: Int get() = ledger.joined

    /** The kinds of rows people create here. */
    private val kinds = if (history.fewRows) listOf(Tables.foodItems, Tables.dailyLogs, Tables.mealEntries, Tables.episodes, Tables.symptomEntries) else EDITED

    /** What happened, one line per row and event. */
    private val log = ArrayList<String>()

    private val seeds = SeedCatalog.symptoms.take(2).map { Ids.symptomId(it.key) }

    /** What happened to the rows that [failure] names, and to the medication they are about. */
    fun story(failure: String): String {
        val named = UUID.findAll(failure).map { it.value }.toSet()
        val ids = named + log.filter { line -> named.any { it in line } }.flatMap { line -> MEDICATION.findAll(line).map { it.groupValues[1] } }
        return log.filter { line -> ids.any { it in line } || line.startsWith("*") }.takeLast(60).joinToString("\n    ", "\n    ")
    }

    private fun chance(share: Double) = random.nextDouble() < share

    private fun <T> pick(items: List<T>): T = items[random.nextInt(items.size)]

    /** The rows a person may pick, those changed last at the end. Of the built-in symptoms two are enough. */
    private fun rows(side: SyncWorld.Side): List<Pair<TableSpec, String>> = side.db.read { sql ->
        EDITED.flatMap { spec -> side.store.list(sql, spec, "deleted = 0").map { it to spec } }
    }.filter { (stored, _) -> stored.data["seedKey"] == null || stored.id in seeds }
        .sortedBy { (stored, _) -> stored.rev }.map { (stored, spec) -> spec to stored.id }

    // ---- People --------------------------------------------------------------------------

    /** Someone creates, changes or deletes something in the web app or on a phone. */
    private fun act(side: SyncWorld.Side) {
        val rows = rows(side)
        if (side is SyncWorld.Phone && chance(0.15)) return useForm(side, rows)
        if (side is SyncWorld.Server && chance(0.08)) return challenge(side, rows)
        if (chance(0.08) && plan(side)) return
        if (chance(0.1) && tryOut(side, rows)) return
        if (chance(0.08) && enter(side)) return
        if (rows.size < 5 || chance(if (history.fewRows) 0.06 else 0.25)) return create(side, rows)
        // Mostly what was touched last, so the sides meet.
        val (spec, id) = if (chance(0.7)) pick(rows.takeLast(6)) else pick(rows)
        finish(side, side.open(spec, id), rows)
    }

    /** In the web app only: a food challenge, which keeps a food in use, begins or is deleted. Phones only hear how it went. */
    private fun challenge(server: SyncWorld.Server, rows: List<Pair<TableSpec, String>>) {
        val spec = Tables.foodChallenges
        val existing = server.db.read { sql -> server.store.list(sql, spec, "deleted = 0") }
        if (existing.isNotEmpty() && chance(0.4)) {
            pick(existing).let { server.put(spec, id = it.id, deleted = true) }
            return
        }
        val food = rows.filter { it.first === Tables.foodItems }.takeIf { it.isNotEmpty() }?.let { pick(it).second } ?: return
        val steps = JsonArray(if (chance(0.4)) listOf(buildJsonObject { put("time", world.now); put("amount", "1 TL"); put("outcome", "SEVERE") }) else emptyList())
        val id = server.put(spec, "foodItemId" to food, "startDate" to world.today, "steps" to steps)
        server.holdBack()
        log += "the server creates ${spec.name}/$id for $food $steps"
    }

    /** Someone switches a regular medication off or on, or changes its dose: several phases change together. */
    private fun plan(side: SyncWorld.Side): Boolean {
        val medications = side.all(PHASES).values.filter { !it.deleted }.map { it.fields["medicationDefId"] as String }.distinct()
        if (medications.isEmpty()) return false
        val medication = pick(medications)
        val n = ++version
        fun date(days: Int) = LocalDate.parse(world.today).plusDays(days.toLong()).toString()
        planned(side) {
            try {
                side.plan(medication) { rev, params ->
                    val phases = handle(Endpoints.scheduleList, Unit, params).filter { it.medicationDefId == medication }
                    when (random.nextInt(4)) {
                        0 -> handle(Endpoints.stopMedication, ScheduleStopInput(rev, date(1 + random.nextInt(9)).takeIf { chance(0.5) }, newId = world.newId()), params)
                        1 -> handle(Endpoints.resumeMedication, ScheduleResumeInput(rev, newId = world.newId()), params)
                        else -> pick(phases).let { phase ->
                            val from = LocalDate.parse(phase.startDate).plusDays(1L + random.nextInt(4))
                            val until = from.plusDays(random.nextInt(4).toLong()).takeIf { chance(0.5) }
                            handle(
                                Endpoints.changeSchedule,
                                ScheduleChangeInput(from.toString(), n.toDouble(), baseRev = phase.rev, newId = world.newId(), until = until?.toString(), returnId = world.newId()),
                                SyncWorld.Call(mapOf("id" to phase.id)),
                            )
                        }
                    }
                }
            } catch (e: ApiException) {
                // There is nothing to switch off, or no intake to change in that time.
                if (e.code != ErrorCodes.VALIDATION) throw e
            }
        }
        return true
    }

    /** Someone starts a trial, plans one anew, leaves out a day of it or ends it; or reacts badly to a food that is tried or planned. */
    private fun tryOut(side: SyncWorld.Side, rows: List<Pair<TableSpec, String>>): Boolean {
        val (medications, foods) = listOf(Tables.medicationDefs, Tables.foodItems).map { spec -> rows.filter { it.first === spec }.map { it.second } }
        val kinds = listOf("DOSE", "OMIT", "MEDICATION").filter { medications.isNotEmpty() } + listOf("FOOD", "FOOD").filter { foods.isNotEmpty() }
        if (kinds.isEmpty()) return false
        val tried = side.all(TRIALS).filterValues { !it.deleted && (it.fields["medicationDefId"] ?: it.fields["foodItemId"]) != null }.toList()
        val suspects = tried.mapNotNull { it.second.fields["foodItemId"] as String? }.filter { side.isLive(Tables.foodItems, it) }
        if (suspects.isNotEmpty() && chance(0.3)) {
            val table = SyncWorld.table(Tables.episodes)
            val id = side.create(Tables.episodes, "startTime" to world.now - random.nextInt(3) * 86_400_000L, "grade" to 3 + random.nextInt(2), "suspectedFoodIds" to listOf(pick(suspects)))
            val fields = side.content(Tables.episodes, id)!!.fields
            ledger.wrote(table, id, null, fields, table.groups.keys)
            log += "$side creates ${table.name}/$id $fields"
            return true
        }
        val n = ++version
        fun from(day: String?, days: Int) = LocalDate.parse(day ?: world.today).plusDays(days.toLong()).toString()
        planned(side) {
            try {
                if (tried.isNotEmpty() && chance(0.6)) {
                    val (id, trial) = pick(tried)
                    val start = trial.fields["startDate"] as String
                    val rev = side.stored(Tables.trials, id)!!.rev
                    when (random.nextInt(5)) {
                        0, 1 -> side.call(Endpoints.setTrialDay, TrialDayInput(done = chance(0.3), baseRev = rev), SyncWorld.Call(mapOf("id" to id, "date" to from(start, random.nextInt(2)))))
                        2, 3 -> side.call(Endpoints.endTrial, TrialEndInput(from(start, random.nextInt(4)), rev), SyncWorld.Call(mapOf("id" to id)))
                        // Planned anew, also one that was held back.
                        else -> (1 + random.nextInt(3)).let { first ->
                            side.edit(Tables.trials, id, "startDate" to from(null, first), "endDate" to from(null, first + random.nextInt(3)), "start" to doctorKnows(chance(0.7)))
                        }
                    }
                } else {
                    val kind = pick(kinds)
                    val first = random.nextInt(4)
                    val last = first + random.nextInt(5)
                    side.call(
                        Endpoints.trials.create,
                        TrialInput(
                            kind, foodItemId = if (kind == "FOOD") pick(foods) else null, medicationDefId = if (kind == "FOOD") null else pick(medications),
                            dose = n.toDouble().takeIf { kind == "DOSE" || kind == "MEDICATION" }, times = listOf("22:00").takeIf { kind == "MEDICATION" },
                            startDate = from(null, first), endDate = from(null, last), id = world.newId(), start = TrialStartInput(safetyConfirmed = chance(0.5)),
                        ),
                    )
                }
            } catch (e: ApiException) {
                // It does not go with the plan, another trial has these days, this one does not last that long, or a doctor has to know first.
                if (e.code !in setOf(ErrorCodes.TRIAL_PLAN, ErrorCodes.TRIAL_OVERLAP, ErrorCodes.VALIDATION, ErrorCodes.SAFETY_CONFIRMATION_REQUIRED)) throw e
            }
        }
        return true
    }

    /** Someone enters a usual meal: for the same day it is the same entry, whoever makes it. */
    private fun enter(side: SyncWorld.Side): Boolean {
        val usual = side.all(SyncWorld.table(Tables.usualMeals)).filterValues { !it.deleted }.keys.toList()
        if (usual.isEmpty()) return false
        val id = pick(usual)
        val date = "2026-11-${20 + random.nextInt(2)}"
        val entry = Ids.usualMealEntryId(id, date)
        if (side.stored(Tables.mealEntries, entry) != null) return false
        side.enter(id, date, if (chance(0.5)) 1_795_000_000_000L + ++version * 60_000L else null)
        val table = SyncWorld.table(Tables.mealEntries)
        val fields = side.content(Tables.mealEntries, entry)!!.fields
        ledger.wrote(table, entry, null, fields, table.groups.keys)
        log += "$side enters the usual meal $id: ${table.name}/$entry $fields"
        return true
    }

    /** Does something on [side] that may change several phases, notes about intakes and a trial, all of which the person sees there. */
    private fun planned(side: SyncWorld.Side, action: () -> Unit) {
        val before = listOf(PHASES, INTAKES, TRIALS).associateWith { side.all(it) }
        action()
        for ((table, rows) in before) for ((id, now) in side.all(table)) {
            val old = rows[id]
            if (old?.deleted == now.deleted && old.sameFields(now)) continue
            log += "$side: ${table.name}/$id is now ${if (now.deleted) "deleted" else now.fields}"
            if (now.deleted) {
                ledger.deleted(table, id, old!!.fields, table.groups.keys)
                if (table === INTAKES && isGone(side, now)) dropQuestion(side, id)
                continue
            }
            val changed = if (old == null || old.deleted) table.groups.keys else table.groups.filterValues { fields -> fields.any { !Values.same(old.fields[it], now.fields[it]) } }.keys
            if (old != null) ledger.discarded(table, old.fields, changed)
            ledger.wrote(table, id, old?.fields, now.fields, changed)
        }
    }

    /** Opens a form now and saves it some steps later, when the row may have changed. */
    private fun useForm(phone: SyncWorld.Phone, rows: List<Pair<TableSpec, String>>) {
        val form = forms[phone.number - 1]
        forms[phone.number - 1] = if (form == null && rows.isNotEmpty()) pick(rows.takeLast(6)).let { (spec, id) -> phone.open(spec, id) } else null
        if (form != null) finish(phone, form, rows)
    }

    private fun finish(side: SyncWorld.Side, form: SyncWorld.Form, rows: List<Pair<TableSpec, String>>) {
        if (chance(0.2) && SyncWorld.table(form.spec).crud != null && form.id !in seeds) delete(side, form) else change(side, form, rows)
    }

    private fun create(side: SyncWorld.Side, rows: List<Pair<TableSpec, String>>) {
        val spec = pick(kinds)
        val table = SyncWorld.table(spec)
        val fields = HashMap<String, Any?>()
        val id = when (spec) {
            Tables.profile -> Ids.PROFILE_ID
            Tables.dailyLogs -> "2026-11-${20 + random.nextInt(3)}".let { fields["date"] = it; Ids.dailyLogId(it) }
            else -> null
        }
        if (id != null && side.stored(spec, id)?.deleted == false) return
        for (group in table.groups.keys) {
            val required = group in REQUIRED[spec].orEmpty()
            if (required || chance(0.3)) fields += value(table, group, rows) ?: if (required) return else continue
        }
        if (fields.keys == setOf("date")) return
        // How much and when is said of a food only.
        if (spec === Tables.trials && fields["kind"] != "FOOD") fields -= setOf("amount", "time")
        // Something is noted about this intake already: the person sees that and would change it.
        if (table.idFor(fields)?.let { side.isLive(spec, it) } == true) return
        val created = try {
            side.create(spec, *fields.toList().toTypedArray())
        } catch (e: ApiException) {
            // These days are planned already.
            if (e.code == ErrorCodes.SCHEDULE_OVERLAP) return
            throw e
        }
        ledger.wrote(table, created, null, side.content(spec, created)!!.fields, table.groups.keys)
        // A note about the same intake as one that went with its phase.
        ledger.kept(table, created)
        log += "$side creates ${table.name}/$created $fields"
    }

    private fun change(side: SyncWorld.Side, form: SyncWorld.Form, rows: List<Pair<TableSpec, String>>) {
        val table = SyncWorld.table(form.spec)
        val fixed = when (form.spec) {
            Tables.dailyLogs -> setOf("date")
            Tables.intakeExceptions -> setOf("medicationDefId", "date", "time")
            Tables.trials -> setOf("kind")
            else -> setOf("seedKey")
        }
        val group = pick(table.groups.keys.filter { it !in fixed })
        val before = side.content(form.spec, form.id)!!
        // Now and then the person takes a change back, which the server may or may not have by then.
        val last = (side as? SyncWorld.Phone)?.known(form.spec, form.id)?.fields?.takeIf { chance(0.2) }
        val changes = last?.filterKeys { it in table.groups.getValue(group) } ?: value(table, group, rows) ?: return
        try {
            side.save(form, *changes.toList().toTypedArray())
        } catch (e: ApiException) {
            // The person deleted the row on this phone, or an entry named in the form is gone by now: the app says so.
            if (e.code == ErrorCodes.DELETED || e.code == ErrorCodes.VALIDATION) return
            // Phases depend on each other, so an old form is never merged; and a note may be gone with its phase.
            if (e.code == ErrorCodes.SCHEDULE_OVERLAP || e.code == ErrorCodes.STALE && (form.spec === Tables.medicationSchedules || form.spec === Tables.intakeExceptions)) return
            // Another trial has the days it would get, it does not go with the plan then, or a doctor has to know first.
            if (e.code in setOf(ErrorCodes.TRIAL_OVERLAP, ErrorCodes.TRIAL_PLAN, ErrorCodes.SAFETY_CONFIRMATION_REQUIRED)) return
            throw e
        }
        val after = side.content(form.spec, form.id)!!
        log += "$side changes ${table.name}/${form.id} $changes, seen as rev ${form.rev}"
        // Another form on this phone is no other side: the same person edited the row twice.
        val unseen = (side as? SyncWorld.Phone)?.let { unseen(it, table, form, before) }.orEmpty()
        if (group !in unseen) ledger.discarded(table, before.fields, setOf(group))
        ledger.wrote(table, form.id, form.fields, after.fields, setOf(group))
        if (side is SyncWorld.Phone) saved(side, table, form, before, after, group, unseen)
    }

    private fun delete(side: SyncWorld.Side, form: SyncWorld.Form) {
        val table = SyncWorld.table(form.spec)
        val before = side.content(form.spec, form.id)!!
        try {
            // What was noted about the intakes of a phase goes with it.
            planned(side) { side.delete(form) }
        } catch (e: ApiException) {
            if (e.code == ErrorCodes.IN_USE) return
            throw e
        }
        if (before.deleted) return
        log += "$side deletes ${table.name}/${form.id}, seen as rev ${form.rev}"
        val unseen = (side as? SyncWorld.Phone)?.let { unseen(it, table, form, before) }.orEmpty()
        ledger.deleted(table, form.id, before.fields, table.groups.keys - unseen)
        if (unseen.any { it !in table.sets }) {
            check((side as SyncWorld.Phone).questionAbout(table, form.id) != null) { "$side: ${table.name}/${form.id} was changed by the server before it was deleted here: that has to be asked" }
        }
    }

    /** The groups the server changed on [phone] while the person had the form open. */
    private fun unseen(phone: SyncWorld.Phone, table: SyncTable, form: SyncWorld.Form, now: SyncContent): Set<String> {
        val server = phone.known(table.spec, form.id)?.takeUnless { it.deleted } ?: return emptySet()
        return table.groups.filterValues { fields ->
            fields.any { !Values.same(now.fields[it], form.fields[it]) } && fields.all { Values.same(now.fields[it], server.fields[it]) }
        }.keys
    }

    private fun saved(phone: SyncWorld.Phone, table: SyncTable, form: SyncWorld.Form, before: SyncContent, after: SyncContent, group: String, unseen: Set<String>) {
        val issue = phone.questionAbout(table, form.id)
        val where = "$phone: ${table.name}/${form.id}"
        if (before.deleted && !after.deleted) check(issue?.question == SyncQuestion.DELETED_ON_SERVER) { "$where was deleted by the server while it was edited: that has to be asked" }
        val differs = table.groups.getValue(group).any { !Values.same(after.fields[it], before.fields[it]) }
        if (group in unseen && group !in table.sets && differs && !after.deleted) {
            check(group in issue?.fields.orEmpty()) { "$where.$group was changed by the server while it was edited: that has to be asked" }
        }
    }

    private fun SyncWorld.Phone.questionAbout(table: SyncTable, id: String): SyncIssue? = sync.issues().find { it.table === table && it.id == id }

    /** New values for a [group] of fields: mostly one that nobody ever used, or one of a few, or none at all. */
    private fun value(table: SyncTable, group: String, rows: List<Pair<TableSpec, String>>): Row? {
        val n = ++version
        fun link(spec: TableSpec, optional: Boolean = false): String? {
            val ids = rows.filter { it.first === spec }.map { it.second }
            return if (ids.isEmpty() || optional && chance(0.3)) null else pick(ids)
        }
        fun links(spec: TableSpec) = rows.filter { it.first === spec && chance(0.4) }.map { it.second }.take(3)
        val time = 1_795_000_000_000L + n * 60_000L
        return when (group) {
            "name" -> mapOf("name" to if (history.sameNames && table.hasNames) pick(listOf("Reis", "reis ", "Milch", "Apfel")) else "Name $n")
            "comment", "notes", "anesthesiaNotes" -> mapOf(group to "Text $n")
            "timestamp" -> when (table.spec) {
                Tables.drinkEntries -> mapOf("timestamp" to time, "isNight" to chance(0.3))
                Tables.symptomEntries -> mapOf("timestamp" to time, "timeApprox" to chance(0.3))
                else -> mapOf("timestamp" to time)
            }
            "wakeTime" -> mapOf("wakeTime" to time)
            "startTime" -> mapOf("startTime" to time, "endTime" to (time + 60_000).takeIf { chance(0.5) })
            "volumeMl" -> if (table.spec === Tables.containers) mapOf("volumeMl" to pick(listOf(200, 250))) else mapOf("volumeMl" to 1 + n, "containerId" to link(Tables.containers, optional = true))
            "medicationDefId" -> mapOf("medicationDefId" to (link(Tables.medicationDefs) ?: return null)) +
                if (table.spec === Tables.medicationEntries) mapOf("dose" to n.toDouble()) else emptyMap()
            "startDate" -> LocalDate.parse("2026-11-10").plusDays(random.nextInt(25).toLong()).let { start ->
                if (table === TRIALS) mapOf("startDate" to start.toString(), "endDate" to start.plusDays(random.nextInt(6).toLong()).toString(), "beginsAt" to null, "endsAt" to null) else mapOf(
                    "startDate" to start.toString(), "endDate" to start.plusDays(random.nextInt(6).toLong()).toString().takeIf { chance(0.8) },
                    "countsFrom" to time, "countsUntil" to 0L, "paused" to false,
                )
            }
            "dose" -> mapOf("dose" to n.toDouble(), "times" to JsonArray(pick(listOf("08:00 22:00", "22:00", "06:00")).split(" ").map(::JsonPrimitive)), "everyDays" to 1 + random.nextInt(2))
            "rampUpDays" -> mapOf(group to pick(listOf(null, 7, 14)))
            "date" -> if (table === INTAKES) mapOf("date" to "2026-11-${12 + random.nextInt(3)}") else null // The day of a check-in is chosen before.
            "time" -> mapOf("time" to pick(if (table === INTAKES) listOf("08:00", "22:00") else listOf("07:30", "08:00", "18:30")))
            "taken" -> if (chance(0.3)) mapOf("taken" to false, "dose" to null) else mapOf("taken" to true, "dose" to n.toDouble())
            "tagId" -> mapOf("tagId" to (link(Tables.tags) ?: return null))
            "symptomDefId" -> mapOf("symptomDefId" to (link(Tables.symptomDefs) ?: return null), "severity" to 1 + random.nextInt(3), "durationMin" to n)
            "episodeId" -> mapOf("episodeId" to link(Tables.episodes, optional = true))
            "foodIds", "suspectedFoodIds" -> mapOf(group to links(Tables.foodItems))
            "suspectedTagIds" -> mapOf(group to links(Tables.tags))
            "category" -> if (table.spec === Tables.tags) {
                mapOf("category" to pick(listOf("TRIGGER", "SYMPTOM")), "symptomDefId" to link(Tables.symptomDefs, optional = true))
            } else {
                mapOf("category" to pick(listOf("OTHER", "FISH", "DAIRY")))
            }
            "unit" -> mapOf("unit" to pick(listOf("mg", "ml")), "defaultDose" to n.toDouble())
            "brand" -> mapOf("brand" to pick(listOf(null, "Marke A", "Marke B")), "excipients" to "Text $n")
            "heartRate" -> mapOf("heartRate" to 40 + n % 200, "systolic" to 100 + n % 100, "diastolic" to 60, "spo2" to null, "position" to pick(listOf("SITTING", "SUPINE")))
            "emergencyPlan" -> mapOf("emergencyPlan" to "Text $n", "emergencyPlanAuthor" to pick(listOf(null, "Praxis")), "emergencyPlanDate" to null)
            "weightMorningKg", "weightEveningKg" -> mapOf(group to 50 + n / 100.0)
            "sleepStartTime", "firstDrinkTime" -> mapOf(group to time)
            "energyLevel" -> mapOf(group to pick(listOf(null, -1, 0, 1)))
            "urinVolumeMl" -> mapOf(group to pick(listOf(null, 500, 1000)))
            "urinSG" -> mapOf(group to pick(listOf(null, 1.01, 1.02)))
            "symptomFree" -> mapOf(group to pick(listOf(null, true, false)))
            "thirst", "nightRating", "complaints" -> mapOf(group to pick(listOf(null, -1, 0, 1)))
            "size" -> mapOf(group to pick(listOf("SMALL", "LARGE")))
            "preparation" -> mapOf(group to pick(listOf(null, "FRESH", "LEFTOVER")))
            "grade" -> mapOf(group to 1 + random.nextInt(3))
            "drinkVolumeMl" -> mapOf(group to pick(listOf(null, 100, 200)))
            "histamineLevel" -> mapOf(group to pick(listOf(null, 1, 2)))
            "tolerance" -> mapOf(group to pick(listOf("UNKNOWN", "SAFE", "AVOID")))
            "kind" -> if (table === TRIALS) {
                val nothing = mapOf("foodItemId" to null, "medicationDefId" to null, "title" to null, "dose" to null)
                nothing + when (random.nextInt(3)) {
                    0 -> mapOf("kind" to "FOOD", "foodItemId" to (link(Tables.foodItems) ?: return null))
                    1 -> mapOf("kind" to "OMIT", "medicationDefId" to (link(Tables.medicationDefs) ?: return null))
                    else -> mapOf("kind" to "HABIT", "title" to "Versuch $n")
                }
            } else {
                mapOf(group to pick(listOf(null, "H1", "H2")))
            }
            "amount" -> mapOf("amount" to "Menge $n", "time" to pick(listOf(null, "08:00")))
            "skippedDates" -> mapOf(group to listOf("2026-11-12", "2026-11-13", "2026-11-14").filter { chance(0.4) })
            "verdict" -> mapOf(group to pick(listOf(null, "UNCLEAR")))
            "organSystem" -> mapOf(group to pick(listOf("SKIN", "GI")))
            "color" -> mapOf(group to pick(listOf(null, "#ff0000", "#00ff00")))
            "sortOrder" -> mapOf(group to random.nextInt(3))
            "bloodType" -> mapOf(group to pick(listOf(null, "0+", "A+")))
            "birthDate" -> mapOf(group to pick(listOf(null, "1990-05-01")))
            "isProteinRich", "isHistamineRich", "isLiberator", "isDaoBlocker", "isActive", "asNeeded" -> mapOf(group to chance(0.5))
            else -> null // The lists of the profile are single fields like any other.
        }
    }

    /** Someone answers an open question on [phone], one way or the other. */
    private fun answer(phone: SyncWorld.Phone, issue: SyncIssue) {
        val table = issue.table
        if (issue.question == SyncQuestion.REJECTED && table === PHASES) {
            // The other side has planned the same days. One of the two plans has to go: here it is the phone's.
            check(issue.code == ErrorCodes.SCHEDULE_OVERLAP) { "$phone: ${table.name}/${issue.id} was refused: ${issue.code} ${issue.message}" }
            log += "$phone gives up ${table.name}/${issue.id}"
            planned(phone) { phone.delete(table.spec, issue.id) }
            questions++
            return
        }
        val answer = when (issue.question) {
            SyncQuestion.DELETED_ON_SERVER, SyncQuestion.DELETED_ON_PHONE -> if (chance(0.5)) SyncAnswer.Keep else SyncAnswer.Delete
            SyncQuestion.IN_USE -> if (chance(0.5)) SyncAnswer.Keep else SyncAnswer.Archive
            SyncQuestion.REJECTED -> SyncAnswer.SendAgain
            null -> SyncAnswer.Fields(issue.fields.associateWith { if (chance(0.5)) SyncSide.PHONE else SyncSide.SERVER })
        }
        val notes = phone.all(INTAKES)
        phone.sync.answer(table.name, issue.id, answer)
        // Who decides against a medication decides against what was noted about it, too.
        goneWithMedication(phone, notes)
        log += "$phone answers ${table.name}/${issue.id} ${issue.question} ${issue.fields}: $answer"
        questions++
        val after = phone.content(table.spec, issue.id)!!
        fun ensure(right: Boolean, message: () -> String) = check(right) { "$phone: ${table.name}/${issue.id} after $answer: ${message()}" }
        when (answer) {
            SyncAnswer.Delete -> {
                ledger.discarded(table, issue.phone.fields, table.groups.keys)
                ledger.discarded(table, issue.server!!.fields, table.groups.keys)
                // An entry used on the phone since the question came up stays, archived.
                ensure(after.deleted || after.fields["isActive"] == false) { "still there" }
            }
            is SyncAnswer.Fields -> for ((group, side) in answer.choices) {
                val (kept, dropped) = if (side == SyncSide.PHONE) issue.phone to issue.server!! else issue.server!! to issue.phone
                ledger.discarded(table, dropped.fields, setOf(group))
                ledger.wrote(table, issue.id, null, kept.fields, setOf(group))
                for (field in table.groups.getValue(group)) ensure(Values.same(after.fields[field], kept.fields[field]) || field == "episodeId") { "$field is ${after.fields[field]}" }
            }
            SyncAnswer.Keep, SyncAnswer.Archive -> {
                ledger.kept(table, issue.id)
                ensure(!after.deleted) { "gone" }
            }
            SyncAnswer.SendAgain -> Unit
        }
    }

    // ---- Connections ---------------------------------------------------------------------

    /** Changes that left a phone and reach the server only later; the phone never hears what became of them. */
    private val late = ArrayList<Pair<Int, SyncPushInput>>()

    private fun deliverLate() {
        if (late.isEmpty()) return
        val (number, input) = late.removeAt(0)
        for (item in input.items) log += "late from phone $number: $item"
        val notes = world.server.all(INTAKES)
        try {
            watches[number - 1].arrived(world.server.push(number, input).also { goneWithMedication(world.server, notes) })
        } catch (e: ApiException) {
            if (e.code != ErrorCodes.EPOCH_CHANGED) throw e
        }
    }

    /** What was noted about the intakes of a medication goes with it, also where the one who deleted it did not know the note. */
    private fun goneWithMedication(side: SyncWorld.Side, before: Map<String, SyncContent>) {
        for ((id, now) in side.all(INTAKES)) {
            val old = before[id] ?: continue
            if (!now.deleted || old.deleted || !isGone(side, now)) continue
            ledger.deleted(INTAKES, id, old.fields, INTAKES.groups.keys)
            dropQuestion(side, id)
        }
    }

    /** Whether the medication that [note] is about is gone on [side]. */
    private fun isGone(side: SyncWorld.Side, note: SyncContent) = !side.isLive(Tables.medicationDefs, note.fields["medicationDefId"] as String)

    /** An open question about a note goes with its medication, too, and with that what the server said. */
    private fun dropQuestion(side: SyncWorld.Side, note: String) {
        (side as? SyncWorld.Phone)?.known(Tables.intakeExceptions, note)?.let { ledger.discarded(INTAKES, it.fields, INTAKES.groups.keys) }
    }

    private inner class Connection(private val phone: SyncWorld.Phone) : Net(pick(listOf(1, 3, 500))) {
        private val watch = watches[phone.number - 1]
        private var notes = emptyMap<String, SyncContent>()

        override fun loading() {
            watch.check()
            if (chance(loss / 3)) deliverLate()
            if (chance(loss / 2)) throw Lost()
        }

        override fun loaded(page: SyncPageDto) {
            if (chance(loss / 4)) throw Lost()
            // Life goes on while the answer is under way.
            if (loss > 0 && chance(0.1)) act(phone)
            for (row in page.rows) log += "$phone gets ${row.table}/${row.id} rev ${row.rev}${if (row.deleted) " deleted" else ""} ${row.data}"
            watch.before(page.rows)
        }

        override fun sending(input: SyncPushInput) {
            watch.check()
            watch.sending(input)
            for (item in input.items) log += "$phone sends $item"
            if (chance(loss)) {
                for (item in input.items) log += "lost on the way: ${item.id}"
                if (chance(0.4)) late += phone.number to input
                throw Lost()
            }
            if (chance(loss / 3)) deliverLate()
            notes = world.server.all(INTAKES)
        }

        override fun answering(answer: SyncPushResultDto) {
            goneWithMedication(world.server, notes)
            watch.arrived(answer)
            if (loss > 0 && chance(0.3)) act(if (chance(0.7)) phone else world.server)
            watch.before(emptyList())
            val lost = chance(loss)
            for (result in answer.results) log += "$phone ${if (lost) "never hears" else "hears"} $result"
            if (lost) throw Lost()
            watch.before(answer.results.mapNotNull { it.row })
        }
    }

    private fun sync(phone: SyncWorld.Phone) {
        val watch = watches[phone.number - 1]
        watch.before(emptyList())
        try {
            phone.sync(Connection(phone))
        } catch (e: ApiException) {
            if (e.code != ErrorCodes.EPOCH_CHANGED) throw e
            log += "* $phone starts over"
            phone.sync.startOver()
            watch.startedOver()
            return
        }
        watch.check()
    }

    // ---- The history ---------------------------------------------------------------------

    fun play() {
        if (history.ownData) repeat(10) { for (side in listOf(world.server) + world.phones) act(side) }
        var backup: Dump? = null
        for (step in 0 until history.steps) {
            if (history.restore && step == history.steps / 3) backup = world.server.db.dump()
            if (history.restore && step == history.steps * 2 / 3) restore(backup!!)
            val dice = random.nextDouble()
            when {
                dice < 0.35 -> act(world.server)
                dice < 0.75 -> act(pick(world.phones))
                dice < 0.93 -> sync(pick(world.phones))
                else -> pick(world.phones).let { phone -> phone.sync.issues().takeIf { it.isNotEmpty() }?.let { answer(phone, pick(it)) } }
            }
        }
        settle()
    }

    private fun restore(backup: Dump) {
        // What only the server knew is gone for good; what a phone still has can come back.
        for (table in SyncTables.all) {
            for ((id, content) in world.server.all(table)) {
                ledger.discarded(table, content.fields, table.groups.keys)
                if (content.deleted) ledger.kept(table, id)
            }
        }
        late.clear()
        log += "* the server restores its backup"
        world.server.restore(backup)
    }

    /** The connection is fine from now on, and everything gets answered. */
    private fun settle() {
        loss = 0.0
        while (late.isNotEmpty()) deliverLate()
        for (round in 0 until 60) {
            var open = false
            for (phone in world.phones) {
                sync(phone)
                for (issue in phone.sync.issues()) {
                    // One answer may settle another question.
                    val current = phone.questionAbout(issue.table, issue.id) ?: continue
                    answer(phone, current)
                    open = true
                }
            }
            if (!open && round > 1 && world.phones.all { it.sync.pending().count == 0 && world.differences(it).isEmpty() }) break
        }
        world.assertInStep()
        for (side in listOf(world.server) + world.phones) for ((id, trial) in side.all(TRIALS)) {
            check(trial.deleted || trial.fields["held"] == true || !side.isAhead(id) || !side.mustWait(id)) { "$side: trials/$id would begin by itself although something severe happened" }
        }
        val dangling = SyncTables.all.filter { it.spec !== Tables.profile }.flatMap { table ->
            world.server.all(table).filterValues { !it.deleted }.flatMap { (id, content) ->
                table.links(content.fields).filter { (target, linked) -> !world.server.isLive(Tables.byName(target)!!, linked) }.map { "${table.name}/$id -> ${it.first}/${it.second}" }
            }
        }
        check(dangling.isEmpty()) { "live rows link to deleted ones: $dangling" }
        ledger.check()
        if (history.loss == 0.0) check(needless.isEmpty()) { "questions that nobody needed, although no message was lost: $needless" }
    }

    // ---- What a phone may make of each message -------------------------------------------

    /**
     * Follows one phone and knows the last state of each row that it and the server really had in common. For every
     * message it checks what became of each row: what only one side changed since must be there, what both changed
     * must be asked, and no other row changes.
     */
    private inner class Watch(private val phone: SyncWorld.Phone) {
        private val common = HashMap<Key, SyncContent>()

        /** Rows that had a common state until the server's data was replaced: any difference may be asked. */
        private val strangers = HashSet<Key>()
        private val sent = HashMap<Key, SyncContent>()

        private var message: Map<Key, SyncContent> = emptyMap()
        private var here: Map<Key, SyncContent> = emptyMap()
        private var open: Map<Key, SyncIssue> = emptyMap()

        private fun rows(): Map<Key, SyncContent> = SyncTables.all.flatMap { table -> phone.all(table).map { (table.name to it.key) to it.value } }.toMap()

        private fun questions(): Map<Key, SyncIssue> = phone.sync.issues().associateBy { it.table.name to it.id }

        private fun content(row: SyncRowDto): SyncContent = SyncTables.byName(row.table)!!.content(row)

        /** The phone is about to take a message with these rows. What it knows already must not change anything. */
        fun before(rows: List<SyncRowDto>) {
            message = rows.filter { it.rev > phone.knownRev(it.table, it.id) }.associate { (it.table to it.id) to content(it) }
            open = questions()
            here = rows()
        }

        fun sending(input: SyncPushInput) {
            for (item in input.items) {
                val key = item.table to item.id
                check(open[key] == null || open[key]?.question == SyncQuestion.REJECTED) { "$phone: $key was sent although it waits for an answer" }
                sent[key] = here.getValue(key)
            }
        }

        /** The server has worked on changes of this phone. What it took is common now, whether or not the phone hears of it. */
        fun arrived(answer: SyncPushResultDto) {
            for (result in answer.results) {
                if (result.status != SyncResultDto.OK) continue
                val row = result.row ?: continue
                common[row.table to row.id] = content(row)
                strangers -= row.table to row.id
            }
        }

        fun startedOver() {
            strangers += common.keys
            common.clear()
            sent.clear()
        }

        /** The phone has taken the message, if there was one: compares every row with the state before. */
        fun check() {
            val now = rows()
            val asked = questions()
            // Also what has only just arrived.
            for (rows in listOf(here, message)) goneWithMedication(phone, rows.filterKeys { it.first == INTAKES.name }.mapKeys { it.key.second })
            val used = now.filter { (key, content) -> !content.deleted && key.first != "profile" && key.first != INTAKES.name }
                .flatMap { (key, content) -> SyncTables.byName(key.first)!!.links(content.fields) }.toSet()
            if (history.sameNames) {
                ledger.join(here, now, message.keys + common.keys)
            } else {
                for ((key, after) in now) {
                    val row = Look(key, here[key], message[key], common[key], after, asked[key], key in used && Tables.byName(key.first)!!.isCatalog) { target -> now[target]?.deleted == true && target !in asked }
                    if (row.server == null) row.unrelated() else row.taken()
                }
            }
            for ((key, server) in message) {
                common[key] = server
                strangers -= key
            }
            message = emptyMap()
            here = now
            open = asked
        }

        /** One row before and after the phone took the version [server]. */
        private inner class Look(
            val key: Key, val before: SyncContent?, val server: SyncContent?, val past: SyncContent?, val after: SyncContent, val issue: SyncIssue?, val used: Boolean,
            /** Whether a row is deleted for good, not just until the person decides. */
            val isGone: (Key) -> Boolean,
        ) {
            val table = SyncTables.byName(key.first)!!

            fun fail(message: String): Nothing = error(
                "$phone: ${key.first}/${key.second} $message\n  before ${text(before)}\n  server ${text(server)}\n  common ${text(past)}\n  after  ${text(after)}\n" +
                    "  asked  ${issue?.question} ${issue?.fields.orEmpty()}, before ${open[key]?.question} ${open[key]?.fields.orEmpty()}",
            )

            private fun needless(what: String) {
                needless += "${key.first}/${key.second} $what"
            }

            fun text(content: SyncContent?): String? = content?.let { row ->
                (if (row.deleted) "deleted " else "") + row.fields.filterValues { it != null && it != false && it.toString() != "[]" }
            }

            fun same(fields: List<String>, a: SyncContent, b: SyncContent) = fields.all { Values.same(a.fields[it], b.fields[it]) }

            /** Whether a link is gone with the row it pointed to. */
            fun unlinked(fields: List<String>): Boolean = !after.deleted && table.spec.fks.any { fk ->
                fk.column in fields && after.fields[fk.column] == null && listOfNotNull(before, server).any { row -> row.fields[fk.column]?.let { isGone(fk.refTable to it.toString()) } == true }
            }

            /** A trial that the phone holds back by itself, because of something it has only just heard of. */
            fun heldBack(fields: List<String>): Boolean = fields == listOf("held") && after.fields["held"] == true && phone.mustWait(key.second)

            /** What says something about other fields and is never asked about. */
            fun attached(from: SyncContent): Boolean = table.attached.all { same(it.fields, after, from) || heldBack(it.fields) }

            /** Whether [now] says the same as [then], apart from what is never asked about. */
            fun alike(now: SyncContent, then: SyncContent) = now.sameAs(then, table.attachedFields)

            /** Whether it is a note about an intake of a medication that is gone. */
            private val pointless = table === INTAKES && isGone("medication_defs" to after.fields["medicationDefId"].toString())

            /** A row the message did not have. */
            fun unrelated() {
                if (pointless && after.deleted) return
                if (before == null) fail("came from nowhere")
                if (before.deleted && !after.deleted && used && after.fields["isActive"] == false) return
                if (before.deleted != after.deleted) fail(if (after.deleted) "is gone" else "came back")
                for ((group, fields) in table.groups) {
                    if (!same(fields, before, after) && !unlinked(fields) && !(group == "isActive" && used)) fail("$group changed without a reason")
                }
                if (!attached(before)) fail("${table.attachedFields} changed without a reason")
                val question = open[key]
                // The reaction it was about is gone, or the entry is archived because it is used here.
                val answered = question?.question == null && question?.fields.orEmpty().all { unlinked(table.groups.getValue(it)) } || used && after.fields["isActive"] == false
                if (question != null && issue == null && !after.deleted && !answered) fail("lost its question")
            }

            fun taken() {
                val server = server!!
                if (pointless && after.deleted) return
                val archived = used && !after.deleted && after.fields["isActive"] == false
                if (before == null) {
                    val right = table.groups.values.all { fields -> same(fields, after, server) || unlinked(fields) } && attached(server)
                    return if (right && after.deleted == server.deleted || server.deleted && archived) Unit else fail("is not what the server sent")
                }
                val loading = phone.isLoading()
                val changedHere = past == null || !alike(before, past)
                val changedThere = past == null || !alike(server, past)
                // Deleted on both sides before: somebody brought the row back, and the phone simply gets it – unless it does
                // not know yet that its own deletion had arrived. Then it asks, also if the row is in use again.
                if (before.deleted && past?.deleted == true && !server.deleted) {
                    if (!after.deleted && table.groups.values.all { fields -> same(fields, after, server) || unlinked(fields) } && attached(server)) return
                    if (issue?.question != SyncQuestion.DELETED_ON_PHONE && issue?.question != SyncQuestion.IN_USE) fail("is not what the server sent")
                    needless("back after both had deleted it")
                    return
                }
                when {
                    before.deleted && server.deleted -> if (!after.deleted && !archived) fail("came back")
                    server.deleted -> when {
                        archived -> Unit
                        used && !loading -> fail("is used here and should be archived")
                        // The same entry, made here without knowing of the one there, is news all the same.
                        !changedHere || before.sameFields(server, table.attachedFields) && (past != null || key in strangers || key in sent) -> when {
                            after.deleted -> Unit
                            issue?.question == SyncQuestion.DELETED_ON_SERVER -> needless("deleted there, nothing new here")
                            else -> fail("was deleted on the server")
                        }
                        after.deleted || issue?.question != SyncQuestion.DELETED_ON_SERVER -> fail("was deleted there and changed here: that has to be asked")
                    }
                    before.deleted -> when {
                        !after.deleted -> if (changedHere) fail("was deleted here")
                        used && !loading -> if (issue?.question != SyncQuestion.IN_USE) fail("is used: that has to be asked")
                        // Unless the server's row says exactly what the person deleted, or what this phone had sent before
                        // they changed and deleted it: they knew that much.
                        changedThere -> if (
                            issue?.question != SyncQuestion.DELETED_ON_PHONE && issue?.question != SyncQuestion.IN_USE &&
                            !before.sameFields(server, table.attachedFields) && sent[key]?.sameFields(server, table.attachedFields) != true
                        ) {
                            fail("was deleted here and changed there: that has to be asked")
                        }
                        issue?.question == SyncQuestion.DELETED_ON_PHONE && open[key] == null -> needless("deleted here, nothing new there")
                    }
                    after.deleted -> fail("is gone")
                }
                if (after.deleted) return
                for ((group, fields) in table.groups) if (group != "seedKey") group(group, fields, before, server, archived)
                for (attached in table.attached) if (!heldBack(attached.fields)) attached(attached, before, server)
            }

            /** What says something about other fields comes from the side whose word on those the phone has now. */
            private fun attached(attached: Attached, before: SyncContent, server: SyncContent) {
                fun means(other: SyncContent?) = other != null && attached.isAbout(after.fields, other.fields)
                fun says(other: SyncContent) = same(attached.fields, after, other)
                val united = SyncContent(attached.unite(before.fields, server.fields), false)
                val right = when (means(before) to means(server)) {
                    true to false -> says(before)
                    false to true -> says(server)
                    // Put together from both: what was said of the thing is still right.
                    false to false -> says(listOf(before, server).firstOrNull { attached.isAbout(after.fields, it.fields, thing = true) } ?: SyncContent(table.blank, false))
                    // Whoever has changed it since both last meant the same knows more. If a message got lost, the phone cannot always tell.
                    else -> when {
                        same(attached.fields, before, server) -> says(before)
                        past == null || !means(past) -> says(united)
                        same(attached.fields, before, past) -> says(server)
                        sent[key]?.let { same(attached.fields, before, it) } == true && says(server) -> true
                        same(attached.fields, server, past) -> says(before) || key in sent && says(united)
                        else -> says(united)
                    }
                }
                if (!right) fail("${attached.fields} is not what was said about ${attached.about}")
            }

            private fun group(group: String, fields: List<String>, before: SyncContent, server: SyncContent, archived: Boolean) {
                val wasOpen = group in open[key]?.fields.orEmpty()
                if (group in issue?.fields.orEmpty()) {
                    if (!same(fields, after, before) && !unlinked(fields)) fail("$group is asked and has to keep the phone's value")
                    val needed = wasOpen || key in strangers || past == null || !same(fields, before, past) && !same(fields, server, past)
                    if (!needed) needless("$group\n  before ${text(before)}\n  server ${text(server)}\n  common ${text(past)}")
                    return
                }
                val right = when {
                    group == "isActive" && archived -> true
                    unlinked(fields) -> true
                    same(fields, before, server) -> same(fields, after, server)
                    wasOpen -> false
                    // Both made the row on their own, a usual meal of the same day: what either of them lists was eaten.
                    past == null && group in table.sets && table.sharedId(key.second) && key !in strangers -> ids(server, group) + ids(before, group) == ids(after, group)
                    past == null -> blank(fields, before) && same(fields, after, server) || blank(fields, server) && same(fields, after, before)
                    group in table.sets -> ids(server, group) - (ids(past, group) - ids(before, group)) + (ids(before, group) - ids(past, group)) == ids(after, group)
                    same(fields, before, past) -> same(fields, after, server)
                    same(fields, server, past) -> same(fields, after, before)
                    // Somebody made the very change this phone had sent before: the person went on from there.
                    sent[key]?.let { same(fields, server, it) } == true -> same(fields, after, before)
                    else -> false
                }
                if (!right) fail("$group is wrong or should have been asked")
            }

            private fun blank(fields: List<String>, content: SyncContent) = fields.all { Values.same(content.fields[it], table.untouched(key.second)[it]) }

            private fun ids(content: SyncContent, group: String) = (content.fields[group] as List<*>).map { it.toString() }.toSet()
        }
    }

    // ---- Values nobody may lose ----------------------------------------------------------

    /**
     * Every value that was ever written, for the fields that never get the same value twice. A value may only vanish
     * when somebody who saw it replaced it, deleted the row or chose against it.
     */
    private inner class Ledger {
        private val written = HashMap<Triple<String, String, String>, MutableSet<Any>>()
        private val replaced = HashMap<Any, MutableSet<Any>>()
        private val fine = HashSet<Any>()
        private val deletions = LinkedHashSet<Key>()
        private val kept = HashSet<Key>()

        /** Entries of a phone that became one with an entry of the server, and what that may have been. */
        private val others = HashMap<Key, Set<String>>()
        val joined: Int get() = others.size

        private fun marker(table: SyncTable, group: String, fields: Row): Any? {
            if (group == "name" && !(history.sameNames && table.hasNames)) return fields["name"]
            return MARKERS[table.name to group]?.let { fields[it] }
        }

        /** Someone who saw [seen] wrote [now]. */
        fun wrote(table: SyncTable, id: String, seen: Row?, now: Row, groups: Collection<String>) {
            for (group in groups) {
                val value = marker(table, group, now) ?: continue
                val old = seen?.let { marker(table, group, it) }
                if (value == old) continue
                written.getOrPut(Triple(table.name, id, group)) { LinkedHashSet() } += value
                if (old != null) replaced.getOrPut(value) { HashSet() } += old
            }
        }

        /** Everything that led to [value]. */
        private fun past(value: Any?): Set<Any> {
            val out = HashSet<Any>()
            val todo = arrayListOf(value ?: return out)
            while (todo.isNotEmpty()) for (old in replaced[todo.removeAt(todo.size - 1)].orEmpty()) if (out.add(old)) todo += old
            return out
        }

        /** Someone saw these values and did not want them any more. */
        fun discarded(table: SyncTable, fields: Row, groups: Collection<String>) {
            for (group in groups) marker(table, group, fields)?.let { fine.addAll(past(it) + it) }
        }

        fun deleted(table: SyncTable, id: String, fields: Row, groups: Collection<String>) {
            discarded(table, fields, groups)
            deletions += table.name to id
        }

        fun kept(table: SyncTable, id: String) {
            kept += table.name to id
        }

        /** Entries only the phone had, deleted by the sync: they became one with an entry of the same name. */
        fun join(before: Map<Key, SyncContent>, now: Map<Key, SyncContent>, server: Set<Key>) {
            for ((key, mine) in before) {
                val table = SyncTables.byName(key.first)!!
                if (!table.hasNames || mine.deleted || key in server || now[key]?.deleted != true) continue
                val name = table.nameKey(mine.fields)
                others[key] = now.filter { (other, content) -> other.first == key.first && !content.deleted && table.nameKey(content.fields) == name }.map { it.key.second }.toSet()
                check(others.getValue(key).isNotEmpty()) { "$key is gone, and there is no other entry named $name" }
                // Notes about intakes have the medication in their id, so they move along.
                for ((note, content) in before) {
                    if (note.first != INTAKES.name || content.deleted || content.fields["medicationDefId"] != key.second || now[note]?.deleted != true) continue
                    others[note] = others.getValue(key).map { INTAKES.idFor(content.fields + ("medicationDefId" to it))!! }.toSet()
                }
            }
        }

        fun check() {
            val lost = ArrayList<String>()
            for ((place, values) in written) {
                val (name, id, group) = place
                val table = SyncTables.byName(name)!!
                val current = (setOf(id) + others[name to id].orEmpty()).mapNotNull { row ->
                    world.server.content(table.spec, row)?.takeUnless { it.deleted }?.let { marker(table, group, it.fields) }
                }
                val explained = current.toSet() + current.flatMap { past(it) }
                for (value in values) if (value !in explained && value !in fine) lost += "$name/$id $group: $value, now $current"
            }
            for (key in deletions - kept) {
                val table = SyncTables.byName(key.first)!!
                // A catalogue entry comes back archived when a phone used it meanwhile.
                val row = world.server.content(table.spec, key.second)
                if (row?.deleted == false && !table.spec.isCatalog) lost += "$key was deleted, but it is back"
            }
            check(lost.isEmpty()) { "vanished without anyone's decision:\n  ${lost.joinToString("\n  ")}" }
        }
    }

    private companion object {
        val UUID = Regex("[0-9a-f]{8}-[0-9a-f-]{27}")
        val MEDICATION = Regex("medicationDefId\\W+($UUID)")
        val EDITED = SyncTables.all.map { it.spec }
        val PHASES = SyncWorld.table(Tables.medicationSchedules)
        val INTAKES = SyncWorld.table(Tables.intakeExceptions)
        val TRIALS = SyncWorld.table(Tables.trials)

        /** Groups a new row cannot do without. */
        val REQUIRED = mapOf(
            Tables.containers to setOf("name"), Tables.foodItems to setOf("name"), Tables.symptomDefs to setOf("name"), Tables.tags to setOf("name"),
            Tables.medicationDefs to setOf("name"), Tables.dayTags to setOf("tagId"), Tables.medicationEntries to setOf("medicationDefId"),
            Tables.symptomEntries to setOf("symptomDefId"), Tables.medicationSchedules to setOf("medicationDefId", "startDate"),
            Tables.intakeExceptions to setOf("medicationDefId", "date", "time", "taken"), Tables.usualMeals to setOf("name", "time"),
            Tables.trials to setOf("kind", "startDate"),
        )

        /** By table and group the field whose values are never used twice. */
        val MARKERS: Map<Pair<String, String>, String> = buildMap {
            val unique = setOf(
                "comment", "notes", "anesthesiaNotes", "timestamp", "wakeTime", "startTime", "emergencyPlan", "weightMorningKg", "weightEveningKg",
                "sleepStartTime", "firstDrinkTime",
            )
            for (table in SyncTables.all) for (group in table.groups.keys) if (group in unique) put(table.name to group, group)
            put("medication_entries" to "medicationDefId", "dose")
            put("medication_schedules" to "startDate", "countsFrom")
            put("medication_schedules" to "dose", "dose")
            put("intake_exceptions" to "taken", "dose")
            put("trials" to "amount", "amount")
            put("symptom_entries" to "symptomDefId", "durationMin")
            put("medication_defs" to "unit", "defaultDose")
            put("medication_defs" to "brand", "excipients")
        }
    }
}
