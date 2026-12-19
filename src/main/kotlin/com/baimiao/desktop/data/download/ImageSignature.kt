package com.baimiao.desktop.data.download

import java.nio.file.Files
import java.nio.file.Path

enum class ImageFormat {
    JPEG,
    PNG,
    GIF,
    WEBP,
    AVIF,
}

private const val IMAGE_SIGNATURE_BYTES = 12

/**
 * Detects an image format purely from its magic bytes (never trusts URL suffixes or Content-Type).
 * Returns null when there are fewer than 12 bytes or no known image signature matches.
 */
fun sniffImageFormat(bytes: ByteArray): ImageFormat? {
    if (bytes.size < IMAGE_SIGNATURE_BYTES) return null
    val b0 = bytes[0].toInt() and 0xFF
    val b1 = bytes[1].toInt() and 0xFF
    val b2 = bytes[2].toInt() and 0xFF
    val b3 = bytes[3].toInt() and 0xFF
    if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return ImageFormat.JPEG
    if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return ImageFormat.PNG
    if (b0 == 'G'.code && b1 == 'I'.code && b2 == 'F'.code && b3 == '8'.code) return ImageFormat.GIF
    if (matchesAscii(bytes, 0, "RIFF") && matchesAscii(bytes, 8, "WEBP")) return ImageFormat.WEBP
    if (matchesAscii(bytes, 4, "ftyp")) return ImageFormat.AVIF
    return null
}

fun extension(format: ImageFormat): String = when (format) {
    ImageFormat.JPEG -> "jpg"
    ImageFormat.PNG -> "png"
    ImageFormat.GIF -> "gif"
    ImageFormat.WEBP -> "webp"
    ImageFormat.AVIF -> "avif"
}

/** Reads only the first 12 bytes of [path] and sniffs the image format. Missing/unreadable files return null. */
fun sniffFile(path: Path): ImageFormat? {
    return try {
        if (!Files.isRegularFile(path)) return null
        val header = ByteArray(IMAGE_SIGNATURE_BYTES)
        val read = Files.newInputStream(path).use { input ->
            var total = 0
            while (total < header.size) {
                val n = input.read(header, total, header.size - total)
                if (n < 0) break
                total += n
            }
            total
        }
        if (read < IMAGE_SIGNATURE_BYTES) null else sniffImageFormat(header)
    } catch (_: Throwable) {
        null
    }
}

private fun matchesAscii(bytes: ByteArray, offset: Int, expected: String): Boolean {
    if (offset < 0 || offset + expected.length > bytes.size) return false
    for (i in expected.indices) {
        if (bytes[offset + i] != expected[i].code.toByte()) return false
    }
    return true
}
