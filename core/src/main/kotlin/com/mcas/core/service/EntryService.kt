package com.mcas.core.service

import com.mcas.core.api.badRequest
import com.mcas.core.api.notFound
import com.mcas.core.api.conflict
import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.ErrorCodes
import com.mcas.core.merge.ThreeWayMerge
import com.mcas.core.store.ColType
import com.mcas.core.store.References
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Stored
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.queryOne
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import com.mcas.core.store.Sql
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ChangeLogDto
import com.mcas.core.api.ContainerInput
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.SymptomDefInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TagInput
import com.mcas.core.api.Protocol
import com.mcas.core.api.Protocol.DailyLogFields as DailyLog

/**
 * Web writes. Updates and deletes carry the rev the client last saw (`baseRev`);
 * a mismatch means the row changed meanwhile (other tab, import) and is rejected with 409.
 */
class EntryService(private val db: SqlDatabase, private val store: RowStore) {
    companion object {
        const val SOURCE = "web"
        private const val COMMENT_MAX = Rules.COMMENT_MAX
    }

    private val followers = ArrayList<Pair<Set<TableSpec>, (Sql) -> Unit>>()

    /**
     * Calls [then] whenever a row of one of [tables] was written, inside the same transaction: for what follows from entries
     * of several tables and is stored ([TrialService.holdBack]). For the rows that a phone sends at once see [settle].
     */
    fun follow(tables: Set<TableSpec>, then: (Sql) -> Unit) {
        followers += tables to then
    }

    private fun written(conn: Sql, spec: TableSpec) {
        if (!WriteContext.current.pushed) followers.forEach { (tables, then) -> if (spec in tables) then(conn) }
    }

    /** What follows from rows that belong together, once all of them are written: one alone may tell only half of it. */
    fun settle(conn: Sql) = followers.forEach { (_, then) -> then(conn) }

    // ---- Entries -------------------------------------------------------------------------

    fun createDrink(input: DrinkInput) = create(Tables.drinkEntries, drinkValues(input), id = input.id, createdAt = input.createdAt) { it.toDrinkDto() }
    fun updateDrink(id: String, input: DrinkInput) = update(Tables.drinkEntries, id, input.baseRev, drinkValues(input)) { it.toDrinkDto() }

    fun createMeal(input: MealInput) = create(Tables.mealEntries, mealValues(input), mealFoods(input), id = input.id, createdAt = input.createdAt) { it.toMealDto() }
    fun updateMeal(id: String, input: MealInput) =
        update(Tables.mealEntries, id, input.baseRev, mealValues(input), mealFoods(input)) { it.toMealDto() }

    fun createMedicationEntry(input: MedicationEntryInput) =
        create(Tables.medicationEntries, medicationEntryValues(input), id = input.id, createdAt = input.createdAt) { it.toMedicationEntryDto() }
    fun updateMedicationEntry(id: String, input: MedicationEntryInput) =
        update(Tables.medicationEntries, id, input.baseRev, medicationEntryValues(input)) { it.toMedicationEntryDto() }

    fun createDayTag(input: DayTagInput) = create(Tables.dayTags, dayTagValues(input), id = input.id, createdAt = input.createdAt) { it.toDayTagDto() }
    fun updateDayTag(id: String, input: DayTagInput) = update(Tables.dayTags, id, input.baseRev, dayTagValues(input)) { it.toDayTagDto() }

    fun createNightEntry(input: NightEntryInput) = create(Tables.nightEntries, nightValues(input), id = input.id, createdAt = input.createdAt) { it.toNightEntryDto() }
    fun updateNightEntry(id: String, input: NightEntryInput) =
        update(Tables.nightEntries, id, input.baseRev, nightValues(input)) { it.toNightEntryDto() }

    fun createSymptomEntry(input: SymptomEntryInput) =
        create(Tables.symptomEntries, symptomEntryValues(input), id = input.id, createdAt = input.createdAt) { it.toSymptomEntryDto() }
    fun updateSymptomEntry(id: String, input: SymptomEntryInput) =
        update(Tables.symptomEntries, id, input.baseRev, symptomEntryValues(input)) { it.toSymptomEntryDto() }

