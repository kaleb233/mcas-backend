package com.mcas.server.files

import com.mcas.core.api.ApiException
import com.mcas.core.api.badRequest
import io.ktor.http.HttpStatusCode
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * Content-addressed files: `files/<first two hex digits>/<sha256>`. A file never changes; identical
 * uploads share one file. Hashes from the database are not trusted (a restored backup could carry
 * anything), so every path is built only from a validated hash and checked to stay inside the root.
 */
class FileStore(root: Path, cacheDir: Path) {
    val root: Path = root.toAbsolutePath().normalize()
    private val incoming: Path = this.root.resolve(".incoming")
    private val thumbs: Path = cacheDir.toAbsolutePath().normalize().resolve("thumbs")

    /** A received upload in the staging area, not yet part of the store. */
    class Staged(val file: Path, val sha256: String, val size: Long)

    /** Removes staging leftovers of uploads that were interrupted by a restart. */
    fun start() {
        incoming.toFile().deleteRecursively()
        Files.createDirectories(incoming)
    }

    fun path(sha256: String): Path = inside(root, sha256, sha256)

    fun thumbnailPath(sha256: String): Path = inside(thumbs, sha256, "$sha256.jpg")

    fun thumbnailMarker(sha256: String, kind: String): Path = inside(thumbs, sha256, "$sha256.$kind")

    fun exists(sha256: String): Boolean = isValid(sha256) && path(sha256).isRegularFile()

    /** Streams [input] into the staging area while hashing it; at most [maxBytes]. */
    fun receive(input: InputStream, maxBytes: Long): Staged {
        Files.createDirectories(incoming)
        val file = Files.createTempFile(incoming, "upload-", ".part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            storage {
                FileChannel.open(file, StandardOpenOption.WRITE).use { channel ->
                    val output = java.nio.channels.Channels.newOutputStream(channel)
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) {
                            throw ApiException(HttpStatusCode.PayloadTooLarge.value, "file_too_large", "max ${maxBytes / (1024 * 1024)} MB")
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                    channel.force(true)
                }
            }
            if (total == 0L) badRequest("validation", "empty upload")
            return Staged(file, digest.digest().joinToString("") { "%02x".format(it) }, total)
        } catch (t: Throwable) {
            Files.deleteIfExists(file)
            throw t
        }
    }

    fun head(file: Path, bytes: Int): ByteArray = Files.newInputStream(file).use { it.readNBytes(bytes) }

    /** Moves a staged upload into the store; an identical file that is already there is kept. */
    fun commit(staged: Staged) {
        val target = path(staged.sha256)
        if (target.isRegularFile()) {
            Files.deleteIfExists(staged.file)
            return
        }
        storage {
            Files.createDirectories(target.parent)
            Files.move(staged.file, target, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    fun discard(staged: Staged) {
        Files.deleteIfExists(staged.file)
    }

    /** Deletes the file and everything derived from it. */
    fun delete(sha256: String): Long {
        if (!isValid(sha256)) return 0
        val file = path(sha256)
        val size = if (file.isRegularFile()) file.fileSize() else 0L
        Files.deleteIfExists(file)
        for (kind in listOf("jpg", "fail", "pending")) Files.deleteIfExists(thumbnailMarker(sha256, kind))
        return size
    }

    /** Every stored file with its size. */
    fun list(): Map<String, Long> {
        if (!Files.isDirectory(root)) return emptyMap()
        val result = HashMap<String, Long>()
        for (dir in root.listDirectoryEntries()) {
            if (!Files.isDirectory(dir) || !Regex("^[0-9a-f]{2}$").matches(dir.name)) continue
            for (file in dir.listDirectoryEntries()) {
                if (isValid(file.name) && file.name.startsWith(dir.name) && file.isRegularFile()) result[file.name] = file.fileSize()
            }
        }
        return result
    }

    private fun inside(base: Path, sha256: String, name: String): Path {
        require(isValid(sha256)) { "invalid content hash" }
        val result = base.resolve(sha256.substring(0, 2)).resolve(name).normalize()
        require(result.startsWith(base)) { "path outside the store" }
        return result
    }

    companion object {
        private val SHA256 = Regex("^[0-9a-f]{64}$")

        fun isValid(sha256: String?): Boolean = sha256 != null && SHA256.matches(sha256)

        /** A full disk becomes a clear error instead of an internal one. */
        fun <T> storage(block: () -> T): T = try {
            block()
        } catch (e: IOException) {
            if (e.message?.contains("No space left", ignoreCase = true) == true) {
                throw ApiException(HttpStatusCode.InsufficientStorage.value, "storage_full")
            }
            throw e
        }
    }
}
