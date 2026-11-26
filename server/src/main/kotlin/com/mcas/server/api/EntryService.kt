package com.mcas.server.api

import com.mcas.server.db.Database
import com.mcas.server.db.Ids
import com.mcas.server.db.Row
import com.mcas.server.db.RowStore
import com.mcas.server.db.Stored
import com.mcas.server.db.TableSpec
import com.mcas.server.db.Tables
import com.mcas.server.db.Values
import com.mcas.server.db.queryOne
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.sql.Connection

/**
 * Web writes. Updates and deletes carry the rev the client last saw (`baseRev`);
 * a mismatch means the row changed meanwhile (other tab, import) and is rejected with 409.
 */
class EntryService(private val db: Database, private val store: RowStore) {
    companion object {
        const val SOURCE = "web"
        private const val COMMENT_MAX = 2000
    }

    // ---- Entries -------------------------------------------------------------------------

    fun createDrink(input: DrinkInput) = create(Tables.drinkEntries, drinkValues(input)) { it.toDrinkDto() }
    fun updateDrink(id: String, input: DrinkInput) = update(Tables.drinkEntries, id, input.baseRev, drinkValues(input)) { it.toDrinkDto() }

    fun createMeal(input: MealInput) = create(Tables.mealEntries, mealValues(input), mealFoods(input)) { it.toMealDto() }
    fun updateMeal(id: String, input: MealInput) =
        update(Tables.mealEntries, id, input.baseRev, mealValues(input), mealFoods(input)) { it.toMealDto() }

    fun createMedicationEntry(input: MedicationEntryInput) =
        create(Tables.medicationEntries, medicationEntryValues(input)) { it.toMedicationEntryDto() }
    fun updateMedicationEntry(id: String, input: MedicationEntryInput) =
        update(Tables.medicationEntries, id, input.baseRev, medicationEntryValues(input)) { it.toMedicationEntryDto() }

    fun createDayTag(input: DayTagInput) = create(Tables.dayTags, dayTagValues(input)) { it.toDayTagDto() }
    fun updateDayTag(id: String, input: DayTagInput) = update(Tables.dayTags, id, input.baseRev, dayTagValues(input)) { it.toDayTagDto() }

    fun createNightEntry(input: NightEntryInput) = create(Tables.nightEntries, nightValues(input)) { it.toNightEntryDto() }
    fun updateNightEntry(id: String, input: NightEntryInput) =
        update(Tables.nightEntries, id, input.baseRev, nightValues(input)) { it.toNightEntryDto() }

    fun delete(spec: TableSpec, id: String, baseRev: Long?) {
        db.write { conn ->
            requireCurrent(conn, spec, id, baseRev)
            if (spec.isCatalog) {
                val uses = usageCount(conn, spec, id)
                if (uses > 0) conflict("in_use", "still used by $uses entries; archive it instead")
            }
            store.tombstone(conn, spec, id, SOURCE)
        }
    }

    // ---- Daily log -----------------------------------------------------------------------

    private val dailyLogFields: Map<String, (JsonPrimitive) -> Any?> = mapOf(
        "weightMorningKg" to { v: JsonPrimitive -> Validation.range(v.doubleOrNull ?: badType("weightMorningKg"), "weightMorningKg", 10.0, 400.0) },
        "weightEveningKg" to { v: JsonPrimitive -> Validation.range(v.doubleOrNull ?: badType("weightEveningKg"), "weightEveningKg", 10.0, 400.0) },
        "energyLevel" to { v: JsonPrimitive -> Validation.range(v.longOrNull ?: badType("energyLevel"), "energyLevel", -3, 3) },
        "sleepStartTime" to { v: JsonPrimitive -> Validation.timestamp(v.longOrNull ?: badType("sleepStartTime"), "sleepStartTime") },
        "firstDrinkTime" to { v: JsonPrimitive -> Validation.timestamp(v.longOrNull ?: badType("firstDrinkTime"), "firstDrinkTime") },
        "urinVolumeMl" to { v: JsonPrimitive -> Validation.range(v.longOrNull ?: badType("urinVolumeMl"), "urinVolumeMl", 0, 10_000) },
        "urinSG" to { v: JsonPrimitive -> Validation.range(v.doubleOrNull ?: badType("urinSG"), "urinSG", 1.0, 1.05) },
        "comment" to { v: JsonPrimitive -> Validation.text(if (v.isString) v.content else badType("comment"), "comment", 5000) },
    )

