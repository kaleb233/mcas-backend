package com.mcas.server.files

/**
 * The only file types the server accepts, recognized by their content (never by name or the
 * client's Content-Type). Anything a browser could run as a page – SVG, HTML, XML, text – is out.
 */
object FileTypes {
    data class FileType(val mime: String, val kind: String) {
        /** JPEG and PNG get server-side thumbnails (ImageIO); WebP and HEIC do not. */
        val thumbnail: Boolean get() = mime == JPEG || mime == PNG
        /** Browsers cannot show HEIC, so it is always served as a download. */
        val inline: Boolean get() = mime != HEIC && mime != HEIF
    }

    const val JPEG = "image/jpeg"
    const val PNG = "image/png"
    const val WEBP = "image/webp"
    const val HEIC = "image/heic"
    const val HEIF = "image/heif"
    const val PDF = "application/pdf"

    const val PHOTO = "PHOTO"
    const val DOCUMENT = "DOCUMENT"

    private val heicBrands = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs")
    private val heifBrands = setOf("mif1", "msf1")

    fun detect(head: ByteArray): FileType? {
        fun at(offset: Int, text: String) = head.size >= offset + text.length &&
            text.indices.all { head[offset + it] == text[it].code.toByte() }
        return when {
            head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> FileType(JPEG, PHOTO)
            head.size >= 8 && head.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE) -> FileType(PNG, PHOTO)
            at(0, "RIFF") && at(8, "WEBP") -> FileType(WEBP, PHOTO)
            at(4, "ftyp") && head.size >= 12 -> {
                val brand = String(head, 8, 4, Charsets.US_ASCII)
                when (brand) {
                    in heicBrands -> FileType(HEIC, PHOTO)
                    in heifBrands -> FileType(HEIF, PHOTO)
                    else -> null
                }
            }
            at(0, "%PDF-") -> FileType(PDF, DOCUMENT)
            else -> null
        }
    }

    fun forMime(mime: String): FileType? = when (mime) {
        JPEG, PNG, WEBP, HEIC, HEIF -> FileType(mime, PHOTO)
        PDF -> FileType(mime, DOCUMENT)
        else -> null
    }

    val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
}
