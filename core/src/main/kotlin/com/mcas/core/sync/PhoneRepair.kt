package com.mcas.core.sync

import com.mcas.core.merge.FieldValues
import com.mcas.core.service.WriteContext
import com.mcas.core.store.References
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.longOrNull
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.core.store.string

/**
 * What has to fit together between rows when the data of two sides meet (ADR 0022): entries of the same name and
 * links to deleted rows. Only for a phone that has loaded everything – before that, a link may look broken just
 * because the newer version of the row that has it is still to come.
 */
internal class PhoneRepair(private val store: RowStore, private val rows: PhoneRows, private val memory: SyncMemory) {
    /**
     * Catalogue entries that the phone made on its own become one with entries of the same name that are new from the
     * server: the phone's rows point to the server's entry then. Spelling and order are the server's, whatever else
     * differs is asked. Entries that were side by side on the phone before stay two: the person wanted that.
     */
    fun joinByName(sql: Sql) {
        val before = memory.state(sql, JOINED)?.toLong() ?: 0L
        for (table in SyncTables.all.filter { it.hasNames }) {
            val own = entries(sql, table, "t.updatedAt <> 0 AND s.base IS NULL")
            if (own.isEmpty()) continue
            val theirs = entries(
                sql, table,
                "s.base IS NOT NULL AND s.localRev = t.rev AND i.rowId IS NULL AND " +
                    "(SELECT MIN(rev) FROM change_log WHERE tbl = '${table.name}' AND rowId = t.id) > $before",
            ).toMutableList()
            for ((key, mine) in own) {
                val match = theirs.firstOrNull { it.first == key && !table.toldApart(table.content(mine).fields, table.content(it.second).fields) } ?: continue
                theirs -= match
                join(sql, table, mine, match.second)
            }
        }
        memory.setState(sql, JOINED, (sql.queryOne("SELECT MAX(rev) FROM change_log") { it.longOrNull(1) } ?: 0L).toString())
    }

    /** Live entries with [where] that have a name, each with its key. */
    private fun entries(sql: Sql, table: SyncTable, where: String): List<Pair<String, Stored>> =
        rows.ids(sql, table, "t.deleted = 0 AND $where").mapNotNull { id ->
            val stored = rows.get(sql, table, id)!!
            table.nameKey(table.content(stored).fields)?.let { it to stored }
        }

    private fun join(sql: Sql, table: SyncTable, mine: Stored, other: Stored) {
        val theirs = table.content(other).fields
        val phone = table.content(mine).fields + theirs.filterKeys { it in SERVERS || it in table.readOnly }
        val merged = GroupMerge.merge(table, listOf(table.blank), phone, theirs)
        if (merged.fields.any { (field, value) -> !FieldValues.same(value, theirs[field]) }) rows.change(sql, table, other, merged.fields)
        if (merged.open.isNotEmpty()) memory.ask(sql, table, other.id, null, merged.open)
        for (child in SyncTables.all) {
            for (id in linking(sql, child, table, mine.id)) {
                val stored = rows.get(sql, child, id)!!
                val fields = child.relinked(child.content(stored).fields, table.name, mine.id, other.id) ?: continue
                if (child.idFor(fields) == null) rows.change(sql, child, stored, fields) else move(sql, child, stored, fields)
            }
        }
        rows.change(sql, table, mine, deleted = true)
    }

    /** What the id of a row is computed from is another now, so the row becomes another one: one the server may have, too. */
    private fun move(sql: Sql, table: SyncTable, stored: Stored, fields: Row) {
        if (stored.deleted) return
        rows.change(sql, table, stored, deleted = true)
        val id = table.idFor(fields)!!
        val other = rows.get(sql, table, id)
        if (other == null || other.deleted) {
            rows.add(sql, table, id, fields, stored)
            return
        }
        val merged = GroupMerge.merge(table, listOf(table.blank), fields, table.content(other).fields)
        rows.change(sql, table, other, merged.fields)
        if (merged.open.isNotEmpty()) memory.ask(sql, table, id, null, merged.open)
    }

