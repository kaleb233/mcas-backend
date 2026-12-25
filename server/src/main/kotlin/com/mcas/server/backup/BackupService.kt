package com.mcas.server.backup

import com.mcas.server.db.sql
import com.mcas.core.store.Sql
import com.mcas.core.api.ApiException
import com.mcas.core.api.BackupDto
import com.mcas.core.api.notFound
import com.mcas.server.db.Database
import com.mcas.server.db.Ids
import com.mcas.server.db.SettingsStore
import com.mcas.core.store.query
import io.ktor.http.HttpStatusCode
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.DriverManager
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * Database snapshots via VACUUM INTO. Scheduled backups ("auto") follow a 14 daily /
 * 8 weekly / 12 monthly retention; manual and safety backups keep the newest 20.
 */
class BackupService(
    private val db: Database,
    private val dir: Path,
    private val zone: ZoneId,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Runs in the first write after a restore, e.g. to add seeds an older backup does not have yet. */
    private val afterRestore: (Sql) -> Unit = {},
    /** Captures state that must survive a restore (paired devices) and returns how to put it back. */
    private val preserve: (Sql) -> (Sql) -> Unit = { {} },
    /** After a restore has completed (live updates tell clients to reload). */
    private val restored: () -> Unit = {},
) {
    private val log = LoggerFactory.getLogger(BackupService::class.java)
    private val stampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    private val namePattern = Regex("""^mcas-(\d{8}-\d{6})-(auto|manual|pre-import|pre-restore|pre-sync|pre-update)\.db$""")

    /**
     * `pre-sync`: before a phone with its own database sends its data for the first time (ADR 0022).
     * `pre-update`: before a new version changes the schema ([beforeUpdate]).
     */
    val kinds = setOf("auto", "manual", "pre-import", "pre-restore", "pre-sync", "pre-update")

    @Synchronized
    fun create(kind: String): BackupDto {
        require(kind in kinds) { "unknown backup kind $kind" }
        Files.createDirectories(dir)
        // Left by a server that was stopped while it wrote one.
        dir.listDirectoryEntries("mcas-*.db$PARTIAL").forEach(Files::deleteIfExists)
        var time = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock()), zone)
        var target: Path
        do {
            target = dir.resolve("mcas-${stampFormat.format(time)}-$kind.db")
            time = time.plusSeconds(1)
        } while (Files.exists(target))
        // It gets its name once it is complete: a copy that broke off would look like a backup.
        val partial = target.resolveSibling(target.name + PARTIAL)
        try {
            db.vacuumInto(partial)
            Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(partial)
        }
        log.info("Backup created: {}", target.name)
        return describe(target)!!
    }

    /**
     * The database as it is before a new version changes its schema, as the way back. A container that fails to start
     * is started over and over: of one and the same state it leaves only one backup.
     */
    fun beforeUpdate() {
        val last = list().firstOrNull { it.kind == "pre-update" }
        val made = try {
            create("pre-update")
        } catch (e: Exception) {
            throw IllegalStateException("The backup before the update failed, so the database was left as it is: $e", e)
        }
        if (last != null && Files.mismatch(resolve(last.name), resolve(made.name)) == -1L) delete(made.name)
    }

    fun list(): List<BackupDto> {
        if (!Files.isDirectory(dir)) return emptyList()
        return dir.listDirectoryEntries("mcas-*.db").mapNotNull(::describe).sortedByDescending { it.createdAt }
    }

    fun resolve(name: String): Path {
        if (!namePattern.matches(name)) notFound("backup $name")
        val path = dir.resolve(name)
        if (!Files.isRegularFile(path)) notFound("backup $name")
        return path
    }

    fun delete(name: String) {
        Files.delete(resolve(name))
    }

    @Synchronized
    fun applyRetention() {
        val backups = list()
        val keep = HashSet<String>()
        val auto = backups.filter { it.kind == "auto" }.sortedByDescending { it.createdAt }
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock()), zone).toLocalDate()

        fun keepNewestPer(limit: Int, key: (java.time.LocalDate) -> Any, within: (java.time.LocalDate) -> Boolean) {
            val seen = LinkedHashSet<Any>()
            for (backup in auto) {
                val date = LocalDateTime.ofInstant(Instant.ofEpochMilli(backup.createdAt), zone).toLocalDate()
                if (!within(date)) continue
                val k = key(date)
                if (seen.add(k)) keep += backup.name
                if (seen.size >= limit) break
            }
        }
        keepNewestPer(14, { it }, { !it.isBefore(now.minusDays(14)) })
        keepNewestPer(8, { it.get(IsoFields.WEEK_BASED_YEAR) * 100 + it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }, { !it.isBefore(now.minusWeeks(8)) })
        keepNewestPer(12, { it.year * 100 + it.monthValue }, { !it.isBefore(now.minusMonths(12)) })
        backups.filter { it.kind != "auto" }.sortedByDescending { it.createdAt }.take(20).forEach { keep += it.name }

        backups.filter { it.name !in keep }.forEach { backup ->
            runCatching { Files.deleteIfExists(dir.resolve(backup.name)) }
                .onSuccess { log.info("Backup removed by retention: {}", backup.name) }
        }
    }

    /** Checks that [file] is an MCAS server database (not a phone backup). */
    fun validate(file: Path) {
        val header = Files.newInputStream(file).use { it.readNBytes(16) }
        if (!header.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII))) {
            throw ApiException(HttpStatusCode.BadRequest.value, "invalid_backup", "not a SQLite database")
        }
        val tables = DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { raw ->
            raw.sql.query("SELECT name FROM sqlite_master WHERE type = 'table'") { it.getString(1) }.toSet()
        }
        val required = setOf("flyway_schema_history", "change_log", "users", "daily_logs")
        if (!tables.containsAll(required)) {
            throw ApiException(HttpStatusCode.BadRequest.value, "invalid_backup", "not an MCAS server backup")
        }
    }

    /** Replaces the live database with [file]; a safety backup of the current state is made first. */
    fun restore(file: Path): BackupDto {
        validate(file)
        val safety = create("pre-restore")
        db.replaceWith(file, preserve) { conn, reinstate ->
            SettingsStore.put(conn, SettingsStore.SERVER_EPOCH, Ids.newId())
            afterRestore(conn)
            reinstate(conn)
        }
        restored()
        log.warn("Database restored from {} (safety backup {})", file.name, safety.name)
        return safety
    }

    private fun describe(path: Path): BackupDto? {
        val match = namePattern.matchEntire(path.name) ?: return null
        val created = runCatching {
            LocalDateTime.parse(match.groupValues[1], stampFormat).atZone(zone).toInstant().toEpochMilli()
        }.getOrElse { Files.getLastModifiedTime(path).toMillis() }
        return BackupDto(path.name, match.groupValues[2], path.fileSize(), created)
    }

    private companion object {
        const val PARTIAL = ".partial"
    }
}
