package com.mcas.server.files

import org.slf4j.LoggerFactory
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Gallery thumbnails for JPEG and PNG, made once with ImageIO and cached as derived data. Decoding
 * untrusted images is guarded: pixel limits from the header before decoding (progressive JPEGs keep
 * the whole image in native memory), a PNG chunk check (ImageIO allocates forged chunk lengths), one
 * decode at a time, and a "pending" marker so an image that crashed the server is never tried again.
 */
class Thumbnails(private val files: FileStore) {
    private val log = LoggerFactory.getLogger(Thumbnails::class.java)
    private val gate = Semaphore(1)

    init {
        ImageIO.setUseCache(false)
    }

    /** The cached thumbnail, made on first use; null when this file cannot have one. */
    fun get(sha256: String, mime: String): Path? {
        val type = FileTypes.forMime(mime) ?: return null
        if (!type.thumbnail || !files.exists(sha256)) return null
        val target = files.thumbnailPath(sha256)
        if (target.isRegularFile()) return target
        val failed = files.thumbnailMarker(sha256, "fail")
        if (failed.exists()) return null
        if (!gate.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS)) return null
        try {
            if (target.isRegularFile()) return target
            if (failed.exists()) return null
            val pending = files.thumbnailMarker(sha256, "pending")
            Files.createDirectories(pending.parent)
            if (pending.exists()) {
                Files.move(pending, failed, StandardCopyOption.REPLACE_EXISTING)
                return null
            }
            Files.createFile(pending)
            val made = runCatching { render(files.path(sha256), type.mime, target) }
                .onFailure { log.warn("No thumbnail for {}: {}", sha256, it.toString()) }
                .getOrDefault(false)
            if (made) Files.deleteIfExists(pending) else Files.move(pending, failed, StandardCopyOption.REPLACE_EXISTING)
            return if (made) target else null
        } finally {
            gate.release()
        }
    }

    private fun render(file: Path, mime: String, target: Path): Boolean {
        val orientation: Int
        val limit: Long
        val size: Pair<Int, Int>
        if (mime == FileTypes.JPEG) {
            val info = Exif.readJpeg(files.head(file, HEADER_BYTES))
            size = (info.width ?: return false) to (info.height ?: return false)
            orientation = info.orientation
            limit = if (info.progressive) MAX_PROGRESSIVE_PIXELS else MAX_PIXELS
        } else {
            size = pngSize(file) ?: return false
            orientation = 1
            limit = MAX_PIXELS
        }
        if (size.first <= 0 || size.second <= 0 || size.first.toLong() * size.second > limit) return false

        val image = ImageIO.createImageInputStream(file.toFile()).use { input ->
            val reader = ImageIO.getImageReadersByFormatName(if (mime == FileTypes.JPEG) "jpeg" else "png").next()
            try {
                reader.setInput(input, true, true)
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                if (width.toLong() * height > limit) return false
                val step = max(1, max(width, height) / (2 * SIZE))
                val param = reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }
                reader.read(0, param)
            } finally {
                reader.dispose()
            }
        }
        val thumbnail = orient(scale(image, SIZE), orientation)
        Files.createDirectories(target.parent)
        val temp = target.resolveSibling("${target.name}.tmp")
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            ImageIO.createImageOutputStream(temp.toFile()).use { output ->
                writer.output = output
                val param = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = QUALITY
                }
                writer.write(null, IIOImage(thumbnail, null, null), param)
            }
        } finally {
            writer.dispose()
        }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        return true
    }

    /** Halves until close to the target, then scales once more; transparency ends up on white. */
    private fun scale(source: BufferedImage, size: Int): BufferedImage {
        var image = source
        while (max(image.width, image.height) > 2 * size) {
            image = draw(image, max(1, image.width / 2), max(1, image.height / 2))
        }
        val ratio = min(1.0, size.toDouble() / max(image.width, image.height))
        return draw(image, max(1, (image.width * ratio).roundToInt()), max(1, (image.height * ratio).roundToInt()))
    }

    private fun draw(image: BufferedImage, width: Int, height: Int): BufferedImage {
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            g.color = Color.WHITE
            g.fillRect(0, 0, width, height)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(image, 0, 0, width, height, null)
        } finally {
            g.dispose()
        }
        return out
    }

    /** EXIF orientation 2–8; 5–8 swap width and height. Browsers rotate the original themselves. */
    private fun orient(image: BufferedImage, orientation: Int): BufferedImage {
        if (orientation !in 2..8) return image
        val w = image.width.toDouble()
        val h = image.height.toDouble()
        val transform = when (orientation) {
            2 -> AffineTransform(-1.0, 0.0, 0.0, 1.0, w, 0.0)
            3 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, w, h)
            4 -> AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, h)
            5 -> AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0)
            6 -> AffineTransform(0.0, 1.0, -1.0, 0.0, h, 0.0)
            7 -> AffineTransform(0.0, -1.0, -1.0, 0.0, h, w)
            else -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, w)
        }
        val swap = orientation >= 5
        val out = BufferedImage(if (swap) image.height else image.width, if (swap) image.width else image.height, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            g.drawImage(image, transform, null)
        } finally {
            g.dispose()
        }
        return out
    }

    /** Width and height from IHDR, or null when any chunk length does not fit into the file. */
    private fun pngSize(file: Path): Pair<Int, Int>? = RandomAccessFile(file.toFile(), "r").use { raf ->
        val signature = ByteArray(8)
        raf.readFully(signature)
        if (!signature.contentEquals(FileTypes.PNG_SIGNATURE)) return null
        var size: Pair<Int, Int>? = null
        var chunks = 0
        while (raf.filePointer + 12 <= raf.length()) {
            val length = raf.readInt().toLong()
            val type = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.ISO_8859_1)
            val remaining = raf.length() - raf.filePointer - 4
            if (length < 0 || length > remaining || ++chunks > MAX_CHUNKS) return null
            if (type == "iCCP" && length > MAX_ICC_BYTES) return null
            if (type == "IHDR") {
                if (length < 8) return null
                size = raf.readInt() to raf.readInt()
                raf.seek(raf.filePointer + length - 8 + 4)
            } else {
                raf.seek(raf.filePointer + length + 4)
            }
            if (type == "IEND") return size
        }
        null
    }

    companion object {
        const val SIZE = 400
        private const val QUALITY = 0.82f
        private const val MAX_PIXELS = 64L * 1_000_000
        private const val MAX_PROGRESSIVE_PIXELS = 24L * 1_000_000
        private const val MAX_CHUNKS = 100_000
        private const val MAX_ICC_BYTES = 2L * 1024 * 1024
        private const val HEADER_BYTES = 1024 * 1024
        private const val WAIT_SECONDS = 30L
    }
}
