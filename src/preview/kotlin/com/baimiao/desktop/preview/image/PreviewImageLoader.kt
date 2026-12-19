package com.baimiao.desktop.preview.image

import coil3.ImageLoader
import coil3.Uri
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.baimiao.desktop.preview.demo.DemoAssets
import com.baimiao.desktop.preview.demo.DemoImageFetcher
import com.baimiao.desktop.preview.jm.JmImageDownloader
import com.baimiao.desktop.preview.jm.JmImageFetcher
import com.baimiao.desktop.preview.jm.JmImageHeaders
import okhttp3.OkHttpClient

/**
 * Single image-loading integration hook for preview builds, intended to be called from
 * `PreviewSourceProvider.configureImageLoader`.
 *
 * Registers Coil factories in this order (all typed on [Uri], because Coil maps String models to
 * Uri before selecting a fetcher):
 * 1. [JmImageFetcher] for `jmimg://` page/cover URLs (host failover, strip descrambling, cache);
 * 2. [DemoImageFetcher] for `demoimg://` bundled offline assets;
 * 3. Coil's network fetcher bound to [okHttpClient], so http/https images use the preview HTTP
 *    stack (for example a Referer-aware client) instead of the ServiceLoader default client.
 *
 * Each custom factory returns null for models it does not own, so other schemes continue through
 * the remaining fetchers. Note that `ImageLoader.Builder.components {}` replaces the builder's
 * component registry, so this should be the single `components { }` call on the preview builder.
 */
object PreviewImageLoader {
    private const val JM_SCHEME_PREFIX: String = "jmimg://"

    fun register(
        builder: ImageLoader.Builder,
        jmDownloader: JmImageDownloader?,
        okHttpClient: OkHttpClient,
        demoAssets: DemoAssets? = null,
    ) {
        val assets = demoAssets ?: DemoAssets.Default
        builder.components {
            add(JmImageFetcher(jmDownloader), Uri::class)
            add(DemoImageFetcher(assets), Uri::class)
            add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }), Uri::class)
        }
    }

    /** Headers for preview page-image requests made outside Coil; empty for non-JM URLs. */
    fun imageRequestHeaders(url: String): Map<String, String> =
        if (url.startsWith(JM_SCHEME_PREFIX, ignoreCase = true)) {
            JmImageHeaders.imageRequestHeaders()
        } else {
            emptyMap()
        }
}