    /** Sets only the given fields of the day's check-in (JSON null clears a field). */
    fun patchDailyLog(dateRaw: String, patch: JsonObject): DailyLogDto {
        val date = Validation.date(dateRaw)
        val values = LinkedHashMap<String, Any?>()
        for ((field, element) in patch) {
            val parse = dailyLogFields[field] ?: badRequest("validation", "unknown field $field")
            values[field] = when (element) {
                is JsonNull -> null
                is JsonPrimitive -> parse(element)
                else -> badType(field)
            }
        }
        return db.write { conn ->
            val id = Ids.dailyLogId(date)
            val current = store.get(conn, Tables.dailyLogs, id)
            val now = store.now()
            val base: Row = if (current == null || current.deleted) {
                mapOf("id" to id, "date" to date, "createdAt" to (current?.data?.get("createdAt") ?: now))
            } else {
                current.data
            }
            val updatedAt = maxOf(now, (current?.updatedAt ?: 0L) + 1)
            val data = Values.complete(Tables.dailyLogs, values + mapOf("updatedAt" to updatedAt), base, now)
            store.put(conn, Tables.dailyLogs, data, SOURCE)
            store.get(conn, Tables.dailyLogs, id)!!.toDailyLogDto()
        }
    }

    // ---- Catalogs ------------------------------------------------------------------------

    fun catalog(): CatalogDto = db.read { conn ->
        val order = "sortOrder, name COLLATE NOCASE"
        CatalogDto(
            containers = store.list(conn, Tables.containers, "deleted = 0", orderBy = order).map { it.toContainerDto() },
            foods = store.list(conn, Tables.foodItems, "deleted = 0", orderBy = "name COLLATE NOCASE").map { it.toFoodDto() },
            tags = store.list(conn, Tables.tags, "deleted = 0", orderBy = order).map { it.toTagDto() },
            medications = store.list(conn, Tables.medicationDefs, "deleted = 0", orderBy = order).map { it.toMedicationDefDto() },
        )
    }

    fun createContainer(input: ContainerInput) = create(Tables.containers, containerValues(input)) { it.toContainerDto() }
    fun updateContainer(id: String, input: ContainerInput) =
        update(Tables.containers, id, input.baseRev, containerValues(input)) { it.toContainerDto() }

    fun createFood(input: FoodInput) = create(Tables.foodItems, foodValues(input)) { it.toFoodDto() }
    fun updateFood(id: String, input: FoodInput) = update(Tables.foodItems, id, input.baseRev, foodValues(input)) { it.toFoodDto() }

    fun createTag(input: TagInput) = create(Tables.tags, tagValues(input)) { it.toTagDto() }
    fun updateTag(id: String, input: TagInput) = update(Tables.tags, id, input.baseRev, tagValues(input)) { it.toTagDto() }

    fun createMedicationDef(input: MedicationDefInput) = create(Tables.medicationDefs, medicationDefValues(input)) { it.toMedicationDefDto() }
    fun updateMedicationDef(id: String, input: MedicationDefInput) =
        update(Tables.medicationDefs, id, input.baseRev, medicationDefValues(input)) { it.toMedicationDefDto() }

    fun history(table: String, id: String): List<ChangeLogDto> {
        val spec = Tables.byName(table) ?: notFound("table $table")
        return db.read { conn ->
            store.history(conn, spec.name, id).map { ChangeLogDto(it.rev, it.op, it.source, it.at, it.snapshot) }
        }
    }

    // ---- Value builders (validation) -----------------------------------------------------

    private fun drinkValues(input: DrinkInput): Row = mapOf(
        "date" to Validation.date(input.date),
        "timestamp" to Validation.timestamp(input.timestamp, "timestamp"),
        "containerId" to input.containerId,
        "volumeMl" to Validation.range(input.volumeMl.toLong(), "volumeMl", 1, 5000),
        "isNight" to input.isNight,
        "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
    )

    private fun mealValues(input: MealInput): Row = mapOf(
        "date" to Validation.date(input.date),
        "timestamp" to Validation.timestamp(input.timestamp, "timestamp"),
        "size" to Validation.oneOf(input.size, "size", Validation.MEAL_SIZES),
        "preparation" to Validation.oneOf(input.preparation, "preparation", Validation.MEAL_PREPARATIONS, nullable = true),
        "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
    )

    private fun mealFoods(input: MealInput): List<String> {
        if (input.foodIds.size > 100) badRequest("validation", "too many foods")
        return input.foodIds.distinct().sorted()
    }

    private fun medicationEntryValues(input: MedicationEntryInput): Row = mapOf(
        "date" to Validation.date(input.date),
        "timestamp" to Validation.timestamp(input.timestamp, "timestamp"),
        "medicationDefId" to input.medicationDefId,
        "dose" to Validation.range(input.dose, "dose", 0.0, 1_000_000.0),
        "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
    )

    private fun dayTagValues(input: DayTagInput): Row = mapOf(
        "date" to Validation.date(input.date),
        "tagId" to input.tagId,
        "timestamp" to input.timestamp?.let { Validation.timestamp(it, "timestamp") },
        "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
    )

    private fun nightValues(input: NightEntryInput): Row = mapOf(
        "date" to Validation.date(input.date),
        "wakeTime" to Validation.timestamp(input.wakeTime, "wakeTime"),
        "drinkVolumeMl" to Validation.range(input.drinkVolumeMl?.toLong(), "drinkVolumeMl", 1, 3000),
        "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
    )

    private fun containerValues(input: ContainerInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", 100, required = true),
        "volumeMl" to Validation.range(input.volumeMl.toLong(), "volumeMl", 1, 5000),
        "sortOrder" to input.sortOrder,
        "isActive" to input.isActive,
    )

