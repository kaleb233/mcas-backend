package com.mcas.server.importexport

import com.mcas.server.api.ApiException
import com.mcas.core.api.ImportConflictDto
import com.mcas.core.api.ImportReportDto
import com.mcas.core.api.TableImportStatsDto
import com.mcas.server.backup.BackupService
import com.mcas.server.db.Database
import com.mcas.server.db.Ids
import com.mcas.server.db.Row
import com.mcas.server.db.RowStore
import com.mcas.server.db.SettingsStore
import com.mcas.server.db.Stored
import com.mcas.server.db.TableSpec
import com.mcas.server.db.Tables
import com.mcas.server.db.ValueException
import com.mcas.server.db.Values
import com.mcas.server.db.exec
import com.mcas.server.db.query
import com.mcas.server.db.queryOne
import com.mcas.core.merge.ThreeWayMerge
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.nio.file.Path
import java.sql.Connection
import java.util.Locale

enum class ImportMode { MERGE, REPLACE, ADD }

/**
 * Brings a phone backup into the server.
 *
 * MERGE reconciles three ways against `import_base` (the phone state seen at the last import):
 * web edits survive, phone edits arrive, rows that disappeared from the phone are tombstoned
 * unless they were changed on the web meanwhile. REPLACE makes the server equal to the backup.
 * ADD only inserts rows the server does not know yet (e.g. old records converted to the app format).
 */
