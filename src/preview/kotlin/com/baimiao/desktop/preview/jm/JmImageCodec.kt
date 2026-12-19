package com.baimiao.desktop.preview.jm

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

/**
 * JVM / Compose Desktop port of the Android JM image codec.
 *
 * Decoding uses the JDK's ImageIO (JPEG/PNG/GIF/BMP) and falls back to Compose's bundled Skiko
 * (`org.jetbrains.skia.Image.makeFromEncoded`) for formats ImageIO cannot read, notably WebP and
 * AVIF. Scrambled pages are reassembled with exact RGB row copies following
 * [JmStripRules.layout] (provided by the preview JM core layer with the same signature as the
 * Android implementation; see Android `JmStripRules.kt`).
 */
object JmImageCodec {

    /**
     * Decodes [bytes] and restores the original strip order when [stripCount] > 1.
     * Returns null for broken data. `stripCount <= 1` (covers use 0) needs no reassembly.
     */
    fun decode(bytes: ByteArray, stripCount: Int): BufferedImage? {
        if (bytes.isEmpty()) return null
        val source = decodeImage(bytes) ?: return null
        if (stripCount <= 1) return source
        return reassemble(source, stripCount)
    }

    /**
     * Restores the original vertical strip order of [source] without re-encoding it.
     * Exposed for tests and callers that already hold a decoded image.
     */
    fun reassemble(source: BufferedImage, stripCount: Int): BufferedImage? {
        if (stripCount <= 1) return source
        val width = source.width
        val height = source.height
        if (width <= 0 || height < stripCount) return null
        return try {
            val target = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            for (segment in JmStripRules.layout(height, stripCount)) {
                if (segment.height <= 0) continue
                if (segment.sourceTop < 0 || segment.targetTop < 0 ||
                    segment.sourceTop + segment.height > height ||
                    segment.targetTop + segment.height > height
                ) {
                    return null
                }
                val pixels = source.getRGB(0, segment.sourceTop, width, segment.height, null, 0, width)
                target.setRGB(0, segment.targetTop, width, segment.height, pixels, 0, width)
            }
            target
        } catch (_: Throwable) {
            null
        }
    }

    /** Encodes [image] as a baseline JPEG with the given quality (1..100). */
    fun encodeJpeg(image: BufferedImage, quality: Int = 95): ByteArray {
        require(image.width > 0 && image.height > 0) { "image must not be empty" }
        val rgb = image.toRgb()
        val writers = ImageIO.getImageWritersByFormatName("jpeg")
        check(writers.hasNext()) { "No JPEG ImageIO writer available" }
        val writer = writers.next()
        val output = ByteArrayOutputStream()
        try {
            MemoryCacheImageOutputStream(output).use { stream ->
                writer.output = stream
                val params = writer.defaultWriteParam
                if (params.canWriteCompressed()) {
                    params.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    params.compressionQuality = quality.coerceIn(1, 100) / 100f
                }
                writer.write(null, IIOImage(rgb, null, null), params)
            }
        } finally {
            writer.dispose()
        }
        return output.toByteArray()
    }

    /**
     * Cheap magic-number check used before accepting a CDN response. Deterrents captive portals or
     * block pages that answer HTTP 200 with HTML from being treated as images or cached.
     */
    fun looksLikeImage(bytes: ByteArray): Boolean = mimeType(bytes) != null

    /** Returns the MIME type implied by the image magic bytes, or null when not an image. */
    fun mimeType(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        return when {
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() ->
                "image/jpeg"
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte() ->
                "image/png"
            bytes.matchesAscii(0, "GIF87a") || bytes.matchesAscii(0, "GIF89a") ->
                "image/gif"
            bytes.matchesAscii(0, "RIFF") && bytes.matchesAscii(8, "WEBP") ->
                "image/webp"
            bytes.matchesAscii(4, "ftyp") -> when {
                bytes.matchesAscii(8, "avif") || bytes.matchesAscii(8, "avis") -> "image/avif"
                else -> "image/heif"
            }
            else -> null
        }
    }

    private fun decodeImage(bytes: ByteArray): BufferedImage? {
        val viaImageIo = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()
        if (viaImageIo != null) return viaImageIo
        return decodeWithSkia(bytes)
    }

    /**
     * Skia understands WebP/AVIF/GIF/JPEG/PNG. It is only used to turn formats ImageIO cannot read
     * into PNG bytes, which ImageIO then decodes for pixel-exact strip reassembly.
     */
    private fun decodeWithSkia(bytes: ByteArray): BufferedImage? {
        val image = try {
            Image.makeFromEncoded(bytes)
        } catch (_: Throwable) {
            return null
        }
        try {
            val data = image.encodeToData(EncodedImageFormat.PNG) ?: return null
            try {
                return ImageIO.read(ByteArrayInputStream(data.bytes))
            } finally {
                runCatching { data.close() }
            }
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { image.close() }
        }
    }

    private fun BufferedImage.toRgb(): BufferedImage {
        if (type == BufferedImage.TYPE_INT_RGB) return this
        val rgb = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = rgb.createGraphics()
        try {
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, width, height)
            graphics.drawImage(this, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        return rgb
    }

    private fun ByteArray.matchesAscii(offset: Int, text: String): Boolean {
        if (size < offset + text.length) return false
        for (index in text.indices) {
            if ((this[offset + index].toInt() and 0xFF) != text[index].code) return false
        }
        return true
    }
}
