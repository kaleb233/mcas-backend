package com.mcas.core.contract

import com.mcas.core.Ids
import com.mcas.core.analysis.Safety
import com.mcas.core.api.Body
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.McasJson
import com.mcas.core.api.SyncPageDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.SyncPushResultDto
import com.mcas.core.api.SyncRowDto
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.service.Challenges
import com.mcas.core.service.DayService
import com.mcas.core.service.EntryService
import com.mcas.core.service.EveningService
import com.mcas.core.service.FindingsService
import com.mcas.core.service.Operations
import com.mcas.core.service.Params
import com.mcas.core.service.ProfileService
import com.mcas.core.service.ScheduleService
import com.mcas.core.service.Trial
import com.mcas.core.service.TrialService
import com.mcas.core.service.Trials
import com.mcas.core.service.VitalService
import com.mcas.core.service.WriteContext
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Seeds
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Stored
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.core.store.string
import com.mcas.core.store.toMap
import com.mcas.core.sync.PhoneSync
import com.mcas.core.sync.SyncContent
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncService
import com.mcas.core.sync.SyncTable
import com.mcas.core.sync.SyncTables
import com.mcas.core.sync.run
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.fail
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal val SYNC_ZONE: ZoneId = ZoneId.of("Europe/Berlin")

/** What the form of a trial adds when the person says whether a doctor [knows]. */
internal fun doctorKnows(knows: Boolean = true) = buildJsonObject { put("safetyConfirmed", knows) }

/** A message that did not come through. */
internal class Lost : Exception("connection lost")

/** The connection during one sync. The hooks run before each message; one that throws [Lost] ends the sync there. */
internal open class Net(val pageSize: Int = SyncService.PAGE) {
    /** The phone is about to ask for a page. */
    open fun loading() = Unit

    /** The server has answered with [page], the phone does not have it yet. */
    open fun loaded(page: SyncPageDto) = Unit

    /** The phone has sent its changes, the server does not have them yet. */
    open fun sending(input: SyncPushInput) = Unit

    /** The server has the changes, the phone does not know yet. */
    open fun answering(answer: SyncPushResultDto) = Unit
}

/**
 * A server and its phones, each on a database of its own and with the code that runs there, connected by a network
 * the test controls. Every message travels as the JSON it would be. The databases are emptied first. The phones are in [zone].
 */
internal class SyncWorld(databases: List<SqlDatabase>, phones: Int, zone: ZoneId = SYNC_ZONE, skew: (Int) -> Long = { 0L }) {
    /** The time everywhere (a phone's clock may be off by its skew); each write moves it on by a second. */
    var now = 1_796_000_000_000L
        private set

    val today: String get() = Instant.ofEpochMilli(now).atZone(SYNC_ZONE).toLocalDate().toString()

    /** Nothing happens for some [days]. */
    fun pass(days: Int) {
        now += days * 86_400_000L
    }

    private var ids = 0

    val server = Server(Gap(databases[0]))
    val phones = List(phones) { Phone(it + 1, databases[it + 1], skew(it + 1), zone) }
    val phone: Phone get() = phones[0]

    fun newId(): String = String.format(Locale.ROOT, "%08x-0000-4000-8000-000000000000", ++ids)