class ImportService(
    private val db: Database,
    private val store: RowStore,
    private val backups: BackupService?,
) {
    companion object {
        const val SOURCE = "import"
        private const val MAX_CONFLICTS = 500
        private const val MAX_WARNINGS = 200
    }

    private class Stats {
        var inserted = 0
        var updated = 0
        var unchanged = 0
        var deleted = 0
        var skipped = 0
    }

    fun import(file: Path, mode: ImportMode, force: Boolean = false): ImportReportDto {
        val source = ImportSources.read(file)
        db.read { conn -> checkNotOlder(conn, source, mode, force) }
        val safety = backups?.create("pre-import")?.name
        return db.write { conn ->
            checkNotOlder(conn, source, mode, force)
            val report = if (mode == ImportMode.ADD) add(conn, source) else apply(conn, source, mode)
            report.copy(preImportBackup = safety)
        }
    }

    private fun checkNotOlder(conn: Connection, source: ImportSource, mode: ImportMode, force: Boolean) {
        if (mode != ImportMode.MERGE || force) return
        val last = SettingsStore.get(conn, SettingsStore.LAST_IMPORT_BACKUP_TIME)?.toLongOrNull() ?: return
        var olderRows = 0
        for (spec in Tables.app) {
            for (row in source.tables[spec.name].orEmpty()) {
                val id = canonicalId(spec, row) ?: continue
                val base = loadBase(conn, spec.name, id) ?: continue
                val baseUpdated = (base["updatedAt"] as? Long) ?: continue
                if ((row["updatedAt"] as Long) < baseUpdated) olderRows++
            }
        }
        if (source.watermark < last || olderRows > 0) {
            throw ApiException(
                HttpStatusCode.Conflict,
                "backup_older",
                "the backup looks older than the last imported one",
                buildJsonObject {
                    put("backupTime", source.watermark)
                    put("lastImportBackupTime", last)
                    put("olderRows", olderRows)
                },
            )
        }
    }

    private fun apply(conn: Connection, source: ImportSource, mode: ImportMode): ImportReportDto {
        val warnings = source.warnings.toMutableList()
        val conflicts = mutableListOf<ImportConflictDto>()
        val statsByTable = LinkedHashMap<String, Stats>()

        val incomingIds: Map<String, Set<String>> = Tables.app.associate { spec ->
            spec.name to source.tables[spec.name].orEmpty().mapNotNull { canonicalId(spec, it) }.toSet()
        }

        for (spec in Tables.app) {
            val stats = Stats()
            statsByTable[spec.name] = stats
            val seen = HashSet<String>()
            for (raw in dedupe(spec, source.tables[spec.name].orEmpty())) {
                val incoming = withCanonicalId(spec, raw)
                val id = incoming["id"] as String
                val checked = checkReferences(conn, spec, incoming, incomingIds, warnings)
                if (checked == null) {
                    stats.skipped++
                    continue
                }
                seen += id
                val foods = if (spec === Tables.mealEntries) {
                    source.mealFoods[raw["id"] as String].orEmpty()
                        .filter { foodExists(conn, it, incomingIds) }
                        .distinct().sorted()
                } else {
                    null
                }
                try {
                    applyRow(conn, spec, checked, foods, mode, stats, conflicts)
                } catch (e: ValueException) {
                    stats.skipped++
                    seen -= id
                    if (warnings.size < MAX_WARNINGS) warnings += "${spec.name}/$id skipped (${e.message})"
                    continue
                }
                saveBase(conn, spec.name, id, checked, foods)
            }
            handleMissingRows(conn, spec, seen, mode, stats, conflicts)
        }
        resurrectReferencedParents(conn, warnings)

        val watermark = source.watermark
        val previous = SettingsStore.get(conn, SettingsStore.LAST_IMPORT_BACKUP_TIME)?.toLongOrNull() ?: 0L
        val newMark = if (mode == ImportMode.REPLACE) watermark else maxOf(previous, watermark)
        SettingsStore.put(conn, SettingsStore.LAST_IMPORT_BACKUP_TIME, newMark.toString())
        SettingsStore.put(conn, SettingsStore.LAST_IMPORT_AT, store.now().toString())

        return ImportReportDto(
            format = source.format,
            mode = mode.name.lowercase(),
            backupTime = watermark,
            tables = statsByTable.map { (table, s) ->
                TableImportStatsDto(table, s.inserted, s.updated, s.unchanged, s.deleted, s.skipped)
            },
            conflicts = conflicts.take(MAX_CONFLICTS),
            warnings = warnings.take(MAX_WARNINGS),
            preImportBackup = null,
        )
    }

    /**
     * Inserts unknown rows and leaves everything else alone. It neither reads nor writes `import_base`
     * or the backup watermark: the added rows are not phone rows, so a later MERGE must not treat them
     * as deleted on the phone, and the next phone backup must not look older. Catalog rows are matched
     * by name, so a converted file reuses foods, tags, containers and medications that already exist.
     */
    private fun add(conn: Connection, source: ImportSource): ImportReportDto {
        val warnings = source.warnings.toMutableList()
        val statsByTable = LinkedHashMap<String, Stats>()
        val remapped = HashMap<String, MutableMap<String, String>>()
        val now = store.now()

        for (spec in Tables.app) {
            val stats = Stats()
            statsByTable[spec.name] = stats
            val byName = if (spec.isCatalog) liveByName(conn, spec) else null
            for (raw in dedupe(spec, source.tables[spec.name].orEmpty())) {
                val incoming = remapReferences(spec, withCanonicalId(spec, raw), remapped)
                val id = incoming["id"] as String
                if (store.get(conn, spec, id) != null) {
                    stats.unchanged++
                    continue
                }
                val sameName = byName?.get(catalogKey(spec, incoming))
                if (sameName != null) {
                    remapped.getOrPut(spec.name) { HashMap() }[id] = sameName
                    stats.unchanged++
                    continue
                }
                val checked = checkReferences(conn, spec, incoming, emptyMap(), warnings)
                if (checked == null) {
                    stats.skipped++
                    continue
                }
                val foods = if (spec === Tables.mealEntries) {
                    source.mealFoods[raw["id"] as String].orEmpty()
                        .map { remapped[Tables.foodItems.name]?.get(it) ?: it }
                        .filter { foodExists(conn, it, emptyMap()) }
                        .distinct().sorted()
                } else {
                    null
                }
                try {
                    store.put(conn, spec, Values.complete(spec, checked, null, now), SOURCE, foodIds = foods)
                } catch (e: ValueException) {
                    stats.skipped++
                    if (warnings.size < MAX_WARNINGS) warnings += "${spec.name}/$id skipped (${e.message})"
                    continue
                }
                stats.inserted++
                byName?.put(catalogKey(spec, checked), id)
            }
        }
        resurrectReferencedParents(conn, warnings)
        SettingsStore.put(conn, SettingsStore.LAST_IMPORT_AT, now.toString())

        return ImportReportDto(
            format = source.format,
            mode = ImportMode.ADD.name.lowercase(),
            backupTime = source.watermark,
            tables = statsByTable.map { (table, s) ->
                TableImportStatsDto(table, s.inserted, s.updated, s.unchanged, s.deleted, s.skipped)
            },
            conflicts = emptyList(),
            warnings = warnings.take(MAX_WARNINGS),
            preImportBackup = null,
        )
    }

    private fun remapReferences(spec: TableSpec, row: Row, remapped: Map<String, Map<String, String>>): Row {
        var out = row
        for (fk in spec.fks) {
            val ref = row[fk.column] as? String ?: continue
            val target = remapped[fk.refTable]?.get(ref) ?: continue
            out = LinkedHashMap(out).apply { put(fk.column, target) }
        }
        return out
    }

    /** Containers also need the same volume: "Glas" with 200 ml and with 300 ml are different. */
    private fun catalogKey(spec: TableSpec, row: Row): String {
        val name = (row["name"] as? String).orEmpty().trim().lowercase(Locale.ROOT)
        return if (spec === Tables.containers) "$name|${row["volumeMl"]}" else name
    }

    private fun liveByName(conn: Connection, spec: TableSpec): MutableMap<String, String> {
        val rows = conn.query("SELECT * FROM ${spec.name} WHERE deleted = 0 ORDER BY createdAt") { rs ->
            val volume = if (spec === Tables.containers) rs.getLong("volumeMl") else null
            mapOf("id" to rs.getString("id"), "name" to rs.getString("name"), "volumeMl" to volume)
        }
        val out = HashMap<String, String>()
        for (row in rows) out.putIfAbsent(catalogKey(spec, row), row["id"] as String)
        return out
    }

    private fun applyRow(
        conn: Connection,
        spec: TableSpec,
        incoming: Row,
        foods: List<String>?,
        mode: ImportMode,
        stats: Stats,
        conflicts: MutableList<ImportConflictDto>,
    ) {
        val id = incoming["id"] as String
        val now = store.now()
        val server = store.get(conn, spec, id)
        if (server == null) {
            store.put(conn, spec, Values.complete(spec, incoming, null, now), SOURCE, foodIds = foods)
            stats.inserted++
            return
        }
        val incomingUpdatedAt = incoming["updatedAt"] as Long

        if (mode == ImportMode.REPLACE) {
            val data = Values.complete(spec, incoming, server.data, now)
            val changed = server.deleted || differs(spec, data, server.data) || (foods != null && foods != server.foodIds)
            if (changed) {
                store.put(conn, spec, data, SOURCE, foodIds = foods)
                stats.updated++
            } else {
                stats.unchanged++
            }
            return
        }

        val base = loadBase(conn, spec.name, id)
        if (server.deleted) {
            val phoneChanged = base == null || ThreeWayMerge.changedSince(base, incoming, incoming.keys)
            if (phoneChanged && incomingUpdatedAt > server.updatedAt) {
                store.put(conn, spec, Values.complete(spec, incoming, server.data, now), SOURCE, foodIds = foods)
                stats.updated++
                conflicts += ImportConflictDto(spec.name, id, "restored_deleted_on_server", emptyList())
            } else {
                stats.unchanged++
            }
            return
        }

        val result = ThreeWayMerge.merge(base, server.data, incoming, incomingUpdatedAt, server.updatedAt)
        val mergedFoods = if (foods != null) {
            @Suppress("UNCHECKED_CAST")
            val baseFoods = base?.get(Tables.FOOD_IDS) as? List<String>
            ThreeWayMerge.mergeSets(baseFoods, server.foodIds.orEmpty(), foods)
        } else {
            null
        }
        val foodsChanged = mergedFoods != null && mergedFoods != server.foodIds
        if (result.changed || foodsChanged) {
            val data = LinkedHashMap(result.merged)
            if (!result.changed) data["updatedAt"] = maxOf(incomingUpdatedAt, server.updatedAt)
            store.put(conn, spec, Values.complete(spec, data, server.data, now), SOURCE, foodIds = mergedFoods)
            stats.updated++
        } else {
            stats.unchanged++
        }
        if (result.conflicts.isNotEmpty()) {
            conflicts += ImportConflictDto(spec.name, id, "changed_on_both_sides", result.conflicts)
        }
    }

    private fun handleMissingRows(
        conn: Connection,
        spec: TableSpec,
        seen: Set<String>,
        mode: ImportMode,
        stats: Stats,
        conflicts: MutableList<ImportConflictDto>,
    ) {
        val baseIds = conn.query("SELECT rowId FROM import_base WHERE tbl = ?", spec.name) { it.getString(1) }.toSet()
        if (mode == ImportMode.REPLACE) {
            for (id in store.ids(conn, spec, includeDeleted = false) - seen) {
                store.tombstone(conn, spec, id, SOURCE)
                stats.deleted++
            }
            for (id in baseIds - seen) deleteBase(conn, spec.name, id)
            return
        }
        for (id in baseIds - seen) {
            val server = store.get(conn, spec, id)
            val base = loadBase(conn, spec.name, id)
            if (server != null && !server.deleted && base != null) {
                val editedOnServer = ThreeWayMerge.changedSince(base, server.data, base.keys.filter { it in spec.colByName })
                if (editedOnServer) {
                    conflicts += ImportConflictDto(spec.name, id, "deleted_on_phone_changed_on_server", emptyList())
                } else {
                    store.tombstone(conn, spec, id, SOURCE)
                    stats.deleted++
                }
            }
            deleteBase(conn, spec.name, id)
        }
    }

    /** A child that stays alive keeps its catalog parent: tombstoned parents come back archived. */
    private fun resurrectReferencedParents(conn: Connection, warnings: MutableList<String>) {
        val refs = listOf(
            Triple(Tables.containers, "SELECT DISTINCT containerId FROM drink_entries WHERE deleted = 0 AND containerId IS NOT NULL", true),
            Triple(Tables.tags, "SELECT DISTINCT tagId FROM day_tags WHERE deleted = 0", true),
            Triple(Tables.medicationDefs, "SELECT DISTINCT medicationDefId FROM medication_entries WHERE deleted = 0", true),
            Triple(
                Tables.foodItems,
                "SELECT DISTINCT x.foodItemId FROM ${Tables.MEAL_FOODS} x JOIN meal_entries m ON m.id = x.mealEntryId WHERE m.deleted = 0",
                true,
            ),
            Triple(Tables.medicationDefs, "SELECT DISTINCT medicationDefId FROM medication_schedules WHERE deleted = 0", true),
            Triple(Tables.foodItems, "SELECT DISTINCT foodItemId FROM food_challenges WHERE deleted = 0", true),
            Triple(Tables.foodItems, "SELECT DISTINCT j.value FROM episodes e, json_each(e.suspectedFoodIds) j WHERE e.deleted = 0", true),
            Triple(Tables.tags, "SELECT DISTINCT j.value FROM episodes e, json_each(e.suspectedTagIds) j WHERE e.deleted = 0", true),
        )
        for ((parent, sql, _) in refs) {
            for (parentId in conn.query(sql) { it.getString(1) }) {
                val stored = store.get(conn, parent, parentId) ?: continue
                if (!stored.deleted) continue
                val data = LinkedHashMap(stored.data)
                if (parent.colByName.containsKey("isActive")) data["isActive"] = false
                data["updatedAt"] = store.now()
                store.put(conn, parent, data, SOURCE, deleted = false)
                if (warnings.size < MAX_WARNINGS) warnings += "${parent.name}/$parentId restored as archived (still referenced)"
            }
        }
    }

    private fun checkReferences(
        conn: Connection,
        spec: TableSpec,
        row: Row,
        incomingIds: Map<String, Set<String>>,
        warnings: MutableList<String>,
    ): Row? {
        var out = row
        for (fk in spec.fks) {
            val ref = row[fk.column] as? String ?: continue
            val exists = ref in incomingIds[fk.refTable].orEmpty() ||
                conn.queryOne("SELECT 1 FROM ${fk.refTable} WHERE id = ?", ref) { true } == true
            if (exists) continue
            if (spec.colByName.getValue(fk.column).nullable) {
                out = LinkedHashMap(out).apply { put(fk.column, null) }
                if (warnings.size < MAX_WARNINGS) warnings += "${spec.name}/${row["id"]}: unknown ${fk.column} removed"
            } else {
                if (warnings.size < MAX_WARNINGS) warnings += "${spec.name}/${row["id"]} skipped: ${fk.refTable}/$ref missing"
                return null
            }
        }
        return out
    }

    private fun foodExists(conn: Connection, foodId: String, incomingIds: Map<String, Set<String>>): Boolean =
        foodId in incomingIds[Tables.foodItems.name].orEmpty() ||
            conn.queryOne("SELECT 1 FROM food_items WHERE id = ?", foodId) { true } == true

    /** daily_logs are identified by date: the id is always derived from it. */
    private fun canonicalId(spec: TableSpec, row: Row): String? =
        if (spec === Tables.dailyLogs) (row["date"] as? String)?.let(Ids::dailyLogId) else row["id"] as? String

    private fun withCanonicalId(spec: TableSpec, row: Row): Row {
        if (spec !== Tables.dailyLogs) return row
        return LinkedHashMap(row).apply { put("id", Ids.dailyLogId(row["date"] as String)) }
    }

    /** Within one backup an id (or date for daily logs) can only appear once: keep the newest. */
    private fun dedupe(spec: TableSpec, rows: List<Row>): List<Row> =
        rows.groupBy { canonicalId(spec, it) }
            .filterKeys { it != null }
            .values
            .map { group -> group.maxBy { it["updatedAt"] as Long } }

    private fun differs(spec: TableSpec, a: Row, b: Row): Boolean =
        spec.colNames.any { !Values.same(a[it], b[it]) }

    private fun loadBase(conn: Connection, table: String, id: String): Row? =
        conn.queryOne("SELECT snapshot FROM import_base WHERE tbl = ? AND rowId = ?", table, id) {
            Values.jsonToRow(Json.parseToJsonElement(it.getString(1)).jsonObject)
        }

    private fun saveBase(conn: Connection, table: String, id: String, row: Row, foods: List<String>?) {
        val snapshot = LinkedHashMap(row)
        if (foods != null) snapshot[Tables.FOOD_IDS] = foods
        conn.exec(
            """
            INSERT INTO import_base (tbl, rowId, snapshot) VALUES (?, ?, ?)
            ON CONFLICT(tbl, rowId) DO UPDATE SET snapshot = excluded.snapshot
            """.trimIndent(),
            table, id, Values.rowToJson(snapshot).toString(),
        )
    }

    private fun deleteBase(conn: Connection, table: String, id: String) {
        conn.exec("DELETE FROM import_base WHERE tbl = ? AND rowId = ?", table, id)
    }

    @Suppress("unused")
    private fun Stored.isLive() = !deleted
}