    fun createEpisode(input: EpisodeInput) = create(Tables.episodes, episodeValues(input), id = input.id, createdAt = input.createdAt) { it.toEpisodeDto() }
    fun updateEpisode(id: String, input: EpisodeInput) =
        update(Tables.episodes, id, input.baseRev, episodeValues(input)) { it.toEpisodeDto() }

    fun delete(spec: TableSpec, id: String, baseRev: Long?) {
        db.write { conn ->
            if (!startDelete(conn, spec, id, baseRev)) return@write
            if (spec.isCatalog) {
                val uses = References.count(conn, spec, id)
                if (uses > 0) conflict("in_use", "still used by $uses entries; archive it instead")
            }
            detachChildren(conn, spec, id)
            if (spec === Tables.medicationDefs) {
                // Without a phase, which would keep it in use, nobody sees these any more.
                for (note in store.list(conn, Tables.intakeExceptions, "deleted = 0 AND medicationDefId = ?", listOf(id))) {
                    store.tombstone(conn, Tables.intakeExceptions, note.id, WriteContext.current.source)
                }
            }
            store.tombstone(conn, spec, id, WriteContext.current.source)
            written(conn, spec)
        }
    }

    /**
     * Rows that point to a deleted row through an optional link stay; they just lose the link (symptoms,
     * lab values and files of a deleted reaction, files of a deleted challenge, lab values of a deleted
     * report). Only for deletions by the user – the importer tombstones phone rows without this.
     */
    fun detachChildren(conn: Sql, parent: TableSpec, id: String) {
        for (child in Tables.all) {
            for (fk in child.fks) {
                if (fk.refTable != parent.name || child.colByName[fk.column]?.nullable != true) continue
                for (row in store.list(conn, child, "deleted = 0 AND ${fk.column} = ?", listOf(id))) {
                    val data = LinkedHashMap(row.data)
                    data[fk.column] = null
                    data["updatedAt"] = maxOf(store.now(), row.updatedAt + 1)
                    store.put(conn, child, data, WriteContext.current.source)
                }
            }
        }
    }

    // ---- Daily log -----------------------------------------------------------------------

    private val dailyLogFields: Map<String, (JsonPrimitive) -> Any?> = mapOf(
        DailyLog.WEIGHT_MORNING_KG to { v: JsonPrimitive -> Validation.range(v.doubleOrNull ?: badType("weightMorningKg"), "weightMorningKg", Rules.WEIGHT_KG) },
        DailyLog.WEIGHT_EVENING_KG to { v: JsonPrimitive -> Validation.range(v.doubleOrNull ?: badType("weightEveningKg"), "weightEveningKg", Rules.WEIGHT_KG) },
        DailyLog.ENERGY_LEVEL to { v: JsonPrimitive -> Validation.range(v.longOrNull ?: badType("energyLevel"), "energyLevel", Rules.ENERGY) },
        DailyLog.SLEEP_START_TIME to { v: JsonPrimitive -> Validation.timestamp(v.longOrNull ?: badType("sleepStartTime"), "sleepStartTime") },
        DailyLog.FIRST_DRINK_TIME to { v: JsonPrimitive -> Validation.timestamp(v.longOrNull ?: badType("firstDrinkTime"), "firstDrinkTime") },
        DailyLog.URIN_VOLUME_ML to { v: JsonPrimitive -> Validation.range(v.longOrNull ?: badType("urinVolumeMl"), "urinVolumeMl", Rules.URINE_VOLUME_ML) },
        DailyLog.URIN_SG to { v: JsonPrimitive -> Validation.range(v.doubleOrNull ?: badType("urinSG"), "urinSG", Rules.URINE_SG) },
        DailyLog.COMMENT to { v: JsonPrimitive -> Validation.text(if (v.isString) v.content else badType("comment"), "comment", Rules.DAILY_COMMENT_MAX) },
        DailyLog.SYMPTOM_FREE to { v: JsonPrimitive -> v.booleanOrNull ?: badType("symptomFree") },
        DailyLog.THIRST to { v: JsonPrimitive -> Validation.range(v.longOrNull ?: badType("thirst"), "thirst", Rules.DAY_RATING) },
        DailyLog.NIGHT_RATING to { v: JsonPrimitive -> Validation.range(v.longOrNull ?: badType("nightRating"), "nightRating", Rules.DAY_RATING) },
        DailyLog.COMPLAINTS to { v: JsonPrimitive -> Validation.range(v.longOrNull ?: badType("complaints"), "complaints", Rules.DAY_RATING) },
    )

