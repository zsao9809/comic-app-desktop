package com.baimiao.desktop.preview.demo

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads the bundled offline demo images from the classpath (`/demo/<fileName>`).
 *
 * In preview builds `src/preview/resources` is added to the main resources, so the 12 copied
 * `demo_*.webp` assets live under `/demo/`. Tests may pass a custom [loader].
 */
class DemoAssets(
    private val loader: (String) -> ByteArray? = ::loadClasspathAsset,
) {
    private val cache = ConcurrentHashMap<String, ByteArray>()

    fun read(fileName: String): ByteArray? {
        if (!isSafeFileName(fileName)) return null
        cache[fileName]?.let { return it }
        val bytes = loader(fileName) ?: return null
        cache[fileName] = bytes
        return bytes
    }

    fun clear() {
        cache.clear()
    }

    companion object {
        const val RESOURCE_DIR: String = "/demo/"

        val Default: DemoAssets = DemoAssets()

        fun isSafeFileName(fileName: String): Boolean =
            fileName.isNotEmpty() &&
                fileName.length <= 128 &&
                fileName != "." &&
                fileName != ".." &&
                fileName.none { it == '/' || it == '\\' || it == '\u0000' } &&
                fileName.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
    }
}

private fun loadClasspathAsset(fileName: String): ByteArray? {
    val stream = DemoAssets::class.java.getResourceAsStream(DemoAssets.RESOURCE_DIR + fileName) ?: return null
    return stream.use { it.readBytes() }
}

/**
 * Custom URL scheme for bundled demo images so Coil never touches the network:
 * - `demoimg://cover/<fileName>` for covers
 * - `demoimg://page/<fileName>` for chapter pages
 */
object DemoImageUrl {
    const val SCHEME: String = "demoimg"
    const val KIND_COVER: String = "cover"
    const val KIND_PAGE: String = "page"

    data class Asset(val kind: String, val fileName: String)

    fun cover(fileName: String): String = "$SCHEME://$KIND_COVER/$fileName"

    fun page(fileName: String): String = "$SCHEME://$KIND_PAGE/$fileName"

    fun parse(raw: String): Asset? {
        if (!raw.startsWith("$SCHEME://", ignoreCase = true)) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (!SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        val kind = uri.host?.lowercase() ?: return null
        if (kind != KIND_COVER && kind != KIND_PAGE) return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        val path = uri.path ?: return null
        val fileName = path.removePrefix("/")
        if (!DemoAssets.isSafeFileName(fileName)) return null
        return Asset(kind = kind, fileName = fileName)
    }
}