    /** One place that keeps rows: the server or a phone. Reads and writes go through core's operations. */
    abstract inner class Side(val db: SqlDatabase, private val skew: Long, val zone: ZoneId = SYNC_ZONE) {
        val store = RowStore({ now + skew })
        protected val entries = EntryService(db, store)
        private val schedules = ScheduleService(db, store, entries, zone)
        protected val operations = Operations(
            entries, DayService(db, store, zone) { false }, ProfileService(db, store, zone), VitalService(db, store, entries, zone),
            schedules, EveningService(db, store, entries, zone), TrialService(db, store, entries, schedules, zone), FindingsService(db, zone, { now + skew }),
            { now + skew }, zone,
        )

        init {
            db.load(Dump(emptyMap(), 0))
            db.write { Seeds.ensure(it, store) }
        }

        protected abstract fun context(): WriteContext

        fun stored(spec: TableSpec, id: String): Stored? = db.read { store.get(it, spec, id) }

        fun content(spec: TableSpec, id: String): SyncContent? = stored(spec, id)?.let { table(spec).content(it) }

        /** The value of [field] in a live row; fails if there is none. */
        fun value(spec: TableSpec, id: String, field: String): Any? {
            val content = assertNotNull(content(spec, id), "$this has no ${spec.name}/$id")
            if (content.deleted) fail("${spec.name}/$id is deleted on $this")
            return content.fields[field]
        }

        fun isLive(spec: TableSpec, id: String): Boolean = stored(spec, id)?.deleted == false

        fun all(table: SyncTable): Map<String, SyncContent> =
            db.read { store.list(it, table.spec) }.associate { it.id to table.content(it) }

        fun create(spec: TableSpec, vararg fields: Pair<String, Any?>): String {
            now += 1000
            val row = draft(spec) + fields
            return when (spec) {
                Tables.dailyLogs -> {
                    val date = row["date"] as String
                    send(Endpoints.patchDailyLog, Values.rowToJson(row - "date"), mapOf("date" to date))
                    Ids.dailyLogId(date)
                }
                Tables.profile -> Ids.PROFILE_ID.also { send(Endpoints.saveProfile, Values.rowToJson(row + ("baseRev" to 0L))) }
                Tables.intakeExceptions -> {
                    send(Endpoints.saveIntakeException, Values.rowToJson(row + ("baseRev" to 0L)))
                    assertNotNull(table(spec).idFor(row))
                }
                else -> newId().also { send(assertNotNull(table(spec).crud).create, Values.rowToJson(row + ("id" to it))) }
            }
        }

        /** Opens the form of a row: what the person sees until they save it. */
        fun open(spec: TableSpec, id: String): Form {
            val stored = assertNotNull(stored(spec, id), "$this has no ${spec.name}/$id")
            return Form(spec, id, table(spec).content(stored).fields, if (stored.deleted) 0 else stored.rev)
        }

        fun edit(spec: TableSpec, id: String, vararg changes: Pair<String, Any?>) = save(open(spec, id), *changes)

        /** Saves an open form: the check-in sends only what changed, everything else the whole row. */
        fun save(form: Form, vararg changes: Pair<String, Any?>) {
            now += 1000
            val table = table(form.spec)
            val base = form.rev.toString()
            when (form.spec) {
                Tables.dailyLogs -> send(
                    Endpoints.patchDailyLog, Values.rowToJson(changes.toMap()), mapOf("date" to form.fields["date"] as String), mapOf("baseRev" to base),
                )
                Tables.profile -> send(Endpoints.saveProfile, JsonObject(table.write(form.fields + changes) + ("baseRev" to JsonPrimitive(form.rev))))
                Tables.intakeExceptions -> send(Endpoints.saveIntakeException, JsonObject(table.write(form.fields + changes) + ("baseRev" to JsonPrimitive(form.rev))))
                else -> send(
                    assertNotNull(table.crud).update, JsonObject(table.write(form.fields + changes) + ("baseRev" to JsonPrimitive(form.rev))),
                    mapOf("id" to form.id),
                )
            }
        }

        fun delete(spec: TableSpec, id: String) = delete(open(spec, id))

        fun delete(form: Form) {
            now += 1000
            val endpoint = assertNotNull(table(form.spec).crud).delete
            WriteContext.within(context()) { operations.handle(endpoint, Unit, Call(mapOf("id" to form.id), mapOf("baseRev" to form.rev.toString()))) }
        }

        /** Enters the usual meal [id] on [date], at its usual time or at [timestamp]; returns the id of the entry. */
        fun enter(id: String, date: String, timestamp: Long? = null): String {
            now += 1000
            val input = UsualMealEntryInput(date, timestamp)
            return WriteContext.within(context()) { operations.handle(Endpoints.enterUsualMeal, input, Call(mapOf("id" to id))) }.id
        }

        /** Something that may change several phases of [medication] at once; [act] gets the rev to send as the base, 0 without phases. */
        fun plan(medication: String, act: Operations.(baseRev: Long, params: Params) -> Unit) {
            now += 1000
            val rev = db.read { store.list(it, Tables.medicationSchedules, "deleted = 0 AND medicationDefId = ?", listOf(medication)) }.maxOfOrNull { it.rev }
            WriteContext.within(context()) { operations.act(rev ?: 0, Call(mapOf("id" to medication))) }
        }

        /** Writes a row past everything core does with one: what an import does, or core by itself. */
        fun put(spec: TableSpec, vararg fields: Pair<String, Any?>, id: String = newId(), deleted: Boolean = false, source: String = context().source): String {
            now += 1000
            db.write { sql ->
                val existing = store.get(sql, spec, id)
                val data = Values.complete(spec, mapOf("id" to id, "updatedAt" to now) + fields, existing?.data, now)
                store.put(sql, spec, data, source, deleted = deleted, foodIds = existing?.foodIds)
            }
            return id
        }

        /** What follows from a row that was [put], as after any other write. */
        fun holdBack() = db.write { TrialService.holdBack(it, store, zone) }

        /** Whether something severe speaks against letting the trial [id] begin, as far as this side knows. */
        fun mustWait(id: String): Boolean = db.read { sql -> Safety(sql, zone).speaksAgainst(Trial(store.get(sql, Tables.trials, id)!!), Trials.all(sql)) }

        /** Whether the first day of the trial [id] is still to come, or today without anyone having started it. */
        fun isAhead(id: String): Boolean = Trial(stored(Tables.trials, id)!!).let { it.isAhead(SYNC_ZONE) && it.start.toString() >= today }

        /** Any call of a client, as this side answers it. */
        fun <I, O> call(endpoint: Endpoint<I, O>, input: I, params: Params = Call(emptyMap())): O {
            now += 1000
            return WriteContext.within(context()) { operations.handle(endpoint, input, params) }
        }

        private fun <I> send(endpoint: Endpoint<I, *>, input: JsonObject, path: Map<String, String> = emptyMap(), query: Map<String, String> = emptyMap()) {
            val decoded = McasJson.decodeFromJsonElement((endpoint.request as Body.Json<I>).serializer, input)
            WriteContext.within(context()) { operations.handle(endpoint, decoded, Call(path, query)) }
        }

        /** What a new row needs at least; days and times are those of the moment. */
        private fun draft(spec: TableSpec): Row = when (spec) {
            Tables.containers -> mapOf("name" to "Glas", "volumeMl" to 250)
            Tables.foodItems -> mapOf("name" to "Reis")
            Tables.symptomDefs -> mapOf("name" to "Kribbeln", "organSystem" to "NEURO")
            Tables.tags -> mapOf("name" to "Stress", "category" to "TRIGGER")
            Tables.medicationDefs -> mapOf("name" to "Cetirizin", "unit" to "mg")
            Tables.usualMeals -> mapOf("name" to "Frühstück", "time" to "08:00")
            Tables.dailyLogs, Tables.dayTags -> mapOf("date" to today)
            Tables.nightEntries -> mapOf("date" to today, "wakeTime" to now)
            Tables.episodes -> mapOf("date" to today, "startTime" to now, "grade" to 1)
            Tables.drinkEntries -> mapOf("date" to today, "timestamp" to now, "volumeMl" to 250)
            Tables.mealEntries, Tables.medicationEntries -> mapOf("date" to today, "timestamp" to now)
            Tables.symptomEntries -> mapOf("date" to today, "timestamp" to now, "severity" to 2)
            Tables.vitalEntries -> mapOf("date" to today, "timestamp" to now, "position" to "SITTING", "heartRate" to 70)
            Tables.profile -> table(spec).blank
            Tables.medicationSchedules -> mapOf("startDate" to today)
            Tables.intakeExceptions -> mapOf("date" to today, "time" to "22:00", "taken" to false)
            Tables.trials -> mapOf("kind" to "HABIT", "title" to "Spazieren", "startDate" to today, "endDate" to today)
            else -> error("${spec.name} is not written here")
        }
    }