    /** The rows of [child], deleted ones too, that may link to the entry [id] of [target]. */
    private fun linking(sql: Sql, child: SyncTable, target: SyncTable, id: String): Set<String> {
        val ids = LinkedHashSet<String>()
        for (fk in child.spec.fks) {
            if (fk.refTable == target.name) ids += sql.query("SELECT id FROM ${child.name} WHERE ${fk.column} = ?", id) { it.string(1) }
        }
        when (child.spec) {
            Tables.mealEntries -> ids += sql.query("SELECT mealEntryId FROM ${Tables.MEAL_FOODS} WHERE foodItemId = ?", id) { it.string(1) }
            Tables.usualMeals -> ids += sql.query(
                "SELECT id FROM usual_meals u WHERE EXISTS (SELECT 1 FROM json_each(u.foodIds) WHERE value = ?)", id,
            ) { it.string(1) }
            Tables.episodes -> ids += sql.query(
                "SELECT id FROM episodes e WHERE EXISTS (SELECT 1 FROM json_each(e.suspectedFoodIds) WHERE value = ?1) " +
                    "OR EXISTS (SELECT 1 FROM json_each(e.suspectedTagIds) WHERE value = ?1)",
                id,
            ) { it.string(1) }
            Tables.profile -> ids += store.ids(sql, child.spec, includeDeleted = true)
        }
        return ids
    }

    /**
     * No live row keeps a link to a deleted one. A catalogue entry that the server deleted but the phone uses comes
     * back archived; one deleted on the phone that the server uses is asked. Entries of a deleted reaction stay,
     * without the link – while its deletion is a question they keep it, for the person may keep the reaction. The same
     * goes for what was noted about planned intakes, except that it is deleted with the medication.
     */
    fun fixLinks(sql: Sql) {
        for (child in SyncTables.all) {
            for (fk in child.spec.fks) {
                val parent = fk.refTable
                if (Tables.byName(parent)!!.isCatalog) continue
                for (id in rows.ids(sql, child, "t.deleted = 0 AND t.${fk.column} IN (${gone(parent)})")) {
                    rows.change(sql, child, rows.get(sql, child, id)!!, mapOf(fk.column to null))
                }
            }
        }
        for ((spec, id) in References.deletedButUsed(sql)) {
            val table = SyncTables.byName(spec.name) ?: continue
            if (memory.known(sql, table, id)?.base?.deleted == true) {
                References.restoreArchived(sql, store, spec, id, WriteContext.LOCAL)
                memory.close(sql, table.name, id)
            } else {
                memory.ask(sql, table, id, SyncQuestion.IN_USE)
            }
        }
        // Changed on the phone, deleted on the server and used here: that answers the question.
        for (issue in memory.issues(sql)) {
            val table = SyncTables.byName(issue.table) ?: continue
            if (issue.question != SyncQuestion.DELETED_ON_SERVER || References.count(sql, table.spec, issue.id) == 0L) continue
            rows.change(sql, table, rows.get(sql, table, issue.id)!!, mapOf("isActive" to false))
            memory.save(sql, Issue(issue.table, issue.id, null, issue.fields))
        }
        dropNotes(sql)
        unlinkMedications(sql)
    }

    /** What was noted about the intakes of a medication that is gone goes with it, and nothing about it is worth a question. */
    fun dropNotes(sql: Sql) {
        val table = SyncTables.byName(Tables.intakeExceptions.name)!!
        for (id in rows.ids(sql, table, "(t.deleted = 0 OR i.rowId IS NOT NULL) AND t.medicationDefId IN (${gone(Tables.medicationDefs.name)})")) {
            val stored = rows.get(sql, table, id)!!
            if (!stored.deleted) rows.change(sql, table, stored, deleted = true)
            memory.close(sql, table.name, id)
        }
    }

    /** The rows of [table] that are deleted for good, not just until the person decides. */
    private fun gone(table: String) = "SELECT id FROM $table WHERE deleted = 1 AND id NOT IN (SELECT rowId FROM sync_issues WHERE tbl = '$table')"

    /**
     * The profile names its emergency medications itself; the link to the catalogue is extra and does not count as
     * use. The server takes no new link to a deleted entry, so it goes and the name stays.
     */
    private fun unlinkMedications(sql: Sql) {
        val table = SyncTables.byName(Tables.profile.name)!!
        for (stored in rows.live(sql, table)) {
            val fields = table.content(stored).fields
            val known = memory.known(sql, table, stored.id)?.base?.let { table.links(table.content(it).fields) }.orEmpty()
            var kept = fields
            for ((target, id) in table.links(fields) - known.toSet()) {
                val gone = rows.get(sql, SyncTables.byName(target)!!, id)?.deleted == true
                if (gone) kept = table.relinked(kept, target, id, null) ?: kept
            }
            if (kept !== fields) rows.change(sql, table, stored, kept)
        }
    }

    private companion object {
        /** The phone's rev up to which entries of the server have been compared with the phone's own by name. */
        const val JOINED = "joined"

        /** Not worth a question when two entries become one. */
        val SERVERS = setOf("name", "sortOrder")
    }
}
