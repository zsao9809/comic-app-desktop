package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.AppPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SourceRegistryEditionTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `release registers only official sources and preview registers all preview sources`() {
        val http = defaultSourceHttpClient("Baimiao-EditionTest/1.0")
        val provider = PreviewSourceProviderLoader.load()
        if (AppInfo.isPreview) {
            assertNotNull("Preview build must package a PreviewSourceProvider service", provider)
        } else {
            assertNull("Release build must not load a preview provider", provider)
        }
        val root = tempFolder.newFolder("data-root").toPath()
        val paths = AppPaths(root).also { it.ensureDirectories() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val deps = PreviewSourceDependencies(
                httpClient = http,
                downloadHttpClient = http,
                paths = paths,
                scope = scope,
                clock = { 1_000L },
            )
            val registry = SourceRegistry(http, provider, deps)
            if (AppInfo.isPreview) {
                assertNotNull(provider)
                assertEquals(
                    listOf("dongman", "mangadex", "manhuashe", "zaimanhua", "copymanga", "jmcomic", "demo"),
                    registry.all.map { it.id },
                )
                assertEquals(2, registry.official.size)
                assertEquals(5, registry.previewSources.size)
                val jm = registry.require("jmcomic")
                assertTrue(jm.isPreviewOnly)
                assertTrue(jm.isAdultContent)
                assertTrue(jm.requiresAgeConfirmation)
                assertTrue(jm.supportsNetworkReset)
                assertEquals(false, jm.capabilities.supportsDownload)
                assertTrue(registry.require("manhuashe").isPreviewOnly)
                assertTrue(registry.require("zaimanhua").isPreviewOnly)
                assertTrue(registry.require("copymanga").isPreviewOnly)
                assertTrue(registry.require("demo").isPreviewOnly)
                assertTrue(registry.previewSources.all { it.isPreviewOnly })
                assertTrue(registry.previewSources.any { it.diagnosticEndpoints().isNotEmpty() })
                val headers = provider!!.imageRequestHeaders("https://manhua.5um.net/x.jpg")
                assertTrue(headers.keys.any { it.equals("Referer", ignoreCase = true) })
            } else {
                assertEquals(listOf("dongman", "mangadex"), registry.all.map { it.id })
                assertEquals(2, registry.official.size)
                assertTrue(registry.previewSources.isEmpty())
                assertTrue(registry.all.all { it.isOfficial })
                // Defense in depth: even if a provider were passed to a release build it must be ignored.
                assertNull(registry.get("jmcomic"))
            }
        } finally {
            scope.cancel()
        }
    }
}
