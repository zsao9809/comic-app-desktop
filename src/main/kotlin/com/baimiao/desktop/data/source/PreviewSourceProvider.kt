package com.baimiao.desktop.data.source

import coil3.ImageLoader
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.AppPaths
import com.baimiao.desktop.core.model.ComicSource
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient
import java.util.ServiceLoader

/** Services available to preview-only source implementations. Never contains preview-specific types. */
data class PreviewSourceDependencies(
    val httpClient: OkHttpClient,
    val downloadHttpClient: OkHttpClient,
    val paths: AppPaths,
    val scope: CoroutineScope,
    val clock: () -> Long = System::currentTimeMillis,
)

/**
 * SPI implemented only by `src/preview` sources. Release builds do not compile that source set or
 * package a provider/service file, so [PreviewSourceProviderLoader.load] returns null there.
 */
interface PreviewSourceProvider {
    fun createSources(dependencies: PreviewSourceDependencies): List<ComicSource>

    /** Preview-only image fetchers/HTTP headers (for example Referer headers or custom URI schemes). */
    fun configureImageLoader(builder: ImageLoader.Builder, dependencies: PreviewSourceDependencies) {}

    /** Extra headers required when downloading page images from preview CDNs. */
    fun imageRequestHeaders(url: String): Map<String, String> = emptyMap()
}

object PreviewSourceProviderLoader {
    const val SERVICE_RESOURCE = "META-INF/services/com.baimiao.desktop.data.source.PreviewSourceProvider"

    fun load(): PreviewSourceProvider? {
        if (!AppInfo.isPreview) return null
        return try {
            val loader = ServiceLoader.load(
                PreviewSourceProvider::class.java,
                PreviewSourceProvider::class.java.classLoader,
            )
            loader.firstOrNull()
        } catch (t: Throwable) {
            System.err.println("预览内容源加载失败：${t.message ?: t::class.simpleName}")
            null
        }
    }
}
