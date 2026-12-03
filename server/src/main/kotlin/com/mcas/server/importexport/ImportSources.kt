package com.mcas.server.importexport

import com.mcas.server.db.sql
import com.mcas.core.api.ApiException
import com.mcas.core.store.Row
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.ValueException
import com.mcas.core.store.Values
import com.mcas.core.store.query
import com.mcas.core.store.toMap
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.zip.ZipInputStream

/** Phone data read from a backup: rows per mirror table (only columns the source knows). */
class ImportSource(
    val format: String,
    val tables: Map<String, List<Row>>,
    val mealFoods: Map<String, List<String>>,
    val warnings: List<String>,
) {
    /** Newest change contained in the backup; used to spot accidentally imported old backups. */
    val watermark: Long = tables.values.flatten().maxOfOrNull { row ->
        maxOf((row["updatedAt"] as? Long) ?: 0L, (row["createdAt"] as? Long) ?: 0L)
    } ?: 0L
}

object ImportSources {
    const val FORMAT_APP_DB = "app-db"
    const val FORMAT_APP_CSV = "app-csv"

    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
    private const val MAX_ZIP_ENTRY_BYTES = 256L * 1024 * 1024

    fun read(file: Path): ImportSource {
        val header = Files.newInputStream(file).use { it.readNBytes(16) }
        return when {
            header.size >= 16 && header.contentEquals(SQLITE_MAGIC) -> readAppDb(file)
            header.size >= 4 && header.copyOf(4).contentEquals(ZIP_MAGIC) -> readCsvZip(file)
            else -> invalid("file is neither an MCAS Tracker database backup nor a CSV export")
        }
    }

    fun readAppDb(file: Path): ImportSource {
        val warnings = mutableListOf<String>()
        DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { raw ->
            val conn = raw.sql
            val tables = conn.query("SELECT name FROM sqlite_master WHERE type = 'table'") { it.getString(1) }.toSet()
            if ("flyway_schema_history" in tables) {
                invalid("this is a server backup; restore it under Settings → Backups instead")
            }
            val missing = Tables.app.map { it.name }.filter { it !in tables }
            if (missing.size == Tables.app.size) invalid("no MCAS Tracker tables found")
            if (missing.isNotEmpty()) warnings += "missing tables: ${missing.joinToString()}"

            val data = LinkedHashMap<String, List<Row>>()
            for (spec in Tables.app) {
                if (spec.name !in tables) continue
                val raw = conn.query("SELECT * FROM ${spec.name}") { it.toMap() }
                data[spec.name] = raw.mapNotNull { normalize(spec, it, warnings) }
            }
            val foods = if (Tables.MEAL_FOODS in tables) {
                conn.query("SELECT mealEntryId, foodItemId FROM ${Tables.MEAL_FOODS}") { it.getString(1) to it.getString(2) }
                    .mapNotNull { (meal, food) -> if (meal != null && food != null) meal to food else null }
                    .groupBy({ it.first }, { it.second })
            } else {
                emptyMap()
            }
            return ImportSource(FORMAT_APP_DB, data, foods, warnings)
        }
    }

    fun readCsvZip(file: Path): ImportSource {
        val entries = HashMap<String, String>()
        ZipInputStream(Files.newInputStream(file)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name.substringAfterLast('/')
                if (!name.endsWith(".csv") && name != "metadata.json") continue
                val bytes = zip.readNBytes(MAX_ZIP_ENTRY_BYTES.toInt())
                entries[name] = bytes.toString(Charsets.UTF_8)
            }
        }
        val metadata = entries["metadata.json"] ?: invalid("metadata.json missing (not an MCAS Tracker CSV export)")
        val version = runCatching {
            Json.parseToJsonElement(metadata).jsonObject["version"]!!.jsonPrimitive.content.toInt()
        }.getOrElse { invalid("metadata.json is unreadable") }
        if (version != 1) invalid("unsupported CSV export version $version (supported: 1)")

        val warnings = mutableListOf<String>()
        val data = LinkedHashMap<String, List<Row>>()
        for (spec in Tables.app) {
            val text = entries["${spec.name}.csv"] ?: continue
            val records = Csv.parse(text)
            if (records.isEmpty()) continue
            val header = records.first().map { it.orEmpty() }
            data[spec.name] = records.drop(1).mapNotNull { values ->
                val raw = header.indices.associate { i -> header[i] to values.getOrNull(i) }
                normalize(spec, raw, warnings)
            }
        }
        val foods = entries["${Tables.MEAL_FOODS}.csv"]?.let { text ->
            val records = Csv.parse(text)
            val header = records.firstOrNull()?.map { it.orEmpty() } ?: emptyList()
            val mealIdx = header.indexOf("mealEntryId")
            val foodIdx = header.indexOf("foodItemId")
            if (mealIdx < 0 || foodIdx < 0) {
                warnings += "meal_food_cross_ref.csv has no mealEntryId/foodItemId columns"
                emptyMap()
            } else {
                records.drop(1).mapNotNull { r ->
                    val meal = r.getOrNull(mealIdx)
                    val food = r.getOrNull(foodIdx)
                    if (meal == null || food == null) null else meal to food
                }.groupBy({ it.first }, { it.second })
            }
        }.orEmpty()
        return ImportSource(FORMAT_APP_CSV, data, foods, warnings)
    }

    /** Keeps only known columns, converted to canonical types; rows lacking required data are skipped. */
    private fun normalize(spec: TableSpec, raw: Map<String, Any?>, warnings: MutableList<String>): Row? {
        val out = LinkedHashMap<String, Any?>()
        try {
            for ((name, value) in raw) {
                val col = spec.colByName[name] ?: continue
                out[name] = when {
                    value == null -> if (col.nullable) null else Values.coerce(col, null)
                    value is String && value.isEmpty() && col.nullable -> null
                    else -> Values.coerce(col, value)
                }
            }
            for (required in listOf("id", "createdAt", "updatedAt")) {
                if (out[required] == null) throw ValueException("$required missing")
            }
            if (spec.colByName.containsKey("date") && out["date"] == null) throw ValueException("date missing")
        } catch (e: ValueException) {
            if (warnings.size < 100) warnings += "${spec.name}: row skipped (${e.message})"
            return null
        }
        return out
    }

    private fun invalid(message: String): Nothing = throw ApiException(HttpStatusCode.BadRequest.value, "invalid_import", message)
}
