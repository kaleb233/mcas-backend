package com.mcas.core.sync

import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.ApiException
import com.mcas.core.api.Body
import com.mcas.core.api.Crud
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import com.mcas.core.api.Protocol
import com.mcas.core.api.SyncChallengeDto
import com.mcas.core.api.SyncPageDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.SyncPushResultDto
import com.mcas.core.api.SyncResultDto
import com.mcas.core.api.SyncRowDto
import com.mcas.core.api.SyncWriteDto
import com.mcas.core.api.badRequest
import com.mcas.core.api.conflict
import com.mcas.core.service.Challenges
import com.mcas.core.service.EntryService
import com.mcas.core.service.Operations
import com.mcas.core.service.Params
import com.mcas.core.service.Validation
import com.mcas.core.service.WriteContext
import com.mcas.core.store.Meta
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.longOrNull
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import java.time.ZoneId
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The server's half of the sync (ADR 0022): hands out what was written since a cursor and takes the changes of a
 * phone. It never merges: a change counts only on top of the row's current rev, otherwise the phone loads the newer
 * row first and settles it with the person. Changes go through the same [Operations] as every other call, so all
 * rules hold (validation, `in_use`, links of deleted reactions).
 */
class SyncService(
    private val db: SqlDatabase,
    private val store: RowStore,
    private val entries: EntryService,
    private val operations: Operations,
    private val zone: ZoneId,
    /** The server's epoch: a restored backup gets a new one. */
    private val epoch: (Sql) -> String,
) {
    /**
     * Up to [limit] rows of [tables] written after [since], in the order of their revs, and the rows they point to as
     * far as those were written after [since] too: a phone can store every page on its own. [mark] is the one of the
     * phone's last answer, null before the first. The caller is the source of the current [WriteContext]. If any food
     * challenge was written in that time, the phone hears how all of them stand now ([Challenges]).
     */
    fun changes(since: Long, mark: String?, tables: Collection<String>, limit: Int = PAGE): SyncPageDto {
        val wanted = tables.distinct().associateWith { SyncTables.byName(it) ?: badRequest(ErrorCodes.VALIDATION, "unknown table $it") }
        if (wanted.isEmpty()) badRequest(ErrorCodes.VALIDATION, "tables is required")
        if (since < 0) badRequest(ErrorCodes.VALIDATION, "since must not be negative")
        if (since > 0 && mark == null) badRequest(ErrorCodes.VALIDATION, "mark is required with since")
        if (limit !in 1..MAX_PAGE) badRequest(ErrorCodes.VALIDATION, "limit must be between 1 and $MAX_PAGE")
        return db.read { sql ->
            check(sql, mark)
            // Read first: whatever is written while the page is put together has a higher rev and comes with the next one.
            val newest = newest(sql)
            val revs = wanted.values.flatMap { table ->
                sql.query("SELECT rev FROM ${table.name} WHERE rev > ? AND rev <= ? ORDER BY rev LIMIT ?", since, newest, limit + 1) { it.getLong(1) }
            }.sorted()
            val more = revs.size > limit
            val cursor = if (more) revs[limit - 1] else newest
            val rows = LinkedHashMap<Pair<String, String>, SyncRowDto>()
            for (table in wanted.values) {
                for (stored in store.list(sql, table.spec, "rev > ? AND rev <= ?", listOf(since, cursor), "rev")) rows[table.name to stored.id] = row(table, stored)
            }
            addLinked(sql, wanted, since, rows)
            val remaining = if (!more) 0 else wanted.values.sumOf { table ->
                sql.queryOne("SELECT COUNT(*) FROM ${table.name} WHERE rev > ? AND rev <= ?", cursor, newest) { it.getInt(1) } ?: 0
            }
            SyncPageDto(
                mark(sql, newest), cursor, more, remaining, WriteContext.current.source, rows.values.sortedBy { it.rev }, challenges(sql, wanted, since, cursor), zone.id,
            )
        }
    }

    /** The first answer always has them: what the phone heard before may be from another server. */
    private fun challenges(sql: Sql, wanted: Map<String, SyncTable>, since: Long, cursor: Long): List<SyncChallengeDto>? {
        val news = since == 0L || sql.queryOne("SELECT 1 FROM food_challenges WHERE rev > ? AND rev <= ? LIMIT 1", since, cursor) { true } == true
        return if (news && Tables.trials.name in wanted) Challenges.all(sql) else null
    }

    private fun addLinked(sql: Sql, wanted: Map<String, SyncTable>, since: Long, rows: MutableMap<Pair<String, String>, SyncRowDto>) {
        val seen = HashSet(rows.keys)
        val todo = ArrayList(rows.keys)
        while (todo.isNotEmpty()) {
            val key = todo.removeAt(todo.size - 1)
            val table = wanted.getValue(key.first)
            for (link in table.links(table.read(rows.getValue(key).data))) {
                val target = wanted[link.first]
                if (target == null || !seen.add(link)) continue
                val stored = store.get(sql, target.spec, link.second)
                // Written before: the phone has it already.
                if (stored == null || stored.rev <= since) continue
                rows[link] = row(target, stored)
                todo += link
            }
        }
    }

    /** Fails with `epoch_changed` if [mark] is not from this data. */
    fun check(mark: String) = db.read { check(it, mark) }

    /** Takes the changes of [input] one by one, as the source of the current [WriteContext]; one refused item does not stop the others. */
    fun push(input: SyncPushInput): SyncPushResultDto {
        if (input.items.size > MAX_PUSH) badRequest(ErrorCodes.VALIDATION, "at most $MAX_PUSH items")
        // The revs of the items mean nothing on other data, so no backup may be restored before every item is through.
        return db.steady {
            check(input.mark)
            val results = input.items.map(::take)
            if (results.any { it.status == SyncResultDto.OK }) db.write(entries::settle)
            SyncPushResultDto(db.read { mark(it, newest(it)) }, results)
        }
    }

    private fun newest(sql: Sql): Long = sql.queryOne("SELECT MAX(rev) FROM change_log") { it.longOrNull(1) } ?: 0L

    /**
     * The epoch and the change [rev] with its time. The change also gives away a database file that was put back from
     * outside, which keeps its epoch: there the change is missing, or another one was written under its rev.
     */
    private fun mark(sql: Sql, rev: Long): String =
        "${epoch(sql)}.$rev.${sql.queryOne("SELECT at FROM change_log WHERE rev = ?", rev) { it.getLong(1) }}"

    private fun check(sql: Sql, mark: String?) {
        if (mark == null) return
        val rev = mark.substringBeforeLast('.').substringAfterLast('.').toLongOrNull()
        if (rev == null || mark != mark(sql, rev)) conflict(ErrorCodes.EPOCH_CHANGED, "the server's data was replaced; load it again")
    }

    private fun take(item: SyncWriteDto): SyncResultDto {
        fun result(status: String, code: String? = null, message: String? = null, row: SyncRowDto? = null) =
            SyncResultDto(item.table, item.id, status, code, message, row)

        val table = SyncTables.byName(item.table)
        if (table == null) return result(SyncResultDto.REJECTED, ErrorCodes.VALIDATION, "${item.table} takes no changes from phones")
        val current = db.read { store.get(it, table.spec, item.id) }
        if (item.baseRev != (current?.rev ?: 0L)) return result(SyncResultDto.STALE)
        return try {
            // Strict: the row must still be at baseRev when it is written. That rev may be its deletion, which the
            // phone knows then and undoes on purpose.
            WriteContext.within(WriteContext(WriteContext.current.source, revive = current?.deleted == true, pushed = true)) { save(table, item, current) }
            result(SyncResultDto.OK, row = written(table, item))
        } catch (e: ApiException) {
            if (e.code == ErrorCodes.STALE) result(SyncResultDto.STALE) else result(SyncResultDto.REJECTED, e.code, e.message)
        } catch (e: IllegalArgumentException) {
            // Not the input of this kind of row (SerializationException), or a value its column cannot hold.
            result(SyncResultDto.REJECTED, ErrorCodes.BAD_REQUEST, e.message)
        }
    }

    private fun save(table: SyncTable, item: SyncWriteDto, current: Stored?) {
        val crud = table.crud
        when {
            item.deleted && current == null -> Unit
            // The phone may have a version under way that would bring the row back. With a new rev that one is stale.
            item.deleted && current!!.deleted -> db.write { sql ->
                if (store.get(sql, table.spec, item.id)!!.rev != item.baseRev) conflict(ErrorCodes.STALE)
                store.tombstone(sql, table.spec, item.id, WriteContext.current.source)
            }
            item.deleted && (table.spec === Tables.dailyLogs || table.spec === Tables.profile) -> badRequest(ErrorCodes.VALIDATION, "${table.name} rows cannot be deleted")
            // Only this row: what else went with it on the phone is an item of its own.
            item.deleted -> entries.delete(table.spec, item.id, item.baseRev)
            table.spec === Tables.dailyLogs -> saveCheckIn(item, current)
            table.spec === Tables.profile -> saveProfile(table, item, current)
            table.spec === Tables.intakeExceptions -> saveIntake(table, item, current)
            crud != null -> saveEntry(table, crud, item, current)
        }
    }

    /** Through the create or update call of the row's kind, with the stored value of every field the phone left out. */
    private fun <I> saveEntry(table: SyncTable, crud: Crud<I, *>, item: SyncWriteDto, current: Stored?) {
        val input = LinkedHashMap<String, JsonElement>()
        if (current != null) input += table.write(table.content(current).fields)
        input += item.data.filterKeys { it !in table.readOnly }
        input["id"] = JsonPrimitive(item.id)
        if (current == null) {
            // A phone whose clock is ahead must not have its entries refused for it.
            val now = store.now()
            item.createdAt?.let { input["createdAt"] = JsonPrimitive(if (it > now + Rules.MAX_CLOCK_SKEW_MS) now else maxOf(it, Rules.TIMESTAMP.first)) }
            operations.handle(crud.create, decode(crud.create, input), PathParams(emptyMap()))
        } else {
            input["baseRev"] = JsonPrimitive(item.baseRev)
            operations.handle(crud.update, decode(crud.update, input), PathParams(mapOf("id" to item.id)))
        }
    }

    private fun saveCheckIn(item: SyncWriteDto, current: Stored?) {
        val date = Validation.date(current?.data?.get("date") as String? ?: (item.data["date"] as? JsonPrimitive)?.content)
        if (Ids.dailyLogId(date) != item.id) badRequest(ErrorCodes.VALIDATION, "${item.id} is not the check-in of $date")
        entries.patchDailyLog(date, JsonObject(item.data.filterKeys { it in Protocol.DailyLogFields.ALL }), item.baseRev)
    }

    private fun saveProfile(table: SyncTable, item: SyncWriteDto, current: Stored?) {
        if (item.id != Ids.PROFILE_ID) badRequest(ErrorCodes.VALIDATION, "there is only one profile")
        val known = current?.takeUnless { it.deleted }?.let { table.content(it).fields } ?: table.untouched(item.id)
        val input = table.write(known) + item.data + ("baseRev" to JsonPrimitive(item.baseRev))
        operations.handle(Endpoints.saveProfile, decode(Endpoints.saveProfile, input), PathParams(emptyMap()))
    }

    private fun saveIntake(table: SyncTable, item: SyncWriteDto, current: Stored?) {
        val known = current?.let { table.write(table.content(it).fields) }.orEmpty()
        val input = decode(Endpoints.saveIntakeException, known + item.data + ("baseRev" to JsonPrimitive(item.baseRev)))
        if (Ids.intakeId(input.medicationDefId, input.date, input.time) != item.id) badRequest(ErrorCodes.VALIDATION, "${item.id} is not about the intake of ${input.date}, ${input.time}")
        operations.handle(Endpoints.saveIntakeException, input, PathParams(emptyMap()))
    }

    private fun <I> decode(endpoint: Endpoint<I, *>, input: Map<String, JsonElement>): I =
        McasJson.decodeFromJsonElement((endpoint.request as Body.Json<I>).serializer, JsonObject(input))

    /**
     * The row as this change left it. Someone else may have changed it again by now; that version comes with the next
     * page, or the phone would take it for its own.
     */
    private fun written(table: SyncTable, item: SyncWriteDto): SyncRowDto? = db.read { sql ->
        val stored = store.get(sql, table.spec, item.id) ?: return@read null
        val own = sql.queryOne("SELECT MIN(rev) FROM change_log WHERE tbl = ? AND rowId = ? AND rev > ?", table.name, item.id, item.baseRev) { it.longOrNull(1) }
        if (own == null || own == stored.rev) return@read row(table, stored)
        val snapshot = store.snapshotAt(sql, table.name, item.id, own) ?: return@read row(table, stored)
        row(
            table,
            Stored(
                data = snapshot.mapValues { (field, value) -> table.spec.colByName[field]?.let { col -> value?.let { Values.coerce(col, it) } } ?: value },
                rev = own,
                deleted = snapshot[Meta.DELETED] == true,
                updatedBy = WriteContext.current.source,
                origin = stored.origin,
                foodIds = (snapshot[Tables.FOOD_IDS] as? List<*>)?.map { it.toString() },
            ),
        )
    }

    private class PathParams(private val path: Map<String, String>) : Params {
        override fun path(name: String): String = path.getValue(name)

        override fun query(name: String): String? = null
    }

    companion object {
        const val PAGE = 500
        const val MAX_PAGE = 1000
        const val MAX_PUSH = 200

        fun row(table: SyncTable, stored: Stored) = SyncRowDto(
            table = table.name,
            id = stored.id,
            rev = stored.rev,
            deleted = stored.deleted,
            createdAt = (stored.data["createdAt"] as Number).toLong(),
            updatedAt = stored.updatedAt,
            updatedBy = stored.updatedBy,
            origin = stored.origin,
            data = table.write(table.content(stored).fields),
        )
    }
}