    private fun foodValues(input: FoodInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", 100, required = true),
        "category" to Validation.oneOf(input.category, "category", Validation.FOOD_CATEGORIES),
        "isProteinRich" to input.isProteinRich,
        "isHistamineRich" to input.isHistamineRich,
        "isActive" to input.isActive,
        "histamineLevel" to Validation.range(input.histamineLevel?.toLong(), "histamineLevel", 0, 3),
        "isLiberator" to input.isLiberator,
        "isDaoBlocker" to input.isDaoBlocker,
        "tolerance" to Validation.oneOf(input.tolerance, "tolerance", Validation.TOLERANCES),
        "notes" to Validation.text(input.notes, "notes", COMMENT_MAX),
    )

    private fun tagValues(input: TagInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", 100, required = true),
        "category" to Validation.oneOf(input.category, "category", Validation.TAG_CATEGORIES),
        "color" to Validation.text(input.color, "color", 20),
        "sortOrder" to input.sortOrder,
        "isActive" to input.isActive,
    )

    private fun medicationDefValues(input: MedicationDefInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", 100, required = true),
        "unit" to Validation.text(input.unit, "unit", 20, required = true),
        "defaultDose" to Validation.range(input.defaultDose, "defaultDose", 0.0, 1_000_000.0),
        "sortOrder" to input.sortOrder,
        "isActive" to input.isActive,
        "kind" to Validation.oneOf(input.kind, "kind", Validation.MEDICATION_KINDS, nullable = true),
        "asNeeded" to input.asNeeded,
        "brand" to Validation.text(input.brand, "brand", 200),
        "excipients" to Validation.text(input.excipients, "excipients", COMMENT_MAX),
    )

    // ---- Generic helpers -----------------------------------------------------------------

    private fun <T> create(spec: TableSpec, values: Row, foodIds: List<String>? = null, map: (Stored) -> T): T =
        db.write { conn ->
            checkReferences(conn, spec, values, foodIds)
            val now = store.now()
            val id = Ids.newId()
            val data = Values.complete(spec, values + mapOf("id" to id, "createdAt" to now, "updatedAt" to now), null, now)
            store.put(conn, spec, data, SOURCE, foodIds = foodIds)
            map(store.get(conn, spec, id)!!)
        }

    private fun <T> update(
        spec: TableSpec,
        id: String,
        baseRev: Long?,
        values: Row,
        foodIds: List<String>? = null,
        map: (Stored) -> T,
    ): T = db.write { conn ->
        val current = requireCurrent(conn, spec, id, baseRev)
        checkReferences(conn, spec, values, foodIds)
        val now = store.now()
        val updatedAt = maxOf(now, current.updatedAt + 1)
        val data = Values.complete(spec, values + mapOf("updatedAt" to updatedAt), current.data, now)
        store.put(conn, spec, data, SOURCE, foodIds = foodIds)
        map(store.get(conn, spec, id)!!)
    }

    private fun requireCurrent(conn: Connection, spec: TableSpec, id: String, baseRev: Long?): Stored {
        val current = store.get(conn, spec, id)
        if (current == null || current.deleted) notFound("${spec.name}/$id")
        if (baseRev == null) badRequest("base_rev_required", "baseRev is required")
        if (current.rev != baseRev) conflict("stale", "changed in the meantime, reload")
        return current
    }

    private fun checkReferences(conn: Connection, spec: TableSpec, values: Row, foodIds: List<String>?) {
        for (fk in spec.fks) {
            val ref = values[fk.column] as? String ?: continue
            val alive = conn.queryOne("SELECT 1 FROM ${fk.refTable} WHERE id = ? AND deleted = 0", ref) { true } == true
            if (!alive) badRequest("validation", "${fk.column} $ref does not exist")
        }
        foodIds?.forEach { foodId ->
            val alive = conn.queryOne("SELECT 1 FROM food_items WHERE id = ? AND deleted = 0", foodId) { true } == true
            if (!alive) badRequest("validation", "food $foodId does not exist")
        }
    }

    private fun usageCount(conn: Connection, spec: TableSpec, id: String): Long {
        val sql = when (spec) {
            Tables.containers -> "SELECT COUNT(*) FROM drink_entries WHERE deleted = 0 AND containerId = ?"
            Tables.tags -> "SELECT COUNT(*) FROM day_tags WHERE deleted = 0 AND tagId = ?"
            Tables.medicationDefs -> "SELECT COUNT(*) FROM medication_entries WHERE deleted = 0 AND medicationDefId = ?"
            Tables.foodItems ->
                "SELECT COUNT(*) FROM ${Tables.MEAL_FOODS} x JOIN meal_entries m ON m.id = x.mealEntryId WHERE m.deleted = 0 AND x.foodItemId = ?"
            else -> return 0
        }
        return conn.queryOne(sql, id) { it.getLong(1) } ?: 0L
    }

    private fun badType(field: String): Nothing = badRequest("validation", "$field has the wrong type")
}
