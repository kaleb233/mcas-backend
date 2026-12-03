package com.mcas.server.importexport

import com.mcas.server.db.Database
import com.mcas.core.store.string
import com.mcas.core.store.Meta
import com.mcas.core.store.RowStore
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.server.files.FileStore
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExportService(
    private val db: Database,
    private val store: RowStore,
    private val tmpDir: Path,
    private val serverVersion: String,
    private val files: FileStore,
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

    /**
     * Everything: a consistent SQLite copy, CSVs with all server columns for analysis, and the files of
     * live attachments under files/<aa>/<sha256> – the layout of the data directory, so unpacking
     * restores them. Files are read after the database lock is released and stored uncompressed.
     */
    fun writeFullZip(out: OutputStream) {
        Files.createDirectories(tmpDir)
        val snapshot = Files.createTempFile(tmpDir, "export-", ".db")
        try {
            db.vacuumInto(snapshot)
            val hashes = db.read { conn ->
                conn.query("SELECT DISTINCT sha256 FROM attachments WHERE deleted = 0 ORDER BY sha256") { it.string(1) }
                    .filter(FileStore::isValid)
            }
            val (present, missing) = hashes.partition(files::exists)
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
                    put("files", present.size)
                    put("missingFiles", JsonArray(missing.map(::JsonPrimitive)))
                }
                zip.putText("metadata.json", metadata.toString())
                zip.putNextEntry(ZipEntry("mcas.db"))
                Files.copy(snapshot, zip)
                zip.closeEntry()
                csvFiles.forEach { (name, text) -> zip.putText(name, text) }
                zip.setLevel(Deflater.NO_COMPRESSION)
                for (sha in present) {
                    val file = files.path(sha)
                    if (!Files.isRegularFile(file)) continue
                    zip.putNextEntry(ZipEntry("files/${sha.substring(0, 2)}/$sha"))
                    Files.copy(file, zip)
                    zip.closeEntry()
                }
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
