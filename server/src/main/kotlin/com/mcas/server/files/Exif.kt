package com.mcas.server.files

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Reads what the server needs from a JPEG header without decoding pixels: size, whether it is
 * progressive (decoding those needs memory for the whole image), the EXIF orientation and the
 * capture time. Malformed data never throws; unknown parts are simply missing.
 */
object Exif {
    data class JpegInfo(
        val width: Int?,
        val height: Int?,
        val progressive: Boolean,
        /** EXIF orientation 1–8 (1 = as stored). */
        val orientation: Int,
        /** DateTimeOriginal as written by the camera (local time). */
        val capturedAt: LocalDateTime?,
        /** OffsetTimeOriginal, when the camera wrote one. */
        val capturedOffset: ZoneOffset?,
    )

    private val exifTime = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    fun readJpeg(head: ByteArray): JpegInfo {
        var width: Int? = null
        var height: Int? = null
        var progressive = false
        var orientation = 1
        var capturedAt: LocalDateTime? = null
        var offset: ZoneOffset? = null
        var pos = 2
        while (pos + 4 <= head.size) {
            if (head[pos] != 0xFF.toByte()) break
            val marker = head[pos + 1].toInt() and 0xFF
            if (marker == 0xFF) { pos++; continue }
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue }
            if (marker == 0xD9 || marker == 0xDA) break
            val length = u16(head, pos + 2, ByteOrder.BIG_ENDIAN)
            if (length < 2) break
            val start = pos + 4
            val end = minOf(pos + 2 + length, head.size)
            if (marker == 0xE1 && end - start >= 6 && String(head, start, 6, Charsets.ISO_8859_1) == "Exif\u0000\u0000") {
                runCatching { parseTiff(head, start + 6, end) }.getOrNull()?.let { tiff ->
                    orientation = tiff.orientation
                    capturedAt = tiff.capturedAt
                    offset = tiff.offset
                }
            }
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC && end - start >= 5) {
                height = u16(head, start + 1, ByteOrder.BIG_ENDIAN)
                width = u16(head, start + 3, ByteOrder.BIG_ENDIAN)
                progressive = marker in setOf(0xC2, 0xC6, 0xCA, 0xCE)
            }
            pos += 2 + length
        }
        return JpegInfo(width, height, progressive, orientation, capturedAt, offset)
    }

    private class Tiff(val orientation: Int, val capturedAt: LocalDateTime?, val offset: ZoneOffset?)

    private fun parseTiff(data: ByteArray, base: Int, end: Int): Tiff? {
        if (end - base < 8) return null
        val order = when (String(data, base, 2, Charsets.ISO_8859_1)) {
            "II" -> ByteOrder.LITTLE_ENDIAN
            "MM" -> ByteOrder.BIG_ENDIAN
            else -> return null
        }
        if (u16(data, base + 2, order) != 42) return null

        fun entries(ifd: Int): Map<Int, Int> {
            val at = base + ifd
            if (ifd <= 0 || at + 2 > end) return emptyMap()
            val count = u16(data, at, order)
            val result = HashMap<Int, Int>()
            for (i in 0 until minOf(count, 512)) {
                val entry = at + 2 + i * 12
                if (entry + 12 > end) break
                result[u16(data, entry, order)] = entry
            }
            return result
        }

        fun short(entry: Int) = u16(data, entry + 8, order)
        fun long(entry: Int) = u32(data, entry + 8, order)
        fun ascii(entry: Int): String? {
            val count = u32(data, entry + 4, order)
            if (count <= 0 || count > 64) return null
            val at = if (count <= 4) entry + 8 else base + u32(data, entry + 8, order)
            if (at < base || at + count > end) return null
            return String(data, at, count, Charsets.ISO_8859_1).trimEnd('\u0000', ' ')
        }

        val ifd0 = entries(u32(data, base + 4, order))
        val orientation = ifd0[0x0112]?.let(::short)?.takeIf { it in 1..8 } ?: 1
        val exif = ifd0[0x8769]?.let { entries(long(it)) }.orEmpty()
        val time = (exif[0x9003] ?: exif[0x9004])?.let(::ascii)
            ?.let { runCatching { LocalDateTime.parse(it, exifTime) }.getOrNull() }
        val offset = (exif[0x9011] ?: exif[0x9012])?.let(::ascii)
            ?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
        return Tiff(orientation, time, offset)
    }

    private fun u16(data: ByteArray, at: Int, order: ByteOrder): Int =
        if (at < 0 || at + 2 > data.size) -1 else ByteBuffer.wrap(data, at, 2).order(order).short.toInt() and 0xFFFF

    private fun u32(data: ByteArray, at: Int, order: ByteOrder): Int =
        if (at < 0 || at + 4 > data.size) -1 else ByteBuffer.wrap(data, at, 4).order(order).int
}