    /** A row as someone sees it in an open form. */
    class Form(val spec: TableSpec, val id: String, val fields: Row, val rev: Long)

    /** A database that lets a test act right after a write, where on the server another request may come in. */
    class Gap(private val db: SqlDatabase) : SqlDatabase by db {
        var afterWrite: (() -> Unit)? = null

        override fun <T> write(block: (Sql) -> T): T = db.write(block).also {
            afterWrite?.let { act ->
                afterWrite = null
                act()
            }
        }
    }

    /** The server; edits made here are the web app's. */
    inner class Server(val gap: Gap) : Side(gap, 0) {
        private var epoch = 1
        val sync = SyncService(db, store, entries, operations, SYNC_ZONE) { "epoch-$epoch" }

        override fun context() = WriteContext()

        override fun toString() = "the server"

        fun changes(phone: Int, position: PhoneSync.Position, limit: Int): SyncPageDto =
            wire(SyncPageDto.serializer(), from(phone) { sync.changes(position.since, position.mark, SyncTables.all.map { it.name }, limit) })

        fun push(phone: Int, input: SyncPushInput): SyncPushResultDto {
            val received = wire(SyncPushInput.serializer(), input)
            now += 1000
            return wire(SyncPushResultDto.serializer(), from(phone) { sync.push(received) })
        }

        private fun <T> from(phone: Int, block: () -> T): T = WriteContext.within(WriteContext("device:phone-$phone"), block)

        /** Restores a backup, as the server does it: its data gets a new epoch. */
        fun restore(backup: Dump) {
            db.load(backup)
            epoch++
        }

    }

