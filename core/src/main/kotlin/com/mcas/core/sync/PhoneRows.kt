package com.mcas.core.sync

import com.mcas.core.api.SyncRowDto
import com.mcas.core.service.WriteContext
import com.mcas.core.store.Cursor
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.query
import com.mcas.core.store.string

/** The phone's own rows as the sync reads and writes them, always inside a transaction. */
internal class PhoneRows(private val store: RowStore) {
    fun now(): Long = store.now()

    fun get(sql: Sql, table: SyncTable, id: String): Stored? = store.get(sql, table.spec, id)

    fun live(sql: Sql, table: SyncTable): List<Stored> = store.list(sql, table.spec, "deleted = 0")

    /**
     * The ids of the rows with [where], the oldest change first. There the row is `t`, what is known of it on the
     * server `s` (`sync_rows`) and an open question `i` (`sync_issues`).
     */
    fun ids(sql: Sql, table: SyncTable, where: String): List<String> = select(sql, table, "t.id", where) { it.string(1) }

    /** When the rows with [where] were changed last, see [ids]. */
    fun times(sql: Sql, table: SyncTable, where: String): List<Long> = select(sql, table, "t.updatedAt", where) { it.getLong(1) }

    private fun <T> select(sql: Sql, table: SyncTable, column: String, where: String, map: (Cursor) -> T): List<T> = sql.query(
        "SELECT $column FROM ${table.name} t LEFT JOIN sync_rows s ON s.tbl = '${table.name}' AND s.rowId = t.id " +
            "LEFT JOIN sync_issues i ON i.tbl = '${table.name}' AND i.rowId = t.id WHERE $where ORDER BY t.rev",
        map = map,
    )

    /** Stores [content], what became of the server's row [dto] here, with the server's bookkeeping; returns the new rev. */
    fun take(sql: Sql, table: SyncTable, dto: SyncRowDto, content: SyncContent, stored: Stored?): Long {
        val asSent = content.sameAs(table.content(dto))
        val data = LinkedHashMap<String, Any?>(stored?.data.orEmpty())
        data += content.fields - Tables.FOOD_IDS
        data["id"] = dto.id
        data["createdAt"] = dto.createdAt
        data["updatedAt"] = if (asSent || stored == null) dto.updatedAt else maxOf(stored.updatedAt, dto.updatedAt)
        return store.put(
            sql, table.spec, Values.complete(table.spec, data, null, now()),
            source = if (asSent) dto.updatedBy ?: SERVER else WriteContext.LOCAL,
            deleted = content.deleted,
            foodIds = foodIds(content.fields),
            origin = dto.origin ?: SERVER,
        )
    }

    /** Changes a row on the phone: this is sent like an edit of the person. */
    fun change(sql: Sql, table: SyncTable, stored: Stored, fields: Row = emptyMap(), deleted: Boolean = stored.deleted): Long = store.put(
        sql, table.spec, stored.data + (fields - Tables.FOOD_IDS) + ("updatedAt" to maxOf(now(), stored.updatedAt)), WriteContext.LOCAL,
        deleted = deleted,
        foodIds = foodIds(fields) ?: stored.foodIds,
    )

    /** Stores what [stored] said under another [id]: sent like something the person has entered. */
    fun add(sql: Sql, table: SyncTable, id: String, fields: Row, stored: Stored): Long = store.put(
        sql, table.spec, stored.data + fields + mapOf("id" to id, "updatedAt" to maxOf(now(), stored.updatedAt)), WriteContext.LOCAL,
    )

    private fun foodIds(fields: Row): List<String>? = (fields[Tables.FOOD_IDS] as? List<*>)?.map { it.toString() }

    private companion object {
        /** The source of rows whose writer the server does not name. */
        const val SERVER = "server"
    }
}
