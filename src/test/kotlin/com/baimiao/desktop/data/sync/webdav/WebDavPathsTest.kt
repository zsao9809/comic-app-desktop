package com.baimiao.desktop.data.sync.webdav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavPathsTest {
    private fun config(
        serverUrl: String = "https://dav.example.com/remote.php/dav/files/alice/",
        username: String = "alice",
        password: String = "secret",
        remoteDir: String = "Baimiao",
        fileName: String = "baimiao-sync.json",
    ) = WebDavConfig(
        serverUrl = serverUrl,
        username = username,
        password = password,
        remoteDir = remoteDir,
        fileName = fileName,
    )

    private fun expectWebDavException(block: () -> Unit): WebDavException {
        try {
            block()
        } catch (e: WebDavException) {
            assertTrue("错误信息应为中文可读提示", !e.message.isNullOrBlank())
            return e
        }
        throw AssertionError("应当抛出 WebDavException")
    }

    @Test
    fun defaultsMatchProtocol() {
        val config = WebDavConfig(
            serverUrl = "https://dav.example.com/",
            username = "user",
            password = "pass",
        )
        assertEquals("Baimiao", WebDavPaths.DEFAULT_REMOTE_DIR)
        assertEquals("baimiao-sync.json", WebDavPaths.DEFAULT_FILE_NAME)
        assertEquals("Baimiao", config.remoteDir)
        assertEquals("baimiao-sync.json", config.fileName)
    }

    @Test
    fun normalizeRejectsNonHttpsSchemes() {
        val invalid = listOf(
            "http://dav.example.com/",
            "http://dav.example.com/dav/",
            "ftp://dav.example.com/",
            "dav.example.com/dav/",
            "//dav.example.com/dav/",
            "",
            "   ",
        )
        for (url in invalid) {
            val error = expectWebDavException { WebDavPaths.normalize(config(serverUrl = url)) }
            assertTrue("应提示 HTTPS：${error.message}", error.message.orEmpty().contains("HTTPS"))
        }
    }

    @Test
    fun normalizeTrimsServerUrlAddsTrailingSlashAndKeepsPathPrefix() {
        val original = config(
            serverUrl = "  https://dav.example.com/remote.php/dav/files/alice  ",
            username = " alice ",
            password = " p@ss ",
        )
        val normalized = WebDavPaths.normalize(original)
        assertEquals("https://dav.example.com/remote.php/dav/files/alice/", normalized.serverUrl)
        assertEquals(" alice ", normalized.username)
        assertEquals(" p@ss ", normalized.password)
        assertEquals("Baimiao", normalized.remoteDir)
        assertEquals("baimiao-sync.json", normalized.fileName)

        assertEquals(
            "https://dav.example.com/",
            WebDavPaths.normalize(config(serverUrl = "https://dav.example.com")).serverUrl,
        )
        assertEquals(
            "https://dav.example.com/dav/",
            WebDavPaths.normalize(config(serverUrl = "https://dav.example.com/dav/")).serverUrl,
        )
        assertEquals(
            "https://dav.example.com/dav/",
            WebDavPaths.normalize(config(serverUrl = "https://dav.example.com/dav")).serverUrl,
        )
    }

    @Test
    fun normalizeRejectsQueryFragmentAndUserInfo() {
        val invalid = listOf(
            "https://dav.example.com/dav/?token=1",
            "https://dav.example.com/dav/?",
            "https://dav.example.com/dav/#section",
            "https://dav.example.com/dav/#",
            "https://user:pass@dav.example.com/dav/",
            "https://user@dav.example.com/dav/",
            "https://@dav.example.com/dav/",
        )
        for (url in invalid) {
            expectWebDavException { WebDavPaths.normalize(config(serverUrl = url)) }
        }
    }

    @Test
    fun normalizeRejectsMalformedHttpsUrls() {
        val invalid = listOf(
            "https://",
            "https:///dav",
            "https://:443/dav",
        )
        for (url in invalid) {
            expectWebDavException { WebDavPaths.normalize(config(serverUrl = url)) }
        }
    }

    @Test
    fun normalizeKeepsEncodedPrefixAndFileUrlDoesNotDoubleEncode() {
        val normalized = WebDavPaths.normalize(
            config(serverUrl = "https://dav.example.com/dav%20files", remoteDir = "/My Dir/"),
        )
        assertEquals("https://dav.example.com/dav%20files/", normalized.serverUrl)
        assertEquals("My Dir", normalized.remoteDir)
        assertEquals(
            "https://dav.example.com/dav%20files/My%20Dir/baimiao-sync.json",
            WebDavPaths.fileUrl(normalized).toString(),
        )
    }

    @Test
    fun normalizeRemoteDirTrimsOuterSlashesAndAllowsRoot() {
        assertEquals("", WebDavPaths.normalize(config(remoteDir = "")).remoteDir)
        assertEquals("", WebDavPaths.normalize(config(remoteDir = "/")).remoteDir)
        assertEquals("", WebDavPaths.normalize(config(remoteDir = "///")).remoteDir)
        assertEquals("a/b", WebDavPaths.normalize(config(remoteDir = "/a/b/")).remoteDir)
        assertEquals("a/b", WebDavPaths.normalize(config(remoteDir = "///a/b///")).remoteDir)
        assertEquals(
            " My Dir /子目录 ",
            WebDavPaths.normalize(config(remoteDir = " My Dir /子目录 ")).remoteDir,
        )
    }

    @Test
    fun normalizeRejectsInvalidRemoteDirSegments() {
        val invalid = listOf(
            "a//b",
            "a/./b",
            ".",
            "..",
            "./a",
            "a/../b",
            "a\\b",
            "a\u0000b",
            "a\tb",
            "a\nb",
            "a\rb",
            "a\u007fb",
            "a\u0080b",
            "a\u0085b",
            "a\u009fb",
        )
        for (dir in invalid) {
            expectWebDavException { WebDavPaths.normalize(config(remoteDir = dir)) }
        }
    }

    @Test
    fun normalizeValidatesAndPreservesFileName() {
        assertEquals(
            " my file.json ",
            WebDavPaths.normalize(config(fileName = " my file.json ")).fileName,
        )
        val invalid = listOf(
            "",
            ".",
            "..",
            "a..b",
            "...",
            "a/b.json",
            "a\\b.json",
            "a\u0000b.json",
            "a\tb.json",
            "a\nb.json",
            "a\u007fb.json",
            "a\u0085b.json",
        )
        for (name in invalid) {
            expectWebDavException { WebDavPaths.normalize(config(fileName = name)) }
        }
    }

    @Test
    fun directoryUrlsAreCumulativeAndPercentEncoded() {
        val urls = WebDavPaths.directoryUrls(
            config(
                serverUrl = "https://dav.example.com/dav/",
                remoteDir = "/同步 文件/漫画 目录/",
            ),
        ).map { it.toString() }
        assertEquals(
            listOf(
                "https://dav.example.com/dav/%E5%90%8C%E6%AD%A5%20%E6%96%87%E4%BB%B6",
                "https://dav.example.com/dav/%E5%90%8C%E6%AD%A5%20%E6%96%87%E4%BB%B6/" +
                    "%E6%BC%AB%E7%94%BB%20%E7%9B%AE%E5%BD%95",
            ),
            urls,
        )
    }

    @Test
    fun directoryUrlsEmptyForRootRemoteDir() {
        assertTrue(WebDavPaths.directoryUrls(config(remoteDir = "")).isEmpty())
        assertTrue(WebDavPaths.directoryUrls(config(remoteDir = "/")).isEmpty())
    }

    @Test
    fun directoryUrlsKeepExistingPathPrefixWithoutDoubleEncoding() {
        val urls = WebDavPaths.directoryUrls(
            config(serverUrl = "https://dav.example.com/dav%20files/", remoteDir = "a b/c"),
        ).map { it.toString() }
        assertEquals(
            listOf(
                "https://dav.example.com/dav%20files/a%20b",
                "https://dav.example.com/dav%20files/a%20b/c",
            ),
            urls,
        )
    }

    @Test
    fun fileUrlCombinesServerPrefixRemoteDirAndEncodedFileName() {
        val url = WebDavPaths.fileUrl(
            config(
                serverUrl = "https://dav.example.com/remote.php/dav/files/alice/",
                remoteDir = "Baimiao/子目录",
                fileName = "baimiao sync.json",
            ),
        ).toString()
        assertEquals(
            "https://dav.example.com/remote.php/dav/files/alice/Baimiao/" +
                "%E5%AD%90%E7%9B%AE%E5%BD%95/baimiao%20sync.json",
            url,
        )
        val rootUrl = WebDavPaths.fileUrl(
            config(
                serverUrl = "https://dav.example.com/dav",
                remoteDir = "",
                fileName = "sync.json",
            ),
        ).toString()
        assertEquals("https://dav.example.com/dav/sync.json", rootUrl)
    }

    @Test
    fun fileUrlAndDirectoryUrlsRejectInvalidConfig() {
        expectWebDavException { WebDavPaths.fileUrl(config(serverUrl = "http://dav.example.com/")) }
        expectWebDavException { WebDavPaths.directoryUrls(config(serverUrl = "http://dav.example.com/")) }
        expectWebDavException { WebDavPaths.fileUrl(config(fileName = "../x")) }
        expectWebDavException { WebDavPaths.directoryUrls(config(remoteDir = "a//b")) }
    }
}
