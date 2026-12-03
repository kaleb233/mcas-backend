package com.mcas.server.api

import com.mcas.core.service.EntryService
import com.mcas.core.service.WriteContext
import com.mcas.core.service.Validation
import com.mcas.core.service.toAttachmentDto
import com.mcas.core.api.ApiException
import com.mcas.core.api.badRequest
import com.mcas.core.api.notFound
import com.mcas.core.api.conflict
import com.mcas.server.db.sql
import com.mcas.core.store.string
import com.mcas.core.store.Sql
import com.mcas.server.backup.BackupService
import com.mcas.server.db.Database
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.server.files.Exif
import com.mcas.server.files.FileStore
import com.mcas.server.files.FileTypes
import com.mcas.server.files.Thumbnails
import io.ktor.http.HttpStatusCode
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Instant
import java.time.ZoneId
import com.mcas.core.api.AttachmentDto
import com.mcas.core.api.AttachmentInput
import com.mcas.core.api.FileCleanupDto
import com.mcas.core.api.FileStatsDto

/** Upload context, validated before the body is read. */
data class UploadParams(
    val fileName: String?,
    val kind: String? = null,
    val docType: String? = null,
    val date: String? = null,
    val timestamp: Long? = null,
    val episodeId: String? = null,
    val challengeId: String? = null,
    /** Client-generated UUID; repeating an upload of the same file returns the existing attachment. */
    val id: String? = null,
)

/**
 * Photos and documents. The file goes into the content-addressed [FileStore]; the row describes and
 * links it. Deleting an attachment removes its file right away (unless another attachment has the
 * same content) – backups only contain the database, so an older backup then shows it without content.
 */
