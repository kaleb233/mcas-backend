package com.mcas.server.importexport

import com.mcas.server.db.Database
import com.mcas.server.db.Meta
import com.mcas.server.db.RowStore
import com.mcas.server.db.Tables
import com.mcas.server.db.query
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExportService(
    private val db: Database,
    private val store: RowStore,
    private val tmpDir: Path,
    private val serverVersion: String,
) {
    /**
     * CSV ZIP in the Android app's export format v1 (same files, headers and value format),
     * so it can be imported into the app again. Deleted rows are left out.
     */
    fun writeAppCsvZip(out: OutputStream) {
        val files = db.read { conn ->
            val result = LinkedHashMap<String, String>()
            for (spec in Tables.app) {
                val header = spec.appCsvHeader ?: continue
                val rows = store.list(conn, spec, "deleted = 0")
                if (rows.isEmpty()) continue
                val text = StringBuilder(Csv.formatRecord(header)).append('\n')
                for (row in rows) {
                    val values = header.map { column ->
                        if (column == "synced") "false" else Csv.formatValue(row.data[column])
                    }
                    text.append(Csv.formatRecord(values)).append('\n')
                }
                result["${spec.name}.csv"] = text.toString()
            }
            val crossRefs = conn.query(
                """
                SELECT x.mealEntryId, x.foodItemId FROM ${Tables.MEAL_FOODS} x
                JOIN meal_entries m ON m.id = x.mealEntryId AND m.deleted = 0
                JOIN food_items f ON f.id = x.foodItemId AND f.deleted = 0
                """.trimIndent(),
            ) { listOf(it.getString(1), it.getString(2)) }
            if (crossRefs.isNotEmpty()) {
                val text = StringBuilder("mealEntryId,foodItemId\n")
                crossRefs.forEach { text.append(Csv.formatRecord(it)).append('\n') }
                result["${Tables.MEAL_FOODS}.csv"] = text.toString()
            }
            result
        }
        ZipOutputStream(out).use { zip ->
            zip.putText("metadata.json", """{"version":1,"exportedAt":"${store.now()}"}""")
            files.forEach { (name, text) -> zip.putText(name, text) }
        }
    }

    /** Everything: a consistent SQLite copy plus CSVs with all server columns for analysis. */
    fun writeFullZip(out: OutputStream) {
        Files.createDirectories(tmpDir)
        val snapshot = Files.createTempFile(tmpDir, "export-", ".db")
        try {
            db.vacuumInto(snapshot)
            val csvFiles = db.read { conn ->
                Tables.all.associate { spec ->
                    val header = spec.colNames + listOf(Meta.REV, Meta.UPDATED_BY, Meta.ORIGIN)
                    val text = StringBuilder(Csv.formatRecord(header)).append('\n')
                    for (row in store.list(conn, spec, "deleted = 0")) {
                        val values = spec.colNames.map { Csv.formatValue(row.data[it]) } +
                            listOf(row.rev.toString(), row.updatedBy, row.origin)
                        text.append(Csv.formatRecord(values)).append('\n')
                    }
                    "csv/${spec.name}.csv" to text.toString()
                } + ("csv/${Tables.MEAL_FOODS}.csv" to buildString {
                    append("mealEntryId,foodItemId\n")
                    conn.query("SELECT mealEntryId, foodItemId FROM ${Tables.MEAL_FOODS}") {
                        Csv.formatRecord(listOf(it.getString(1), it.getString(2)))
                    }.forEach { append(it).append('\n') }
                })
            }
            ZipOutputStream(out).use { zip ->
                val metadata = buildJsonObject {
                    put("format", "mcas-server-export")
                    put("version", 1)
                    put("exportedAt", store.now())
                    put("serverVersion", serverVersion)
                }
                zip.putText("metadata.json", metadata.toString())
                zip.putNextEntry(ZipEntry("mcas.db"))
                Files.copy(snapshot, zip)
                zip.closeEntry()
                csvFiles.forEach { (name, text) -> zip.putText(name, text) }
            }
        } finally {
            Files.deleteIfExists(snapshot)
        }
    }

    private fun ZipOutputStream.putText(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }
}