    init {
        check(dailyLogFields.keys == DailyLog.ALL) { "check-in fields differ from core's Protocol.DailyLogFields" }
    }

    /**
     * Sets only the given fields of the day's check-in (JSON null clears a field). With [baseRev] (0: no check-in yet)
     * a check-in changed since then fails with 409, or goes to the context's [Clash]. In merge mode without one the
     * given fields win, as they do without [baseRev].
     */
    fun patchDailyLog(dateRaw: String, patch: JsonObject, baseRev: Long? = null): DailyLogDto {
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
        return db.write { conn -> setDailyLog(conn, date, values, baseRev).toDailyLogDto() }
    }

    /**
     * Sets checked [values] of a day's check-in inside the caller's write transaction, see [patchDailyLog]. Values given
     * [together] are one answer: it does not replace or mix with one that somebody else gave since [baseRev], but what
     * else changed in the check-in does not matter to it.
     */
    fun setDailyLog(conn: Sql, date: String, values: Row, baseRev: Long?, together: Boolean = false): Stored {
        val id = Ids.dailyLogId(date)
        val current = store.get(conn, Tables.dailyLogs, id)
        val context = WriteContext.current
        var changes: Row = values
        // A deleted check-in starts over; only a syncing phone names its deletion.
        val known = current?.takeUnless { it.deleted && !context.revive }
        if (baseRev != null && baseRev != (known?.rev ?: 0L)) {
            if (!context.merge && !together) conflict(ErrorCodes.STALE, "changed in the meantime, reload")
            if (known != null && !known.deleted && (context.clash != null || together)) {
                val seen = if (baseRev == 0L) emptyMap() else {
                    store.snapshotAt(conn, Tables.dailyLogs.name, id, baseRev) ?: conflict(ErrorCodes.STALE, "unknown baseRev, reload")
                }
                if (context.clash != null) {
                    val merged = context.clash.merge(conn, Tables.dailyLogs, seen, known, values)
                    changes = values.keys.associateWith { merged[it] }
                } else if (values.any { (field, value) -> !Values.same(known.data[field], value) && !Values.same(known.data[field], seen[field]) }) {
                    conflict(ErrorCodes.STALE, "answered in the meantime, reload")
                }
            }
        }
        val now = store.now()
        val base: Row = if (current == null || current.deleted) {
            mapOf("id" to id, "date" to date, "createdAt" to (current?.data?.get("createdAt") ?: now))
        } else {
            current.data
        }
        if (context.merge && current != null && !current.deleted && sameContent(Tables.dailyLogs, changes, null, current)) return current
        val updatedAt = maxOf(now, (current?.updatedAt ?: 0L) + 1)
        val data = Values.complete(Tables.dailyLogs, changes + mapOf("updatedAt" to updatedAt), base, now)
        store.put(conn, Tables.dailyLogs, data, context.source)
        return store.get(conn, Tables.dailyLogs, id)!!
    }

    // ---- Catalogs ------------------------------------------------------------------------

