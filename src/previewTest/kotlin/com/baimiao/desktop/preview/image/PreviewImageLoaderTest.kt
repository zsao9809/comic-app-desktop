package com.baimiao.desktop.preview.image

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.Uri
import coil3.decode.DataSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.toUri
import com.baimiao.desktop.preview.demo.DemoAssets
import com.baimiao.desktop.preview.demo.DemoImageFetcher
import com.baimiao.desktop.preview.demo.DemoImageUrl
import com.baimiao.desktop.preview.jm.JmImageCodec
import com.baimiao.desktop.preview.jm.JmImageFetcher
import com.baimiao.desktop.preview.jm.JmImageHeaders
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewImageLoaderTest {

    @Test
    fun `demo image urls parse safely and all twelve webp assets are bundled`() {
        assertEquals("demoimg://cover/demo_cover_1.webp", DemoImageUrl.cover("demo_cover_1.webp"))
        assertEquals("demoimg://page/demo_page_4.webp", DemoImageUrl.page("demo_page_4.webp"))
        assertEquals(
            DemoImageUrl.Asset("cover", "demo_cover_3.webp"),
            DemoImageUrl.parse("demoimg://cover/demo_cover_3.webp"),
        )
        assertEquals(
            DemoImageUrl.Asset("page", "demo_page_2.webp"),
            DemoImageUrl.parse("DEMOIMG://page/demo_page_2.webp"),
        )

        val invalidUrls = listOf(
            "",
            "https://example.com/demo_cover_1.webp",
            "jmimg://img/350234/2/00001.webp?path=%2Fmedia%2Fphotos%2F350234%2F00001.webp",
            "demoimg://banner/demo_cover_1.webp",
            "demoimg://cover/",
            "demoimg://cover/../demo_cover_1.webp",
            "demoimg://cover/nested/demo_cover_1.webp",
            "demoimg://cover/demo_cover_1.webp?x=1",
            "demoimg://page/demo page 1.webp",
        )
        for (raw in invalidUrls) {
            assertNull("expected null for $raw", DemoImageUrl.parse(raw))
        }

        val expectedAssets = (1..8).map { "demo_cover_$it.webp" } + (1..4).map { "demo_page_$it.webp" }
        assertEquals(12, expectedAssets.size)
        for (name in expectedAssets) {
            val bytes = DemoAssets.Default.read(name) ?: error("missing bundled asset $name")
            assertTrue("asset $name should be webp", bytes.isNotEmpty())
            assertEquals("image/webp", JmImageCodec.mimeType(bytes))
        }

        var loaderCalls = 0
        val counting = DemoAssets { loaderCalls++; byteArrayOf(1, 2, 3) }
        assertNull(counting.read("../demo_cover_1.webp"))
        assertNull(counting.read("nested/file.webp"))
        assertNull(counting.read(""))
        assertEquals(0, loaderCalls)
        assertArrayEquals(byteArrayOf(1, 2, 3), counting.read("ok.webp"))
        assertEquals(1, loaderCalls)
        assertArrayEquals(byteArrayOf(1, 2, 3), counting.read("ok.webp"))
        assertEquals(1, loaderCalls)
    }

    @Test
    fun `demo image fetcher serves classpath bytes and ignores other schemes`() = runBlocking {
        val imageLoader = newBareImageLoader()
        try {
            val options = Options(PlatformContext.INSTANCE)
            val factory = DemoImageFetcher(DemoAssets.Default)

            assertNull(factory.create("https://example.com/a.jpg".toUri(), options, imageLoader))
            assertNull(
                factory.create(
                    "jmimg://img/350234/2/00001.webp?path=%2Fmedia%2Fphotos%2F350234%2F00001.webp".toUri(),
                    options,
                    imageLoader,
                ),
            )

            val fetcher = factory.create("demoimg://page/demo_page_1.webp".toUri(), options, imageLoader)
                ?: error("no fetcher for demoimg URL")
            val result = fetcher.fetch() as SourceFetchResult
            assertEquals("image/webp", result.mimeType)
            assertEquals(DataSource.DISK, result.dataSource)
            val bytes = try {
                result.source.source().readByteArray()
            } finally {
                result.source.close()
            }
            assertArrayEquals(DemoAssets.Default.read("demo_page_1.webp"), bytes)

            val missing = factory.create("demoimg://cover/not_bundled.webp".toUri(), options, imageLoader)
                ?: error("no fetcher for missing demoimg asset")
            assertNull(missing.fetch())
        } finally {
            imageLoader.shutdown()
        }
    }

    @Test
    fun `register installs custom fetchers and preview okhttp factory ahead of defaults`() {
        val builder = ImageLoader.Builder(PlatformContext.INSTANCE)
            .memoryCache { null }
            .diskCache { null }
        PreviewImageLoader.register(builder, jmDownloader = null, okHttpClient = OkHttpClient())
        val imageLoader = builder.build()
        try {
            val uriFactories = imageLoader.components.fetcherFactories.filter { it.second == Uri::class }
            assertTrue("expected custom plus default Uri factories, got ${uriFactories.size}", uriFactories.size >= 3)
            assertTrue(uriFactories[0].first is JmImageFetcher)
            assertTrue(uriFactories[1].first is DemoImageFetcher)
            assertFalse(uriFactories[2].first is JmImageFetcher)
            assertFalse(uriFactories[2].first is DemoImageFetcher)
        } finally {
            imageLoader.shutdown()
        }

        val jmHeaders = PreviewImageLoader.imageRequestHeaders(
            "jmimg://img/350234/2/00001.webp?path=%2Fmedia%2Fphotos%2F350234%2F00001.webp",
        )
        assertEquals(JmImageHeaders.USER_AGENT, jmHeaders["User-Agent"])
        assertEquals(JmImageHeaders.X_REQUESTED_WITH, jmHeaders["X-Requested-With"])
        assertEquals(JmImageHeaders.REFERER, jmHeaders["Referer"])
        assertEquals(4, jmHeaders.size)
        assertTrue(PreviewImageLoader.imageRequestHeaders("https://example.com/a.jpg").isEmpty())
        assertTrue(PreviewImageLoader.imageRequestHeaders("demoimg://page/demo_page_1.webp").isEmpty())
    }

    private fun newBareImageLoader(): ImageLoader =
        ImageLoader.Builder(PlatformContext.INSTANCE)
            .memoryCache { null }
            .diskCache { null }
            .build()
}
