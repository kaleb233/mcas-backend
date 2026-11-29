package com.mcas.server

import com.mcas.server.api.AttachmentDto
import com.mcas.server.api.AttachmentInput
import com.mcas.server.api.EpisodeInput
import com.mcas.server.api.FileStatsDto
import com.mcas.server.api.LabResultInput
import com.mcas.server.api.UploadParams
import com.mcas.server.db.Seeds
import com.mcas.server.db.Tables
import com.mcas.server.db.Values
import com.mcas.server.files.FileStore
import com.mcas.server.files.FileTypes
import com.mcas.server.web.FILE_CSP
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttachmentsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    // ---- Synthetic files ----------------------------------------------------------------------

    private fun image(width: Int, height: Int, alpha: Boolean = false): BufferedImage {
        val image = BufferedImage(width, height, if (alpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        if (!alpha) {
            val g = image.createGraphics()
            g.color = Color(0x33, 0x66, 0xCC)
            g.fillRect(0, 0, width, height)
            g.color = Color(0xEE, 0x88, 0x22)
            g.fillOval(width / 4, height / 4, width / 2, height / 2)
            g.dispose()
        }
        return image
    }

    private fun png(width: Int = 120, height: Int = 80, alpha: Boolean = false): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(image(width, height, alpha), "png", it) }.toByteArray()

    /** A JPEG as phones write it: SOI, then an EXIF APP1 segment instead of JFIF. */
    private fun jpeg(width: Int, height: Int, orientation: Int, takenAt: String?): ByteArray {
        val raw = ByteArrayOutputStream().also { ImageIO.write(image(width, height), "jpeg", it) }.toByteArray()
        val app0Length = ((raw[4].toInt() and 0xFF) shl 8) or (raw[5].toInt() and 0xFF)
        val rest = raw.copyOfRange(4 + app0Length, raw.size)
        return raw.copyOfRange(0, 2) + exif(orientation, takenAt) + rest
    }

    private fun exif(orientation: Int, takenAt: String?): ByteArray {
        val tiff = ByteBuffer.allocate(76).order(ByteOrder.LITTLE_ENDIAN)
        tiff.put("II".toByteArray()).putShort(42).putInt(8)
        val entries = if (takenAt != null) 2 else 1
        tiff.putShort(entries.toShort())
        tiff.putShort(0x0112).putShort(3).putInt(1).putShort(orientation.toShort()).putShort(0)
        if (takenAt != null) tiff.putShort(0x8769.toShort()).putShort(4).putInt(1).putInt(38)
        tiff.putInt(0)
        if (takenAt != null) {
            tiff.position(38)
            tiff.putShort(1).putShort(0x9003.toShort()).putShort(2).putInt(20).putInt(56).putInt(0)
            tiff.position(56)
            tiff.put((takenAt + "\u0000").toByteArray(Charsets.US_ASCII))
        }
        val body = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff.array()
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((body.size + 2) shr 8).toByte(), ((body.size + 2) and 0xFF).toByte()) + body
    }

    private fun chunk(type: String, data: ByteArray): ByteArray {
        val crc = CRC32().apply { update(type.toByteArray()); update(data) }.value
        return ByteBuffer.allocate(12 + data.size).putInt(data.size).put(type.toByteArray()).put(data).putInt(crc.toInt()).array()
    }

    /** A tiny PNG that claims [width] × [height]; [extra] goes between IHDR and IDAT. */
    private fun craftedPng(width: Int, height: Int, extra: ByteArray = ByteArray(0)): ByteArray {
        val ihdr = ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(2).put(0).put(0).put(0).array()
        val deflater = Deflater().apply { setInput(ByteArray(64)); finish() }
        val compressed = ByteArray(128).let { it.copyOf(deflater.deflate(it)) }
        return FileTypes.PNG_SIGNATURE + chunk("IHDR", ihdr) + extra + chunk("IDAT", compressed) + chunk("IEND", ByteArray(0))
    }

    private val pdf = "%PDF-1.4\n1 0 obj << /Type /Catalog >> endobj\ntrailer << /Root 1 0 R >>\n%%EOF\n".toByteArray()
    private val heic = byteArrayOf(0, 0, 0, 24) + "ftypheic".toByteArray() + ByteArray(12) + ByteArray(64)
    private val webp = "RIFF".toByteArray() + byteArrayOf(40, 0, 0, 0) + "WEBPVP8 ".toByteArray() + ByteArray(32)

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun Services.upload(bytes: ByteArray, name: String = "file.bin", params: UploadParams = UploadParams(name)) =
        attachments.upload(ByteArrayInputStream(bytes), params)

    // ---- Upload ------------------------------------------------------------------------------

    @Test
    fun `files are recognized by content and described by the server`() = withServices { services, _ ->
        val bytes = png()
        val created = services.upload(bytes, params = UploadParams(fileName = "../../etc/Hautausschlag Arm.png", kind = null))
        assertEquals("image/png", created.mime)
        assertEquals("PHOTO", created.kind)
        assertEquals("Hautausschlag Arm.png", created.fileName)
        assertEquals(sha(bytes), created.sha256)
        assertEquals(bytes.size.toLong(), created.sizeBytes)
        assertTrue(services.files.path(created.sha256).exists())
        assertEquals("application/pdf", services.upload(pdf, "Arztbrief.pdf").mime)
        assertEquals("DOCUMENT", services.upload(pdf + byteArrayOf(1), "Befund.pdf").kind)
        assertEquals("image/heic", services.upload(heic, "IMG_0001.HEIC").mime)
        assertEquals("image/webp", services.upload(webp, "photo.webp").mime)
        assertEquals(1, services.days.detail(created.date).attachments.count { it.id == created.id })
    }

    @Test
    fun `anything a browser could run is rejected and leaves nothing behind`() = withServices { services, dir ->
        val svg = """<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>""".toByteArray()
        val html = "<!doctype html><script>alert(1)</script>".toByteArray()
        val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(40)
        for (bytes in listOf(svg, html, zip, "plain text".toByteArray())) {
            assertApiError(415, "unsupported_file_type") { services.upload(bytes, "x.png") }
        }
        assertApiError(400, "validation") { services.upload(ByteArray(0), "empty.pdf") }
        assertTrue(services.files.list().isEmpty())
        assertTrue(dir.resolve("files/.incoming").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `the size limit applies per file`() = withServices(configure = { it.copy(maxFileBytes = 1024) }) { services, dir ->
        assertApiError(413, "file_too_large") { services.upload(pdf + ByteArray(2048), "big.pdf") }
        assertTrue(services.files.list().isEmpty())
        assertTrue(dir.resolve("files/.incoming").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `identical content is stored once and removed with the last attachment`() = withServices { services, _ ->
        val bytes = png(64, 64)
        val first = services.upload(bytes, "a.png")
        val second = services.upload(bytes, "b.png")
        assertEquals(1, services.files.list().size)
        services.attachments.thumbnail(first.id)
        services.attachments.delete(first.id, first.rev)
        assertTrue(services.files.exists(first.sha256))
        services.attachments.delete(second.id, second.rev)
        assertFalse(services.files.exists(first.sha256))
        assertFalse(services.files.thumbnailPath(first.sha256).exists())
        assertApiError(404, "not_found") { services.attachments.content(first.id) }
    }

    @Test
    fun `capture time and orientation come from EXIF`() = withServices { services, _ ->
        val created = services.upload(jpeg(300, 200, orientation = 6, takenAt = "2026:10:05 14:30:00"), "IMG_20261005.jpg")
        assertEquals("2026-10-05", created.date)
        assertEquals(at("2026-10-05", "14:30"), created.timestamp)
        val (_, path) = services.attachments.thumbnail(created.id)
        val thumbnail = ImageIO.read(path.toFile())
        assertEquals(200, thumbnail.width)
        assertEquals(300, thumbnail.height)

        val plain = services.upload(jpeg(1200, 800, orientation = 1, takenAt = null), "plain.jpg", UploadParams("plain.jpg", date = "2026-11-03"))
        assertEquals("2026-11-03", plain.date)
        assertNull(plain.timestamp)
        val small = ImageIO.read(services.attachments.thumbnail(plain.id).second.toFile())
        assertEquals(400, small.width)
        assertEquals(267, small.height)
    }

    @Test
    fun `transparent images get a white thumbnail`() = withServices { services, _ ->
        val created = services.upload(png(50, 50, alpha = true), "transparent.png")
        val thumbnail = ImageIO.read(services.attachments.thumbnail(created.id).second.toFile())
        val pixel = Color(thumbnail.getRGB(10, 10))
        assertTrue(pixel.red > 245 && pixel.green > 245 && pixel.blue > 245, "$pixel")
    }

    @Test
    fun `oversized and malformed images get no thumbnail and are never decoded`() = withServices { services, _ ->
        val huge = services.upload(craftedPng(60_000, 60_000), "huge.png")
        assertApiError(404, "no_thumbnail") { services.attachments.thumbnail(huge.id) }
        val forgedIcc = ByteBuffer.allocate(16).putInt(0x7FFF_FFF0).put("iCCP".toByteArray()).putInt(0).putInt(0).array()
        val forged = services.upload(craftedPng(10, 10, forgedIcc), "forged.png")
        assertApiError(404, "no_thumbnail") { services.attachments.thumbnail(forged.id) }
        assertTrue(services.files.thumbnailMarker(forged.sha256, "fail").exists())
        assertApiError(404, "no_thumbnail") { services.attachments.thumbnail(forged.id) }
        val pdfAttachment = services.upload(pdf, "letter.pdf")
        assertApiError(404, "no_thumbnail") { services.attachments.thumbnail(pdfAttachment.id) }
    }

    @Test
    fun `an image that crashed the server earlier is not tried again`() = withServices { services, _ ->
        val created = services.upload(png(), "crash.png")
        val pending = services.files.thumbnailMarker(created.sha256, "pending")
        Files.createDirectories(pending.parent)
        Files.createFile(pending)
        assertApiError(404, "no_thumbnail") { services.attachments.thumbnail(created.id) }
        assertTrue(services.files.thumbnailMarker(created.sha256, "fail").exists())
    }

    // ---- Links and metadata ------------------------------------------------------------------

    @Test
    fun `links are validated and released when the target is deleted`() = withServices { services, _ ->
        assertApiError(400, "validation") { services.upload(png(), params = UploadParams("x.png", episodeId = "missing")) }
        assertTrue(services.files.list().isEmpty())

        val start = at("2026-11-02", "10:00")
        val episode = services.entries.createEpisode(EpisodeInput(date = "2026-11-02", startTime = start, grade = 2))
        val photo = services.upload(png(), params = UploadParams("rash.png", episodeId = episode.id, timestamp = start + 600_000))
        assertEquals("2026-11-02", photo.date)
        assertEquals(listOf(photo.id), services.attachments.list(episode.id, null, null).map { it.id })
        services.entries.delete(Tables.episodes, episode.id, episode.rev)
        assertNull(services.attachments.list(null, null, "2026-11-02").single().episodeId)

        val report = services.upload(pdf, "Laborbefund.pdf")
        val value = services.labs.createResult(
            LabResultInput(labTestId = Seeds.labTestId("crp"), date = "2026-11-02", value = 3.0, unit = "mg/l", attachmentId = report.id),
        )
        services.attachments.delete(report.id, report.rev)
        val after = services.labs.results(null, null, null, null).single { it.id == value.id }
        assertNull(after.attachmentId)
    }

    @Test
    fun `metadata changes keep the file`() = withServices { services, _ ->
        val created = services.upload(pdf, "scan.pdf")
        val updated = services.attachments.update(
            created.id,
            AttachmentInput(kind = "DOCUMENT", title = "Arztbrief Allergologie", docType = "LETTER", date = "2026-10-20", baseRev = created.rev),
        )
        assertEquals("Arztbrief Allergologie", updated.title)
        assertEquals(created.sha256, updated.sha256)
        assertEquals("scan.pdf", updated.fileName)
        assertApiError(400, "validation") {
            services.attachments.update(created.id, AttachmentInput(kind = "DOCUMENT", docType = "SELFIE", date = "2026-10-20", baseRev = updated.rev))
        }
        assertApiError(409, "stale") {
            services.attachments.update(created.id, AttachmentInput(kind = "DOCUMENT", date = "2026-10-20", baseRev = created.rev))
        }
    }

    // ---- Missing files, foreign hashes, cleanup, export --------------------------------------

    @Test
    fun `a missing file is reported instead of failing`() = withServices { services, _ ->
        val created = services.upload(pdf, "letter.pdf")
        Files.delete(services.files.path(created.sha256))
        assertApiError(404, "file_missing") { services.attachments.content(created.id) }
        assertFalse(services.attachments.list(null, null, null).single().available)
        assertEquals(1, services.attachments.stats().missingFiles)
    }

    @Test
    fun `hashes from a restored database never reach outside the file store`() = withServices { services, dir ->
        val id = "11111111-2222-3333-4444-555555555555"
        services.db.write { conn ->
            val data = Values.complete(
                Tables.attachments,
                mapOf(
                    "id" to id, "kind" to "DOCUMENT", "mime" to "application/pdf", "sizeBytes" to 10L, "sha256" to "../../mcas.db",
                    "fileName" to "evil.pdf", "date" to "2026-11-02", "createdAt" to 1L, "updatedAt" to 1L,
                ),
                null,
                1L,
            )
            services.store.put(conn, Tables.attachments, data, "import")
        }
        assertApiError(404, "file_missing") { services.attachments.content(id) }
        val row = services.attachments.list(null, null, null).single()
        services.attachments.delete(id, row.rev)
        assertTrue(dir.resolve("mcas.db").exists())
        assertFalse(FileStore.isValid("../../mcas.db"))
    }

    @Test
    fun `cleanup keeps files that a kept backup still refers to`() = withServices { services, dir ->
        val before = services.backups.create("manual")
        val photo = services.upload(png(), "rash.png")
        val after = services.backups.create("manual")
        services.backups.restore(Files.copy(services.backups.resolve(before.name), dir.resolve("before.db")))
        assertTrue(services.attachments.list(null, null, null).isEmpty())

        val stats = services.attachments.stats()
        assertEquals(1, stats.files)
        assertEquals(0, stats.unusedFiles)
        assertEquals(0, services.attachments.cleanup().removedFiles)
        assertTrue(services.files.exists(photo.sha256))

        services.backups.list().filter { it.name != before.name }.forEach { services.backups.delete(it.name) }
        assertTrue(services.backups.list().none { it.name == after.name })
        assertEquals(1, services.attachments.stats().unusedFiles)
        assertEquals(1, services.attachments.cleanup().removedFiles)
        assertFalse(services.files.exists(photo.sha256))
    }

    @Test
    fun `the full export carries the files in the layout of the data directory`() = withServices { services, _ ->
        val letter = services.upload(pdf, "letter.pdf")
        val photo = services.upload(png(), "rash.png")
        val gone = services.upload(pdf + byteArrayOf(9), "gone.pdf")
        Files.delete(services.files.path(gone.sha256))
        val out = ByteArrayOutputStream()
        services.exports.writeFullZip(out)
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readAllBytes()
            }
        }
        assertTrue(pdf.contentEquals(entries["files/${letter.sha256.take(2)}/${letter.sha256}"]))
        assertTrue("files/${photo.sha256.take(2)}/${photo.sha256}" in entries)
        assertTrue(entries.keys.none { it.endsWith(gone.sha256) })
        val metadata = Json.parseToJsonElement(entries["metadata.json"]!!.decodeToString()).jsonObject
        assertEquals(2, metadata["files"]!!.jsonPrimitive.int)
        assertEquals(gone.sha256, metadata["missingFiles"]!!.jsonArray.single().jsonPrimitive.content)
        assertTrue("csv/attachments.csv" in entries)
    }

    // ---- HTTP --------------------------------------------------------------------------------

    @Test
    fun `files are served with headers that fit their type`() = apiTest { client, _ ->
        suspend fun upload(bytes: ByteArray, name: String): AttachmentDto = client.post("/api/attachments?fileName=${URLEncoder.encode(name, Charsets.UTF_8)}") {
            contentType(ContentType.Text.Html)
            setBody(bytes)
        }.body()

        val image = upload(png(), "Befund Größe.png")
        val response = client.get("/api/attachments/${image.id}/content")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("image/png", response.headers[HttpHeaders.ContentType])
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        assertEquals(FILE_CSP, response.headers["Content-Security-Policy"])
        assertEquals("same-origin", response.headers["Cross-Origin-Resource-Policy"])
        val disposition = response.headers[HttpHeaders.ContentDisposition]!!
        assertTrue(disposition.startsWith("inline"), disposition)
        assertTrue("filename=\"Befund Gr__e.png\"" in disposition, disposition)
        assertTrue("filename*=" in disposition && "Gr%C3%B6%C3%9Fe" in disposition, disposition)
        val etag = response.headers[HttpHeaders.ETag]!!
        assertEquals(HttpStatusCode.NotModified, client.get("/api/attachments/${image.id}/content") { header(HttpHeaders.IfNoneMatch, etag) }.status)

        val letter = upload(pdf, "Arztbrief.pdf")
        val pdfResponse = client.get("/api/attachments/${letter.id}/content")
        assertEquals("application/pdf", pdfResponse.headers[HttpHeaders.ContentType])
        assertNull(pdfResponse.headers["Content-Security-Policy"])
        assertEquals("DENY", pdfResponse.headers["X-Frame-Options"])
        val download = client.get("/api/attachments/${letter.id}/content?download=true")
        assertEquals("attachment; filename=Arztbrief.pdf", download.headers[HttpHeaders.ContentDisposition])
        assertEquals(FILE_CSP, download.headers["Content-Security-Policy"])

        val photo = upload(heic, "IMG_0001.HEIC")
        val heicResponse = client.get("/api/attachments/${photo.id}/content")
        assertTrue(heicResponse.headers[HttpHeaders.ContentDisposition]!!.startsWith("attachment"))

        val thumb = client.get("/api/attachments/${image.id}/thumbnail")
        assertEquals("image/jpeg", thumb.headers[HttpHeaders.ContentType])
        assertEquals(HttpStatusCode.NotFound, client.get("/api/attachments/${letter.id}/thumbnail").status)

        assertTrue(client.get("/api/info").headers["Content-Security-Policy"]!!.startsWith("default-src 'self'"))
        assertTrue(client.get("/api/does-not-exist").headers["Content-Security-Policy"]!!.startsWith("default-src 'self'"))
        val rejected = client.post("/api/attachments?fileName=x.svg") { setBody("<svg/>".toByteArray()) }
        assertEquals(HttpStatusCode.UnsupportedMediaType, rejected.status)
        val stats: FileStatsDto = client.get("/api/files/stats").body()
        assertEquals(3, stats.files)
    }
}
