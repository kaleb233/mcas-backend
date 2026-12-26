package com.mcas.core.store

/**
 * How catalogue entries are used by other rows. An entry in use cannot be deleted, so within one database no live row
 * ever points to a deleted one. That happens only when two meet – an imported phone backup, or a phone that synced
 * later, used an entry that was deleted here in the meantime. The reference wins then: the entry comes back archived.
 */
object References {
    /** By catalogue every kind of row that uses its entries: a query for the live ones, with the entry's id as `#`. */
    private val uses: Map<TableSpec, List<String>> = mapOf(
        Tables.containers to listOf("drink_entries WHERE deleted = 0 AND containerId = #"),
        Tables.foodItems to listOf(
            "${Tables.MEAL_FOODS} x JOIN meal_entries m ON m.id = x.mealEntryId WHERE m.deleted = 0 AND x.foodItemId = #",
            "food_challenges WHERE deleted = 0 AND foodItemId = #",
            "trials WHERE deleted = 0 AND foodItemId = #",
            "episodes e WHERE e.deleted = 0 AND EXISTS (SELECT 1 FROM json_each(e.suspectedFoodIds) WHERE value = #)",
            "usual_meals u WHERE u.deleted = 0 AND EXISTS (SELECT 1 FROM json_each(u.foodIds) WHERE value = #)",
        ),
        Tables.symptomDefs to listOf(
            "symptom_entries WHERE deleted = 0 AND symptomDefId = #",
            "tags WHERE deleted = 0 AND symptomDefId = #",
        ),
        Tables.tags to listOf(
            "day_tags WHERE deleted = 0 AND tagId = #",
            "episodes e WHERE e.deleted = 0 AND EXISTS (SELECT 1 FROM json_each(e.suspectedTagIds) WHERE value = #)",
        ),
        Tables.medicationDefs to listOf(
            "medication_entries WHERE deleted = 0 AND medicationDefId = #",
            "medication_schedules WHERE deleted = 0 AND medicationDefId = #",
            "trials WHERE deleted = 0 AND medicationDefId = #",
        ),
        Tables.labTests to listOf("lab_results WHERE deleted = 0 AND labTestId = #"),
    )

    /** How many live rows use the entry [id]. */
    fun count(conn: Sql, spec: TableSpec, id: String): Long = uses[spec].orEmpty().sumOf { rows ->
        conn.queryOne("SELECT COUNT(*) FROM ${rows.replace("#", "?1")}", id) { it.getLong(1) } ?: 0L
    }

    /** The deleted entries that are still used. */
    fun deletedButUsed(conn: Sql): List<Pair<TableSpec, String>> = uses.flatMap { (spec, rows) ->
        val used = rows.joinToString(" OR ") { "EXISTS (SELECT 1 FROM ${it.replace("#", "entry.id")})" }
        conn.query("SELECT entry.id FROM ${spec.name} entry WHERE entry.deleted = 1 AND ($used) ORDER BY entry.id") { spec to it.string(1) }
    }

    /** Brings the deleted entry [id] back, archived: it stays with the rows that use it, but is no longer offered. */
    fun restoreArchived(conn: Sql, store: RowStore, spec: TableSpec, id: String, source: String) {
        val stored = store.get(conn, spec, id) ?: return
        store.put(conn, spec, stored.data + mapOf("isActive" to false, "updatedAt" to maxOf(store.now(), stored.updatedAt)), source, deleted = false)
    }
}
