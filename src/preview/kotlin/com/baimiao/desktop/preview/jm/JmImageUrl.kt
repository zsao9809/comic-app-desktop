package com.baimiao.desktop.preview.jm

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/** Everything the image fetcher needs to download and descramble one page. */
data class JmImageRequest(
    val path: String,
    val photoId: Long,
    val stripCount: Int,
    val fileName: String,
) {
    val isGif: Boolean get() = fileName.endsWith(".gif", ignoreCase = true)
}

/**
 * Custom URL scheme used to smuggle descrambling parameters through Coil.
 *
 * The image host is NOT baked into the URL: it is chosen at download time from the current host
 * health ranking. Only the host-independent path is carried, which also keeps Coil's disk cache
 * key stable when the active image CDN changes.
 *
 * Pure JVM string parsing: `jmimg://img/<photoId>/<strip>/<file>?path=...`
 * including the legacy `?url=https://host/path` query parameter.
 */
object JmImageUrl {
    const val SCHEME = "jmimg"
    private const val PREFIX = "jmimg://"
    private const val HEX = "0123456789ABCDEF"

    fun build(photoId: Long, stripCount: Int, fileName: String, path: String): String =
        "$PREFIX" + "img/$photoId/$stripCount/${encodeComponent(fileName)}?path=${encodeComponent(path)}"

    /** Covers share host failover and the disk cache but need no strip descrambling. */
    fun buildCover(albumId: String): String = build(
        photoId = albumId.toLongOrNull() ?: 0L,
        stripCount = 0,
        fileName = "${albumId}_3x4.jpg",
        path = "/media/albums/${albumId}_3x4.jpg",
    )

    /** Coil disk cache key, independent of the image host. */
    fun cacheKey(request: JmImageRequest): String =
        "$SCHEME://cache/${request.photoId}/${request.stripCount}/${encodeComponent(request.fileName)}"

    fun parse(raw: String): JmImageRequest? {
        if (!raw.startsWith(PREFIX, ignoreCase = true)) return null
        val afterScheme = raw.substring(PREFIX.length)
        val queryIndex = afterScheme.indexOf('?')
        val beforeQuery = if (queryIndex >= 0) afterScheme.substring(0, queryIndex) else afterScheme
        val query = if (queryIndex >= 0) afterScheme.substring(queryIndex + 1) else ""
        val slashIndex = beforeQuery.indexOf('/')
        if (slashIndex < 0) return null
        val pathPart = beforeQuery.substring(slashIndex + 1)
        if (pathPart.isEmpty()) return null
        val segments = pathPart.split('/')
        if (segments.size < 3) return null
        val photoId = decodeComponent(segments[0]).toLongOrNull() ?: return null
        val stripCount = decodeComponent(segments[1]).toIntOrNull() ?: return null
        val fileName = decodeComponent(segments[2])
        if (fileName.isEmpty()) return null

        val params = parseQuery(query)
        val path = if (params.containsKey("path")) {
            params["path"]
        } else {
            val legacy = params["url"] ?: return null
            legacyUrlPath(legacy) ?: return null
        } ?: return null
        if (!path.startsWith("/")) return null
        return JmImageRequest(
            path = path,
            photoId = photoId,
            stripCount = stripCount,
            fileName = fileName,
        )
    }

    private fun legacyUrlPath(legacy: String): String? {
        val value = legacy.trim()
        val schemeEnd = value.indexOf("://")
        if (schemeEnd <= 0) return null
        val rest = value.substring(schemeEnd + 3)
        val pathEnd = rest.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) rest.length else it }
        val beforeFragment = rest.substring(0, pathEnd)
        val slash = beforeFragment.indexOf('/')
        if (slash < 0) return null
        val path = beforeFragment.substring(slash)
        return path.takeIf { it.startsWith("/") }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val rawKey = if (eq >= 0) part.substring(0, eq) else part
            val rawValue = if (eq >= 0) part.substring(eq + 1) else ""
            val key = decodeComponent(rawKey, plusAsSpace = true)
            val value = decodeComponent(rawValue, plusAsSpace = true)
            if (!result.containsKey(key)) result[key] = value
        }
        return result
    }

    private fun encodeComponent(value: String): String {
        val out = StringBuilder(value.length)
        for (byte in value.toByteArray(StandardCharsets.UTF_8)) {
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (b < 0x80 && (c.isLetterOrDigit() || c in "-_.!~*'()")) {
                out.append(c)
            } else {
                out.append('%')
                out.append(HEX[b ushr 4])
                out.append(HEX[b and 0x0F])
            }
        }
        return out.toString()
    }

    private fun decodeComponent(value: String, plusAsSpace: Boolean = false): String {
        if (value.isEmpty()) return value
        val result = StringBuilder(value.length)
        val pending = ByteArrayOutputStream()
        fun flush() {
            if (pending.size() > 0) {
                result.append(String(pending.toByteArray(), StandardCharsets.UTF_8))
                pending.reset()
            }
        }
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hi = hexDigit(value[i + 1])
                val lo = hexDigit(value[i + 2])
                if (hi >= 0 && lo >= 0) {
                    pending.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            if (c == '+' && plusAsSpace) {
                flush()
                result.append(' ')
                i += 1
                continue
            }
            flush()
            result.append(c)
            i += 1
        }
        flush()
        return result.toString()
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