    fun catalog(): CatalogDto = db.read { conn ->
        val order = "sortOrder, name COLLATE NOCASE"
        CatalogDto(
            containers = store.list(conn, Tables.containers, "deleted = 0", orderBy = order).map { it.toContainerDto() },
            foods = store.list(conn, Tables.foodItems, "deleted = 0", orderBy = "name COLLATE NOCASE").map { it.toFoodDto() },
            tags = store.list(conn, Tables.tags, "deleted = 0", orderBy = order).map { it.toTagDto() },
            medications = store.list(conn, Tables.medicationDefs, "deleted = 0", orderBy = order).map { it.toMedicationDefDto() },
            symptoms = store.list(conn, Tables.symptomDefs, "deleted = 0", orderBy = "organSystem, sortOrder, COALESCE(name, seedKey) COLLATE NOCASE")
                .map { it.toSymptomDefDto() },
            labTests = store.list(conn, Tables.labTests, "deleted = 0", orderBy = "category, sortOrder, COALESCE(name, seedKey) COLLATE NOCASE")
                .map { it.toLabTestDto() },
            usualMeals = store.list(conn, Tables.usualMeals, "deleted = 0", orderBy = "time, name COLLATE NOCASE, id").map { it.toUsualMealDto() },
        )
    }

    fun createContainer(input: ContainerInput) = create(Tables.containers, containerValues(input), id = input.id, createdAt = input.createdAt) { it.toContainerDto() }
    fun updateContainer(id: String, input: ContainerInput) =
        update(Tables.containers, id, input.baseRev, containerValues(input)) { it.toContainerDto() }

    fun createFood(input: FoodInput) = create(Tables.foodItems, foodValues(input), id = input.id, createdAt = input.createdAt) { it.toFoodDto() }
    fun updateFood(id: String, input: FoodInput) = update(Tables.foodItems, id, input.baseRev, foodValues(input)) { it.toFoodDto() }

    fun createTag(input: TagInput) = create(Tables.tags, tagValues(input), id = input.id, createdAt = input.createdAt) { it.toTagDto() }
    fun updateTag(id: String, input: TagInput) = update(Tables.tags, id, input.baseRev, tagValues(input)) { it.toTagDto() }

    fun createMedicationDef(input: MedicationDefInput) = create(Tables.medicationDefs, medicationDefValues(input), id = input.id, createdAt = input.createdAt) { it.toMedicationDefDto() }
    fun updateMedicationDef(id: String, input: MedicationDefInput) =
        update(Tables.medicationDefs, id, input.baseRev, medicationDefValues(input)) { it.toMedicationDefDto() }

    fun createSymptomDef(input: SymptomDefInput) =
        create(Tables.symptomDefs, symptomDefValues(input, builtIn = false), id = input.id, createdAt = input.createdAt) { it.toSymptomDefDto() }