    /** A phone with its own database; edits made here are the person's on this phone. */
    inner class Phone(val number: Int, db: SqlDatabase, skew: Long, zone: ZoneId) : Side(db, skew, zone) {
        val sync = PhoneSync(db, store) { TrialService.holdBack(it, store, zone) }.also { it.setActive(true) }

        override fun context() = WriteContext(WriteContext.LOCAL, merge = true, clash = sync)

        override fun toString() = "phone $number"

        /** One sync over [net]: true if it came to its end, false if the connection broke. */
        fun sync(net: Net = Net()): Boolean = try {
            var sent = 0
            sync.run(
                changes = { position ->
                    net.loading()
                    server.changes(number, position, net.pageSize).also(net::loaded)
                },
                push = { input ->
                    // Nobody else writes that much meanwhile: the phone keeps sending the same.
                    if (++sent > 100) error("the sync of $this never ends; it sends ${input.items}")
                    net.sending(input)
                    server.push(number, input).also(net::answering)
                },
            )
        } catch (_: Lost) {
            false
        }

        /** The server's row as this phone last saw it. */
        fun known(spec: TableSpec, id: String): SyncContent? =
            notes(spec, id).ifEmpty { null }?.let { table(spec).content(McasJson.decodeFromString(SyncRowDto.serializer(), it)) }

        /** What this phone has noted of the server's row, as text; empty if nothing. */
        fun notes(spec: TableSpec, id: String): String = db.read { sql ->
            sql.query("SELECT base FROM sync_rows WHERE tbl = ? AND rowId = ?", spec.name, id) { it.getString(1) }.firstOrNull().orEmpty()
        }

        /** The rev of the server's row as this phone last saw it; 0 if it never did. */
        fun knownRev(table: String, id: String): Long = db.read { sql ->
            sql.query("SELECT serverRev FROM sync_rows WHERE tbl = ? AND rowId = ?", table, id) { it.getLong(1) }.firstOrNull() ?: 0L
        }

        /** Whether the phone is in the middle of loading. */
        fun isLoading(): Boolean = db.read { sql -> sql.query("SELECT 1 FROM sync_state WHERE key = 'partial'") { true } }.isNotEmpty()

        /** The only open question; fails if there is none or more than one. */
        fun question(): SyncIssue {
            val issues = sync.issues()
            assertEquals(1, issues.size, "open questions on $this: ${issues.map { "${it.table.name} ${it.question} ${it.fields} ${it.code}" }}")
            return issues.single()
        }

        fun assertNoQuestions() {
            val issues = sync.issues()
            assertEquals(emptyList(), issues.map { "${it.table.name}/${it.id}: ${it.question} ${it.fields} ${it.code} ${it.message}" }, "open questions on $this")
        }
    }

