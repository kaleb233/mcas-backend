package com.mcas.core.sync

import com.mcas.core.merge.FieldValues
import com.mcas.core.merge.ThreeWayMerge
import com.mcas.core.store.Row

/**
 * The merge of the sync (ADR 0022). Unlike [ThreeWayMerge] it never decides between two edits of the same thing: it
 * keeps the phone's value for the moment and names the group, for the person to choose.
 */
object GroupMerge {
    /**
     * @property fields the merged row: what only one side changed, both sides' changes to lists, and the phone's
     *   values where it is open
     * @property open the groups ([SyncTable.groups]) both sides changed differently
     */
    class Result(val fields: Row, val open: Set<String>)

    /**
     * Merges the [phone]'s row with the [server]'s. [pasts] are the states from which both may have started, complete
     * rows: usually one. There are two when an answer got lost and nobody knows whether the phone's last change had
     * arrived; then only what comes out the same either way is taken. A past of null means there is none, so every
     * difference is open. Groups in [stillOpen] stay open until both sides agree. A field missing in [server] is one
     * it does not know yet and keeps the phone's value.
     */
    fun merge(table: SyncTable, pasts: List<Row?>, phone: Row, server: Row, stillOpen: Set<String> = emptySet()): Result {
        val merged = LinkedHashMap(phone)
        val open = LinkedHashSet<String>()
        for ((group, members) in table.groups) {
            val fields = members.filter { it in server }
            if (same(fields, phone, server)) continue
            if (group in table.readOnly) {
                for (field in fields) merged[field] = server[field]
                continue
            }
            val outcomes = pasts.map { past -> if (past == null || group in stillOpen) null else settle(table, group, fields, past, phone, server) }
            val outcome = outcomes.first()
            if (outcome != null && outcomes.all { it != null && same(fields, it, outcome) }) {
                for (field in fields) merged[field] = outcome[field]
            } else {
                open += group
            }
        }
        return Result(merged, open)
    }

    /** The row to take [fields] from after both sides started from [past]; null when both changed them differently. */
    private fun settle(table: SyncTable, group: String, fields: List<String>, past: Row, phone: Row, server: Row): Row? = when {
        group in table.sets -> mapOf(group to ThreeWayMerge.mergeSets(ids(past[group]), ids(server[group]), ids(phone[group])))
        same(fields, phone, past) -> server
        same(fields, server, past) -> phone
        else -> null
    }

    private fun same(fields: List<String>, a: Row, b: Row): Boolean = fields.all { FieldValues.same(a[it], b[it]) }

    private fun ids(value: Any?): List<String> = (value as? List<*>).orEmpty().map { it.toString() }
}