    fun updateSymptomDef(id: String, input: SymptomDefInput): SymptomDefDto {
        val builtIn = db.read { conn -> store.get(conn, Tables.symptomDefs, id)?.data?.get("seedKey") != null }
        return update(Tables.symptomDefs, id, input.baseRev, symptomDefValues(input, builtIn)) { it.toSymptomDefDto() }
    }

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
        "volumeMl" to Validation.range(input.volumeMl.toLong(), "volumeMl", Rules.DRINK_VOLUME_ML),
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
        if (input.foodIds.size > Rules.MAX_MEAL_FOODS) badRequest("validation", "too many foods")
        return input.foodIds.distinct().sorted()
    }

    private fun medicationEntryValues(input: MedicationEntryInput): Row = mapOf(
        "date" to Validation.date(input.date),
        "timestamp" to Validation.timestamp(input.timestamp, "timestamp"),
        "medicationDefId" to input.medicationDefId,
        "dose" to Validation.range(input.dose, "dose", Rules.DOSE),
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
        "drinkVolumeMl" to Validation.range(input.drinkVolumeMl?.toLong(), "drinkVolumeMl", Rules.NIGHT_DRINK_VOLUME_ML),
        "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
    )

    private fun containerValues(input: ContainerInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", Rules.NAME_MAX, required = true),
        "volumeMl" to Validation.range(input.volumeMl.toLong(), "volumeMl", Rules.CONTAINER_VOLUME_ML),
        "sortOrder" to input.sortOrder,
        "isActive" to input.isActive,
    )

    private fun foodValues(input: FoodInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", Rules.NAME_MAX, required = true),
        "category" to Validation.oneOf(input.category, "category", Validation.FOOD_CATEGORIES),
        "isProteinRich" to input.isProteinRich,
        "isHistamineRich" to input.isHistamineRich,
        "isActive" to input.isActive,
        "histamineLevel" to Validation.range(input.histamineLevel?.toLong(), "histamineLevel", Rules.HISTAMINE_LEVEL),
        "isLiberator" to input.isLiberator,
        "isDaoBlocker" to input.isDaoBlocker,
        "tolerance" to Validation.oneOf(input.tolerance, "tolerance", Validation.TOLERANCES),
        "notes" to Validation.text(input.notes, "notes", COMMENT_MAX),
    )

    private fun tagValues(input: TagInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", Rules.NAME_MAX, required = true),
        "category" to Validation.oneOf(input.category, "category", Validation.TAG_CATEGORIES),
        "color" to Validation.text(input.color, "color", 20),
        "sortOrder" to input.sortOrder,
        "isActive" to input.isActive,
        "symptomDefId" to input.symptomDefId,
    )

    private fun symptomDefValues(input: SymptomDefInput, builtIn: Boolean): Row = mapOf(
        "name" to Validation.text(input.name, "name", Rules.NAME_MAX, required = !builtIn),
        "organSystem" to Validation.oneOf(input.organSystem, "organSystem", Validation.ORGAN_SYSTEMS),
        "sortOrder" to input.sortOrder,
        "isActive" to input.isActive,
    )

    private fun symptomEntryValues(input: SymptomEntryInput): Row = mapOf(
        "date" to Validation.date(input.date),
        "timestamp" to Validation.timestamp(input.timestamp, "timestamp"),
        "timeApprox" to input.timeApprox,
        "symptomDefId" to input.symptomDefId,
        "severity" to Validation.range(input.severity.toLong(), "severity", Rules.SYMPTOM_SEVERITY),
        "durationMin" to Validation.range(input.durationMin?.toLong(), "durationMin", Rules.SYMPTOM_DURATION_MIN),
        "episodeId" to input.episodeId,
        "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
    )

    private fun episodeValues(input: EpisodeInput): Row {
        val start = Validation.timestamp(input.startTime, "startTime")
        val end = input.endTime?.let { Validation.timestamp(it, "endTime") }
        if (end != null && end < start) badRequest("validation", "endTime must not be before startTime")
        if (input.suspectedFoodIds.size > Rules.MAX_SUSPECTS || input.suspectedTagIds.size > Rules.MAX_SUSPECTS) badRequest("validation", "too many suspects")
        return mapOf(
            "date" to Validation.date(input.date),
            "startTime" to start,
            "endTime" to end,
            "grade" to Validation.range(input.grade.toLong(), "grade", Rules.EPISODE_GRADE),
            "suspectedFoodIds" to input.suspectedFoodIds.distinct().sorted(),
            "suspectedTagIds" to input.suspectedTagIds.distinct().sorted(),
            "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
        )
    }

    private fun medicationDefValues(input: MedicationDefInput): Row = mapOf(
        "name" to Validation.text(input.name, "name", Rules.NAME_MAX, required = true),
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

    /**
     * [prepare] runs inside the write transaction before anything is written: it can reject the write
     * (throw) or add values that depend on the current state (the row being updated is passed in).
     * With a client [id], repeating a create returns the existing row before [prepare] runs (ADR 0018).
     */
    fun <T> create(
        spec: TableSpec,
        values: Row,
        foodIds: List<String>? = null,
        prepare: ((Sql, Stored?) -> Row)? = null,
        id: String? = null,
        createdAt: Long? = null,
        map: (Stored) -> T,
    ): T = db.write { conn ->
        existingCreate(conn, spec, values, foodIds, id)?.let { return@write map(it) }
        val all = values + prepare?.invoke(conn, null).orEmpty()
        map(insert(conn, spec, all, foodIds, id, createdAt))
    }

    /** Inserts a new row inside the caller's write transaction (for writes that create several rows at once). */
    fun insert(
        conn: Sql,
        spec: TableSpec,
        values: Row,
        foodIds: List<String>? = null,
        id: String? = null,
        createdAt: Long? = null,
    ): Stored {
        existingCreate(conn, spec, values, foodIds, id)?.let { return it }
        checkReferences(conn, spec, values, foodIds)
        val now = store.now()
        val created = createdAt?.let { Validation.range(it, "createdAt", Rules.TIMESTAMP.first, now + Rules.MAX_CLOCK_SKEW_MS)!! } ?: now
        val rowId = id ?: Ids.newId()
        val data = Values.complete(spec, values + mapOf("id" to rowId, "createdAt" to created, "updatedAt" to maxOf(now, created)), null, now)
        store.put(conn, spec, data, WriteContext.current.source, foodIds = foodIds)
        written(conn, spec)
        return store.get(conn, spec, rowId)!!
    }

    /** A client id that already exists: the same content is a repeated request, other content a conflict. */
    private fun existingCreate(conn: Sql, spec: TableSpec, values: Row, foodIds: List<String>?, id: String?): Stored? {
        if (id == null) return null
        if (!Ids.isValid(id)) badRequest(ErrorCodes.VALIDATION, "id must be a lowercase UUID")
        val existing = store.get(conn, spec, id) ?: return null
        if (existing.deleted) conflict(ErrorCodes.DELETED, "${spec.name}/$id was deleted")
        if (sameContent(spec, values, foodIds, existing)) return existing
        conflict(ErrorCodes.ID_CONFLICT, "${spec.name}/$id exists with other content")
    }

    /** True if [stored] already holds [values] (and [foodIds]); compared as stored, so 2 and 2.0 are equal. */
    private fun sameContent(spec: TableSpec, values: Row, foodIds: List<String>?, stored: Stored): Boolean =
        values.all { (field, value) -> Values.same(coerced(spec, field, value), stored.data[field]) } &&
            (foodIds == null || Values.same(foodIds.distinct().sorted(), stored.foodIds.orEmpty()))

    private fun coerced(spec: TableSpec, field: String, value: Any?): Any? =
        if (value == null) null else spec.colByName[field]?.let { Values.coerce(it, value) } ?: value

    /**
     * Updates a row. A stale [baseRev] fails with 409, except in merge mode (ADR 0018): then the request is merged
     * field by field with the changes made since [baseRev] – one-sided changes win, changes on both sides go to the
     * newer edit (or to the context's [Clash]), id lists merge as sets. Tables with rules across rows ([prepare])
     * never merge. In merge mode an update that changes nothing writes nothing. A deleted row stays deleted, except
     * in the sync ([comesBack]).
     */
    fun <T> update(
        spec: TableSpec,
        id: String,
        baseRev: Long?,
        values: Row,
        foodIds: List<String>? = null,
        prepare: ((Sql, Stored?) -> Row)? = null,
        map: (Stored) -> T,
    ): T = db.write { conn -> map(change(conn, spec, id, baseRev, values, foodIds, prepare)) }

    /**
     * [update] inside the caller's write transaction. [follows] gets the row as it will be, merged if it has to be, and adds
     * what follows from it; it can reject the write, too.
     */
    fun change(
        conn: Sql,
        spec: TableSpec,
        id: String,
        baseRev: Long?,
        values: Row,
        foodIds: List<String>? = null,
        prepare: ((Sql, Stored?) -> Row)? = null,
        follows: ((Row) -> Row)? = null,
    ): Stored {
        val context = WriteContext.current
        val current = store.get(conn, spec, id)
        if (current == null || (current.deleted && !comesBack(conn, spec, current, baseRev))) {
            if (context.merge && current != null) conflict(ErrorCodes.DELETED, "${spec.name}/$id was deleted")
            notFound("${spec.name}/$id")
        }
        if (baseRev == null) badRequest(ErrorCodes.BASE_REV_REQUIRED, "baseRev is required")
        var target = values
        var targetFoods = foodIds
        if (current.rev != baseRev) {
            if (!context.merge || prepare != null) conflict(ErrorCodes.STALE, "changed in the meantime, reload")
            val base = store.snapshotAt(conn, spec.name, id, baseRev) ?: conflict(ErrorCodes.STALE, "unknown baseRev, reload")
            val (merged, mergedFoods) = context.clash?.let { ask(conn, it, spec, base, current, values, foodIds) }
                ?: merge(spec, base, current, values, foodIds, context.editedAt(store.now()))
            checkMergedRow(spec, current.data + merged)
            target = merged
            targetFoods = mergedFoods
        }
        val all = target + prepare?.invoke(conn, current).orEmpty() + follows?.invoke(current.data + target).orEmpty()
        if (context.merge && sameContent(spec, all, targetFoods, current)) return current
        checkReferences(conn, spec, all, targetFoods, previous = current.data.takeUnless { current.deleted })
        val now = store.now()
        val updatedAt = maxOf(now, current.updatedAt + 1)
        val data = Values.complete(spec, all + mapOf("updatedAt" to updatedAt), current.data, now)
        store.put(conn, spec, data, context.source, foodIds = targetFoods)
        written(conn, spec)
        return store.get(conn, spec, id)!!
    }

    /**
     * Whether an edit brings a deleted row back (ADR 0022): when a syncing phone names the rev of the deletion, because
     * the person chose to keep the row, or when the server deleted it while the person was editing it on the phone.
     */
    private fun comesBack(conn: Sql, spec: TableSpec, current: Stored, baseRev: Long?): Boolean {
        val context = WriteContext.current
        return (context.revive && current.rev == baseRev) || context.clash?.returns(conn, spec, current) == true
    }

    private fun merge(spec: TableSpec, base: Row, current: Stored, values: Row, foodIds: List<String>?, editedAt: Long): Pair<Row, List<String>?> {
        val incoming = values.mapValues { (field, value) -> coerced(spec, field, value) }
        val result = ThreeWayMerge.merge(base, current.data, incoming, editedAt, current.updatedAt)
        val merged = LinkedHashMap<String, Any?>()
        for (field in values.keys) merged[field] = result.merged[field]
        val conflicts = result.conflicts.toMutableList()
        for (col in spec.cols) {
            if (col.type != ColType.JSON_LIST || col.name !in values) continue
            merged[col.name] = ThreeWayMerge.mergeSets(base[col.name].asIds(), current.data[col.name].asIds().orEmpty(), incoming[col.name].asIds().orEmpty())
            conflicts -= col.name
        }
        val mergedFoods = foodIds?.let { ThreeWayMerge.mergeSets(base[Tables.FOOD_IDS].asIds(), current.foodIds.orEmpty(), it) }
        WriteContext.current.conflicts += conflicts
        return merged to mergedFoods
    }

    /** The merge of a phone that syncs: [clash] decides and asks the person where both sides changed the same. */
    private fun ask(conn: Sql, clash: Clash, spec: TableSpec, base: Row, current: Stored, values: Row, foodIds: List<String>?): Pair<Row, List<String>?> {
        val incoming = LinkedHashMap(values.mapValues { (field, value) -> coerced(spec, field, value) })
        if (foodIds != null) incoming[Tables.FOOD_IDS] = foodIds
        val merged = clash.merge(conn, spec, base, current, incoming)
        return values.keys.associateWith { merged[it] } to foodIds?.let { merged[Tables.FOOD_IDS].asIds().orEmpty() }
    }

    private fun Any?.asIds(): List<String>? = (this as? List<*>)?.map { it.toString() }

    /** Rules between fields of one row, which a merge of two valid versions could break. */
    private fun checkMergedRow(spec: TableSpec, row: Row) {
        fun long(field: String) = (row[field] as Number?)?.toLong()
        when (spec) {
            Tables.episodes -> {
                val end = long("endTime")
                if (end != null && end < long("startTime")!!) badRequest(ErrorCodes.VALIDATION, "endTime must not be before startTime")
            }
            Tables.vitalEntries -> {
                VitalService.checkValues(long("heartRate")?.toInt(), long("systolic")?.toInt(), long("diastolic")?.toInt(), long("spo2")?.toInt())
                if (row["heartRate"] == null && row["systolic"] == null && row["spo2"] == null) {
                    badRequest(ErrorCodes.VALIDATION, "at least one of pulse, blood pressure or SpO2 is required")
                }
            }
            Tables.labResults -> {
                if (row["value"] == null && row["valueText"] == null) badRequest(ErrorCodes.VALIDATION, "value or valueText is required")
                if (row["comparator"] != null && row["value"] == null) badRequest(ErrorCodes.VALIDATION, "a comparator needs a value")
                val low = (row["refLow"] as Number?)?.toDouble()
                val high = (row["refHigh"] as Number?)?.toDouble()
                if (low != null && high != null && low > high) badRequest(ErrorCodes.VALIDATION, "refLow must not be above refHigh")
            }
            Tables.standTests -> {
                if (row["status"] == "ABORTED" && row["abortReason"] == null) badRequest(ErrorCodes.VALIDATION, "abortReason is required for an aborted test")
            }
            Tables.trials -> TrialService.checkRow(row)
        }
    }

    fun requireCurrent(conn: Sql, spec: TableSpec, id: String, baseRev: Long?): Stored {
        val current = store.get(conn, spec, id)
        if (current == null || current.deleted) notFound("${spec.name}/$id")
        if (baseRev == null) badRequest("base_rev_required", "baseRev is required")
        if (current.rev != baseRev) conflict("stale", "changed in the meantime, reload")
        return current
    }

    /**
     * Checks a delete. In merge mode a row that is already deleted needs nothing more (false), and a delete wins
     * over changes made since [baseRev] (reported as [Protocol.DELETED_AFTER_CHANGE]).
     */
    fun startDelete(conn: Sql, spec: TableSpec, id: String, baseRev: Long?): Boolean {
        val context = WriteContext.current
        if (!context.merge) {
            requireCurrent(conn, spec, id, baseRev)
            return true
        }
        val current = store.get(conn, spec, id) ?: notFound("${spec.name}/$id")
        if (current.deleted) return false
        if (baseRev == null) badRequest(ErrorCodes.BASE_REV_REQUIRED, "baseRev is required")
        if (current.rev != baseRev) {
            context.conflicts += Protocol.DELETED_AFTER_CHANGE
            context.clash?.deleting(conn, spec, store.snapshotAt(conn, spec.name, id, baseRev), current)
        }
        return true
    }

    /**
     * References must point to live rows. Of a live row's suspect lists, and of its link to a reaction, only what is
     * not already in [previous] is checked: on a phone that syncs the reaction may be deleted while the person still
     * has to confirm that.
     */
    private fun checkReferences(conn: Sql, spec: TableSpec, values: Row, foodIds: List<String>?, previous: Row? = null) {
        for (fk in spec.fks) {
            val ref = values[fk.column] as? String ?: continue
            if (fk.refTable == Tables.episodes.name && ref == previous?.get(fk.column)) continue
            val alive = conn.queryOne("SELECT 1 FROM ${fk.refTable} WHERE id = ? AND deleted = 0", ref) { true } == true
            if (!alive) badRequest("validation", "${fk.column} $ref does not exist")
        }
        foodIds?.forEach { foodId ->
            val alive = conn.queryOne("SELECT 1 FROM food_items WHERE id = ? AND deleted = 0", foodId) { true } == true
            if (!alive) badRequest("validation", "food $foodId does not exist")
        }
        val listRefs = mapOf(Tables.FOOD_IDS to "food_items", "suspectedFoodIds" to "food_items", "suspectedTagIds" to "tags")
        for ((column, table) in listRefs) {
            @Suppress("UNCHECKED_CAST")
            val ids = values[column] as? List<String> ?: continue
            val known = (previous?.get(column) as? List<*>)?.map { it.toString() }?.toSet().orEmpty()
            for (ref in ids.filterNot { it in known }) {
                val alive = conn.queryOne("SELECT 1 FROM $table WHERE id = ? AND deleted = 0", ref) { true } == true
                if (!alive) badRequest("validation", "$column: $ref does not exist")
            }
        }
    }

    private fun badType(field: String): Nothing = badRequest("validation", "$field has the wrong type")
}