    /** Every phone has what the server has, nothing waits and nothing is open. */
    fun assertInStep() {
        for (phone in phones) {
            phone.assertNoQuestions()
            assertEquals(emptyList(), differences(phone), "$phone and the server")
            assertEquals(0, phone.sync.pending().count, "changes waiting on $phone")
        }
    }

    /** What [phone] and the server do not agree on. Rows deleted before the server ever heard of them stay on the phone. */
    fun differences(phone: Phone): List<String> = listOf(server, phone).map { it.db.read(Challenges::all) }.let { (there, here) ->
        if (there == here) emptyList() else listOf("food challenges $there / $here")
    } + SyncTables.all.flatMap { table ->
        val there = server.all(table)
        val here = phone.all(table)
        (there.keys + here.keys).mapNotNull { id ->
            val a = there[id]
            val b = here[id]
            when {
                a == null -> if (b!!.deleted) null else "${table.name}/$id is missing on the server"
                b == null -> "${table.name}/$id is missing on $phone"
                a.deleted != b.deleted -> "${table.name}/$id is deleted only on ${if (a.deleted) "the server" else "$phone"}"
                !a.sameAs(b) -> "${table.name}/$id: ${table.fields.filter { !Values.same(a.fields[it], b.fields[it]) }.map { "$it ${a.fields[it]} / ${b.fields[it]}" }}"
                else -> null
            }
        }
    }

    /** The parameters of a call. */
    class Call(private val path: Map<String, String>, private val query: Map<String, String> = emptyMap()) : Params {
        override fun path(name: String): String = path.getValue(name)

        override fun query(name: String): String? = query[name]
    }

    companion object {
        fun table(spec: TableSpec): SyncTable = assertNotNull(SyncTables.byName(spec.name), "${spec.name} is not synced")

        /** The message as the other side receives it. */
        private fun <T> wire(serializer: KSerializer<T>, value: T): T =
            McasJson.decodeFromString(serializer, McasJson.encodeToString(serializer, value))
    }
}

/** Everything in a database, to put it back later like a restored backup. */
internal class Dump(val tables: Map<String, List<Map<String, Any?>>>, val lastRev: Long)

private fun Sql.tables(): List<String> =
    query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name <> 'flyway_schema_history' ORDER BY name") { it.string(1) }

internal fun SqlDatabase.dump(): Dump = read { sql ->
    Dump(
        sql.tables().associateWith { table -> sql.query("SELECT * FROM $table ORDER BY rowid") { it.toMap() } },
        sql.query("SELECT seq FROM sqlite_sequence WHERE name = 'change_log'") { it.getLong(1) }.firstOrNull() ?: 0L,
    )
}

/** Replaces everything with [dump]. */
internal fun SqlDatabase.load(dump: Dump) = write { sql ->
    for (table in sql.tables()) {
        sql.exec("DELETE FROM $table")
        for (row in dump.tables[table].orEmpty()) {
            sql.exec("INSERT INTO $table (${row.keys.joinToString()}) VALUES (${row.keys.joinToString { "?" }})", *row.values.toTypedArray())
        }
    }
    sql.exec("DELETE FROM sqlite_sequence")
    sql.exec("INSERT INTO sqlite_sequence (name, seq) VALUES ('change_log', ?)", dump.lastRev)
}