class AttachmentService(
    private val db: Database,
    private val store: RowStore,
    private val entries: EntryService,
    private val files: FileStore,
    private val thumbnails: Thumbnails,
    private val backups: BackupService,
    private val zone: ZoneId,
    private val maxFileBytes: Long,
) {
    private val log = LoggerFactory.getLogger(AttachmentService::class.java)

    fun list(
        episodeId: String?,
        challengeId: String?,
        date: String?,
        from: String? = null,
        to: String? = null,
        kind: String? = null,
    ): List<AttachmentDto> = db.read { conn ->
        val where = StringBuilder("deleted = 0")
        val args = mutableListOf<Any?>()
        episodeId?.let { where.append(" AND episodeId = ?"); args += it }
        challengeId?.let { where.append(" AND challengeId = ?"); args += it }
        date?.let { where.append(" AND date = ?"); args += Validation.date(it) }
        from?.let { where.append(" AND date >= ?"); args += Validation.date(it, "from") }
        to?.let { where.append(" AND date <= ?"); args += Validation.date(it, "to") }
        kind?.let { where.append(" AND kind = ?"); args += Validation.oneOf(it, "kind", KINDS) }
        store.list(conn, Tables.attachments, where.toString(), args, "date DESC, COALESCE(timestamp, 0) DESC, rowid DESC").map(::dto)
    }

    fun dto(row: Stored): AttachmentDto = row.toAttachmentDto(available = files.exists(row.data["sha256"] as String))

    fun upload(input: InputStream, params: UploadParams): AttachmentDto {
        val fileName = sanitizeFileName(params.fileName)
        val kind = Validation.oneOf(params.kind, "kind", KINDS, nullable = true)
        val docType = Validation.oneOf(params.docType, "docType", DOC_TYPES, nullable = true)
        val date = params.date?.let { Validation.date(it) }
        val timestamp = params.timestamp?.let { Validation.timestamp(it, "timestamp") }
        params.id?.let { if (!com.mcas.core.Ids.isValid(it)) badRequest("validation", "id must be a lowercase UUID") }

        val staged = files.receive(input, maxFileBytes)
        try {
            val head = files.head(staged.file, 1024 * 1024)
            val type = FileTypes.detect(head)
                ?: throw ApiException(HttpStatusCode.UnsupportedMediaType.value, "unsupported_file_type")
            val captured = if (type.mime == FileTypes.JPEG) capturedAt(Exif.readJpeg(head)) else null
            val time = captured ?: timestamp
            val values: Row = mapOf(
                "kind" to (kind ?: type.kind),
                "mime" to type.mime,
                "sizeBytes" to staged.size,
                "sha256" to staged.sha256,
                "fileName" to fileName,
                "title" to null,
                "docType" to docType,
                "date" to (captured?.let(::dateOf) ?: date ?: time?.let(::dateOf) ?: dateOf(store.now())),
                "timestamp" to time,
                "episodeId" to params.episodeId,
                "challengeId" to params.challengeId,
                "comment" to null,
            )
            return db.write { conn ->
                // A repeated upload (lost response): same id and content give the stored attachment back.
                params.id?.let { store.get(conn, Tables.attachments, it) }?.let { existing ->
                    if (existing.deleted) conflict("deleted", "attachment ${params.id} was deleted")
                    if (existing.data["sha256"] != staged.sha256) conflict("id_conflict", "attachment ${params.id} has other content")
                    return@write dto(existing)
                }
                val row = entries.insert(conn, Tables.attachments, values, id = params.id)
                files.commit(staged)
                dto(row)
            }
        } finally {
            files.discard(staged)
        }
    }

    fun update(id: String, input: AttachmentInput): AttachmentDto =
        entries.update(Tables.attachments, id, input.baseRev, metadata(input)) { dto(it) }

    /** Tombstones first; the file goes only after that commit, re-checked under the write lock. */
    fun delete(id: String, baseRev: Long?) {
        val sha = db.write { conn ->
            if (!entries.startDelete(conn, Tables.attachments, id, baseRev)) return@write null
            val current = store.get(conn, Tables.attachments, id)!!
            entries.detachChildren(conn, Tables.attachments, id)
            store.tombstone(conn, Tables.attachments, id, WriteContext.current.source)
            current.data["sha256"] as String
        } ?: return
        db.write { conn -> if (!usedByLiveAttachment(conn, sha)) files.delete(sha) }
    }

    /** The live attachment and its file; 404 when deleted, `file_missing` when the file is gone. */
    fun content(id: String): Pair<AttachmentDto, Path> {
        val row = db.read { conn -> store.get(conn, Tables.attachments, id) }?.takeUnless { it.deleted } ?: notFound("attachment $id")
        val attachment = dto(row)
        if (!attachment.available) throw ApiException(HttpStatusCode.NotFound.value, "file_missing")
        return attachment to files.path(attachment.sha256)
    }

    fun thumbnail(id: String): Pair<AttachmentDto, Path> {
        val (attachment, _) = content(id)
        val path = thumbnails.get(attachment.sha256, attachment.mime) ?: throw ApiException(HttpStatusCode.NotFound.value, "no_thumbnail")
        return attachment to path
    }

    fun stats(): FileStatsDto = db.read { conn ->
        val stored = files.list()
        val live = liveShas(conn)
        val keep = live + backupShas()
        val unused = stored.filterKeys { it !in keep }
        FileStatsDto(
            files = stored.size,
            bytes = stored.values.sum(),
            unusedFiles = unused.size,
            unusedBytes = unused.values.sum(),
            missingFiles = conn.query("SELECT sha256 FROM attachments WHERE deleted = 0") { it.getString(1) }.count { it !in stored },
        )
    }

    /** Removes files that neither a live attachment nor a kept backup knows (e.g. after restoring an older backup). */
    fun cleanup(): FileCleanupDto {
        val fromBackups = backupShas()
        return db.write { conn ->
            val keep = liveShas(conn) + fromBackups
            var count = 0
            var bytes = 0L
            for ((sha, size) in files.list()) {
                if (sha in keep) continue
                files.delete(sha)
                count++
                bytes += size
            }
            if (count > 0) log.info("Removed {} unused files ({} bytes)", count, bytes)
            FileCleanupDto(count, bytes)
        }
    }

    private fun liveShas(conn: Sql): Set<String> =
        conn.query("SELECT DISTINCT sha256 FROM attachments WHERE deleted = 0") { it.string(1) }.filter(FileStore::isValid).toSet()

    private fun usedByLiveAttachment(conn: Sql, sha: String): Boolean =
        conn.query("SELECT 1 FROM attachments WHERE deleted = 0 AND sha256 = ? LIMIT 1", sha) { true }.isNotEmpty()

    /** Hashes the kept backups still refer to; backups from before 4b have no attachments table. */
    private fun backupShas(): Set<String> {
        val result = HashSet<String>()
        for (backup in backups.list()) {
            val file = runCatching { backups.resolve(backup.name) }.getOrNull() ?: continue
            runCatching {
                DriverManager.getConnection("jdbc:sqlite:file:${file.toAbsolutePath()}?mode=ro").use { raw ->
                    val conn = raw.sql
                    val hasTable = conn.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'attachments'") { true }.isNotEmpty()
                    if (hasTable) {
                        conn.query("SELECT sha256 FROM attachments WHERE deleted = 0") { it.getString(1) }
                            .filterNotNull()
                            .filter(FileStore::isValid)
                            .forEach(result::add)
                    }
                }
            }.onFailure { log.warn("Could not read backup {} while checking files: {}", backup.name, it.toString()) }
        }
        return result
    }

    private fun metadata(input: AttachmentInput): Row {
        val docType = Validation.oneOf(input.docType, "docType", DOC_TYPES, nullable = true)
        return mapOf(
            "kind" to Validation.oneOf(input.kind, "kind", KINDS),
            "title" to Validation.text(input.title, "title", 200),
            "docType" to docType,
            "date" to Validation.date(input.date),
            "timestamp" to input.timestamp?.let { Validation.timestamp(it, "timestamp") },
            "episodeId" to input.episodeId,
            "challengeId" to input.challengeId,
            "comment" to Validation.text(input.comment, "comment", 2000),
        )
    }

    private fun capturedAt(info: Exif.JpegInfo): Long? {
        val local = info.capturedAt ?: return null
        val instant = (info.capturedOffset?.let { local.atOffset(it).toInstant() } ?: local.atZone(zone).toInstant()).toEpochMilli()
        return instant.takeIf { it in 946684800000L..4102444800000L }
    }

    private fun dateOf(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()

    companion object {
        val KINDS = setOf(FileTypes.PHOTO, FileTypes.DOCUMENT)
        val DOC_TYPES = setOf("LETTER", "LAB_REPORT", "FINDING", "PRESCRIPTION", "OTHER")

        /** Keeps only the last path segment and drops control characters. */
        fun sanitizeFileName(raw: String?): String {
            val name = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
                .filter { it >= ' ' && it != '\u007f' }
                .trim()
                .take(200)
            return name.ifEmpty { "file" }
        }

        /** Content-Disposition fallback for old clients: ASCII only, no quotes or backslashes. */
        fun asciiFileName(name: String): String =
            name.map { if (it.code in 0x20..0x7e && it != '"' && it != '\\') it else '_' }.joinToString("").ifBlank { "file" }
    }
}
