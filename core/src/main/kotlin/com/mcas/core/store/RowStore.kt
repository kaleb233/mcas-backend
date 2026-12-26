package com.mcas.core.store

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** A mirror-table row plus its server metadata. */
data class Stored(
    val data: Row,
    val rev: Long,
    val deleted: Boolean,
    val updatedBy: String?,
    val origin: String?,
    /** Only for meal_entries: the meal's food ids (sorted). */
    val foodIds: List<String>? = null,
) {
    val id: String get() = data["id"] as String
    val updatedAt: Long get() = (data["updatedAt"] as Number).toLong()
}

data class ChangeLogEntry(
    val rev: Long,
    val table: String,
    val rowId: String,
    val op: String,
    val snapshot: JsonObject,
    val source: String,
    val at: Long,
)

/**
 * Generic access to the mirror tables. Every write appends to change_log; the generated
 * change_log key becomes the row's rev, assigned inside the caller's write transaction.
 */
class RowStore(
    private val clock: () -> Long,
    private val changes: ChangeRecorder? = null,
) {

    fun now(): Long = clock()

    /** Something about [spec] has changed that is no row here: a phone was told how it stands on the server. */
    fun announce(spec: TableSpec) {
        changes?.record(spec.name, 0, "server")
    }

    fun get(conn: Sql, spec: TableSpec, id: String): Stored? =
        conn.queryOne("SELECT * FROM ${spec.name} WHERE id = ?", id) { toStored(spec, it.toMap()) }
            ?.let { withFoods(conn, spec, listOf(it)).first() }

    fun dailyLogByDate(conn: Sql, date: String): Stored? =
        conn.queryOne("SELECT * FROM daily_logs WHERE date = ?", date) { toStored(Tables.dailyLogs, it.toMap()) }

    fun list(
        conn: Sql,
        spec: TableSpec,
        where: String = "1 = 1",
        args: List<Any?> = emptyList(),
        orderBy: String = "rowid",
    ): List<Stored> {
        val rows = conn.query("SELECT * FROM ${spec.name} WHERE $where ORDER BY $orderBy", *args.toTypedArray()) {
            toStored(spec, it.toMap())
        }
        return withFoods(conn, spec, rows)
    }

    fun ids(conn: Sql, spec: TableSpec, includeDeleted: Boolean): Set<String> =
        conn.query(
            "SELECT id FROM ${spec.name}" + if (includeDeleted) "" else " WHERE deleted = 0",
        ) { it.string(1) }.toSet()

    /**
     * Inserts or updates a row with the complete column set [data] (see [Values.complete]).
     * [origin] says who created a new row; it differs from [source] for rows taken over from another database.
     * Returns the new rev.
     */
    fun put(
        conn: Sql,
        spec: TableSpec,
        data: Row,
        source: String,
        deleted: Boolean = false,
        foodIds: List<String>? = null,
        origin: String = source,
    ): Long {
        val id = data["id"] as? String ?: throw ValueException("id is required")
        val existing = conn.queryOne("SELECT origin FROM ${spec.name} WHERE id = ?", id) { Unit to it.getString(1) }
        val effectiveFoods = if (spec === Tables.mealEntries) {
            (foodIds ?: mealFoodIds(conn, id)).distinct().sorted()
        } else {
            null
        }

        val snapshot = LinkedHashMap<String, Any?>(data)
        snapshot[Meta.DELETED] = deleted
        if (effectiveFoods != null) snapshot[Tables.FOOD_IDS] = effectiveFoods
        val rev = appendLog(conn, spec.name, id, if (deleted) "delete" else "upsert", snapshot, source)
        changes?.record(spec.name, rev, source)

        val columns = spec.colNames
        val values = columns.map { Values.toDb(data[it]) }
        if (existing != null) {
            val assignments = (columns.filter { it != "id" } + listOf(Meta.REV, Meta.DELETED, Meta.UPDATED_BY))
                .joinToString(", ") { "$it = ?" }
            val args = values.filterIndexed { i, _ -> columns[i] != "id" } + listOf(rev, deleted, source, id)
            conn.exec("UPDATE ${spec.name} SET $assignments WHERE id = ?", *args.toTypedArray())
        } else {
            val allColumns = columns + listOf(Meta.REV, Meta.DELETED, Meta.UPDATED_BY, Meta.ORIGIN)
            val placeholders = allColumns.joinToString(", ") { "?" }
            val args = values + listOf(rev, deleted, source, origin)
            conn.exec("INSERT INTO ${spec.name} (${allColumns.joinToString(", ")}) VALUES ($placeholders)", *args.toTypedArray())
        }

        if (effectiveFoods != null && foodIds != null) {
            conn.exec("DELETE FROM ${Tables.MEAL_FOODS} WHERE mealEntryId = ?", id)
            for (foodId in effectiveFoods) {
                conn.exec("INSERT INTO ${Tables.MEAL_FOODS} (mealEntryId, foodItemId) VALUES (?, ?)", id, foodId)
            }
        }
        return rev
    }

    /** Marks a row deleted (keeps it as tombstone). Returns the new rev. */
    fun tombstone(conn: Sql, spec: TableSpec, id: String, source: String, at: Long = now()): Long {
        val current = get(conn, spec, id) ?: throw ValueException("${spec.name}/$id not found")
        val data = LinkedHashMap(current.data)
        data["updatedAt"] = maxOf(at, current.updatedAt)
        return put(conn, spec, data, source, deleted = true, foodIds = current.foodIds)
    }

    /** The row exactly as written at [rev] (its change_log snapshot), or null if [rev] is not a change of this row. */
    fun snapshotAt(conn: Sql, table: String, rowId: String, rev: Long): Row? =
        conn.queryOne("SELECT snapshot FROM change_log WHERE rev = ? AND tbl = ? AND rowId = ?", rev, table, rowId) {
            Values.jsonToRow(Json.parseToJsonElement(it.string(1)).jsonObject)
        }

    fun mealFoodIds(conn: Sql, mealId: String): List<String> =
        conn.query("SELECT foodItemId FROM ${Tables.MEAL_FOODS} WHERE mealEntryId = ? ORDER BY foodItemId", mealId) {
            it.string(1)
        }

    fun mealFoodIds(conn: Sql, mealIds: Collection<String>): Map<String, List<String>> {
        if (mealIds.isEmpty()) return emptyMap()
        val out = HashMap<String, MutableList<String>>()
        mealIds.chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            conn.query(
                "SELECT mealEntryId, foodItemId FROM ${Tables.MEAL_FOODS} WHERE mealEntryId IN ($placeholders) ORDER BY foodItemId",
                *chunk.toTypedArray(),
            ) { out.getOrPut(it.string(1)) { mutableListOf() }.add(it.string(2)) }
        }
        return out
    }

    fun history(conn: Sql, table: String, rowId: String, limit: Int = 100): List<ChangeLogEntry> =
        conn.query(
            "SELECT rev, tbl, rowId, op, snapshot, source, at FROM change_log WHERE tbl = ? AND rowId = ? ORDER BY rev DESC LIMIT ?",
            table, rowId, limit,
        ) {
            ChangeLogEntry(
                rev = it.getLong(1),
                table = it.string(2),
                rowId = it.string(3),
                op = it.string(4),
                snapshot = Json.parseToJsonElement(it.string(5)).jsonObject,
                source = it.string(6),
                at = it.getLong(7),
            )
        }

    private fun appendLog(conn: Sql, table: String, rowId: String, op: String, snapshot: Row, source: String): Long {
        conn.exec(
            "INSERT INTO change_log (tbl, rowId, op, snapshot, source, at) VALUES (?, ?, ?, ?, ?, ?)",
            table, rowId, op, Values.rowToJson(snapshot).toString(), source, now(),
        )
        return conn.lastInsertRowId()
    }

    private fun withFoods(conn: Sql, spec: TableSpec, rows: List<Stored>): List<Stored> {
        if (spec !== Tables.mealEntries || rows.isEmpty()) return rows
        val foods = mealFoodIds(conn, rows.map { it.id })
        return rows.map { it.copy(foodIds = foods[it.id].orEmpty()) }
    }

    companion object {
        fun toStored(spec: TableSpec, raw: Map<String, Any?>): Stored {
            val data = LinkedHashMap<String, Any?>()
            for (col in spec.cols) {
                val value = raw[col.name]
                data[col.name] = if (value == null) null else Values.coerce(col, value)
            }
            return Stored(
                data = data,
                rev = (raw[Meta.REV] as? Number)?.toLong() ?: 0L,
                deleted = ((raw[Meta.DELETED] as? Number)?.toLong() ?: 0L) != 0L,
                updatedBy = raw[Meta.UPDATED_BY] as? String,
                origin = raw[Meta.ORIGIN] as? String,
            )
        }
    }
}
