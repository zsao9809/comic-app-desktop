package com.baimiao.desktop.preview

import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.data.source.PreviewSourceDependencies
import com.baimiao.desktop.data.source.PreviewSourceProvider
import com.baimiao.desktop.preview.demo.DemoSource
import com.baimiao.desktop.preview.image.PreviewImageLoader
import com.baimiao.desktop.preview.jm.JmApi
import com.baimiao.desktop.preview.jm.JmConstants
import com.baimiao.desktop.preview.jm.JmCookieJar
import com.baimiao.desktop.preview.jm.JmDomainManager
import com.baimiao.desktop.preview.jm.JmImageDownloader
import com.baimiao.desktop.preview.jm.JmcomicSource
import com.baimiao.desktop.preview.sources.CopyMangaSource
import com.baimiao.desktop.preview.sources.FileEndpointPreferenceStore
import com.baimiao.desktop.preview.sources.ManhuasheSource
import com.baimiao.desktop.preview.sources.PreviewImageHeaders
import com.baimiao.desktop.preview.sources.ZaimanhuaSource
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Preview-only provider discovered through ServiceLoader.
 *
 * This class and everything it imports live in `src/preview`, which is compiled and packaged only
 * when `-Pbaimiao.edition=preview` is set. Release builds never include this class, the service
 * descriptor, or any preview source, endpoint, key or image fetcher.
 */
class DesktopPreviewSourceProvider : PreviewSourceProvider {
    private var initialized = false
    private var jmDownloader: JmImageDownloader? = null
    private var previewImageClient: OkHttpClient? = null
    private var cachedSources: List<ComicSource> = emptyList()

    @Synchronized
    private fun ensureInitialized(dependencies: PreviewSourceDependencies) {
        if (initialized) return
        val clock = dependencies.clock
        val cookieJar = JmCookieJar()
        val jmHeadersInterceptor = Interceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder().header("user-agent", JmConstants.USER_AGENT)
            if (original.url.encodedPath.startsWith("/media/")) {
                builder.header("x-requested-with", JmConstants.X_REQUESTED_WITH)
                builder.header("referer", JmConstants.DEFAULT_REFERER)
            }
            chain.proceed(builder.build())
        }
        val jmApiClient = dependencies.httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(cookieJar)
            .connectTimeout(JmConstants.API_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(JmConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(JmConstants.API_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(JmConstants.API_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .addInterceptor(jmHeadersInterceptor)
            .build()
        val jmImageClient = dependencies.httpClient.newBuilder()
            .connectTimeout(JmConstants.IMAGE_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(JmConstants.IMAGE_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(JmConstants.IMAGE_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(JmConstants.IMAGE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .addInterceptor(jmHeadersInterceptor)
            .build()
        val domains = JmDomainManager(
            storageFile = dependencies.paths.root.resolve("preview-jm-domains.json"),
            clock = clock,
            discoveryClient = jmApiClient,
        )
        val jmApi = JmApi(
            client = jmApiClient,
            domains = domains,
            backgroundScope = dependencies.scope,
            cookieJar = cookieJar,
            clock = clock,
        )
        val downloader = JmImageDownloader(
            client = jmImageClient,
            domains = domains,
            clock = clock,
        )
        val previewImageHttpClient = dependencies.httpClient.newBuilder()
            .addInterceptor { chain ->
                val original = chain.request()
                val extra = PreviewImageHeaders.forUrl(original.url.toString())
                if (extra.isEmpty()) {
                    chain.proceed(original)
                } else {
                    val builder = original.newBuilder()
                    extra.forEach { (name, value) -> builder.header(name, value) }
                    chain.proceed(builder.build())
                }
            }
            .build()
        val endpointStore = FileEndpointPreferenceStore(
            dependencies.paths.root.resolve("preview-source-endpoints.json"),
        )
        cachedSources = listOf(
            ManhuasheSource(dependencies.httpClient, endpointStore = endpointStore),
            ZaimanhuaSource(dependencies.httpClient, endpointStore = endpointStore),
            CopyMangaSource(dependencies.httpClient, endpointStore = endpointStore),
            JmcomicSource(api = jmApi, domains = domains),
            DemoSource(clock),
        )
        jmDownloader = downloader
        previewImageClient = previewImageHttpClient
        initialized = true
    }

    override fun createSources(dependencies: PreviewSourceDependencies): List<ComicSource> {
        ensureInitialized(dependencies)
        return cachedSources
    }

    override fun configureImageLoader(builder: coil3.ImageLoader.Builder, dependencies: PreviewSourceDependencies) {
        ensureInitialized(dependencies)
        PreviewImageLoader.register(
            builder = builder,
            jmDownloader = jmDownloader,
            okHttpClient = previewImageClient ?: dependencies.httpClient,
        )
    }

    override fun imageRequestHeaders(url: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers.putAll(PreviewImageHeaders.forUrl(url))
        headers.putAll(PreviewImageLoader.imageRequestHeaders(url))
        return headers
    }
}
