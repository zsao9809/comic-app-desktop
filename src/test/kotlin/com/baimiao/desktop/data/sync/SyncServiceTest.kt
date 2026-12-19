package com.baimiao.desktop.data.sync

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.data.db.AppDatabase
import com.baimiao.desktop.data.db.LibraryRepository
import com.baimiao.desktop.data.db.ProgressUpdate
import com.baimiao.desktop.data.sync.webdav.SecretCipher
import com.baimiao.desktop.data.sync.webdav.WebDavClient
import com.baimiao.desktop.data.sync.webdav.WebDavConfig
import com.baimiao.desktop.data.sync.webdav.WebDavConfigStore
import com.baimiao.desktop.data.sync.webdav.WebDavException
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var root: Path
    private lateinit var db: AppDatabase
    private lateinit var repository: LibraryRepository
    private lateinit var configFile: Path
    private lateinit var configStore: WebDavConfigStore
    private lateinit var recoveryStore: SyncRecoveryStore
    private lateinit var fakeClient: FakeWebDavClient
    private lateinit var service: SyncService

    private val codec = SyncPackageCodec()
    private var now: Long = 1_000L
    private var serviceNow: Long = 9_999_000L

    @Before
    fun setUp() {
        root = tempFolder.root.toPath()
        db = AppDatabase(root.resolve("baimiao.db"))
        repository = LibraryRepository(db) { now }
        configFile = root.resolve("webdav-config.json")
        configStore = WebDavConfigStore(configFile, FakeCipher())
        recoveryStore = SyncRecoveryStore(root.resolve("recovery"))
        fakeClient = FakeWebDavClient()
        service = SyncService(
            repository = repository,
            webDavClient = fakeClient,
            configStore = configStore,
            recoveryStore = recoveryStore,
            clock = { serviceNow },
            source = "windows",
        )
    }

    @After
    fun tearDown() {
        runBlocking { db.close() }
    }

    // ---------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------

    private class FakeCipher : SecretCipher {
        override fun encrypt(plain: String): String =
            "fake:" + Base64.getEncoder().encodeToString(plain.toByteArray(StandardCharsets.UTF_8))

        override fun decrypt(encoded: String): String {
            require(encoded.startsWith("fake:")) { "invalid ciphertext" }
            return String(Base64.getDecoder().decode(encoded.removePrefix("fake:")), StandardCharsets.UTF_8)
        }
    }

    private class FailingCipher(private val error: Exception) : SecretCipher {
        override fun encrypt(plain: String): String = throw error
        override fun decrypt(encoded: String): String = throw error
    }

    private class FakeWebDavClient : WebDavClient {
        var testError: Exception? = null
        var downloadError: Exception? = null
        var uploadError: Exception? = null
        var downloadResult: String? = null
        val testCalls = mutableListOf<WebDavConfig>()
        val downloadCalls = mutableListOf<WebDavConfig>()
        val uploadCalls = mutableListOf<Pair<WebDavConfig, String>>()

        override suspend fun testConnection(config: WebDavConfig) {
            testCalls += config
            testError?.let { throw it }
        }

        override suspend fun download(config: WebDavConfig): String? {
            downloadCalls += config
            downloadError?.let { throw it }
            return downloadResult
        }

        override suspend fun upload(config: WebDavConfig, text: String) {
            uploadCalls += config to text
            uploadError?.let { throw it }
        }
    }

    private fun config(password: String = "secret-pass") = WebDavConfig(
        serverUrl = "https://dav.example.test/remote.php/dav/files/user/",
        username = "user",
        password = password,
        remoteDir = "Baimiao",
        fileName = "baimiao-sync.json",
    )

    private fun shelf(
        id: String,
        title: String,
        updatedAt: Long,
        addedAt: Long = 100L,
        status: String = "ongoing",
        contentRating: String = "safe",
    ) = SyncBookshelfRow(
        comic = SyncComic(
            sourceId = "dongman",
            id = id,
            title = title,
            status = status,
            contentRating = contentRating,
        ),
        addedAt = addedAt,
        updatedAt = updatedAt,
    )

    private fun history(
        mangaId: String,
        updatedAt: Long,
        title: String = "历史-$mangaId",
        chapterId: String = "ch-$mangaId",
        pageIndex: Int = 0,
        pageCount: Int = 0,
    ) = SyncHistoryRow(
        sourceId = "dongman",
        mangaId = mangaId,
        comicTitle = title,
        chapterId = chapterId,
        chapterTitle = "章-$chapterId",
        pageIndex = pageIndex,
        pageCount = pageCount,
        updatedAt = updatedAt,
    )

    private fun progress(
        chapterId: String,
        updatedAt: Long,
        mangaId: String = "m-$chapterId",
        pageIndex: Int = 0,
        pageCount: Int = 0,
        completed: Boolean = false,
        markedRead: Boolean = false,
        verticalOffset: Int = 0,
    ) = SyncProgressRow(
        sourceId = "dongman",
        chapterId = chapterId,
        mangaId = mangaId,
        mangaTitle = "作品-$mangaId",
        chapterTitle = "章-$chapterId",
        pageIndex = pageIndex,
        pageCount = pageCount,
        verticalOffset = verticalOffset,
        completed = completed,
        markedRead = markedRead,
        updatedAt = updatedAt,
    )

    private fun packageJson(
        tables: SyncTables,
        exportedAt: Long = 123_456L,
        source: String = "android",
    ): String = codec.encode(
        SyncPackage(
            source = source,
            exportedAt = exportedAt,
            tables = tables,
        ),
    )

    private suspend fun seedLocal() {
        now = 100L
        repository.addToBookshelf(
            Comic(
                sourceId = "dongman",
                id = "local",
                title = "本地作品",
                status = PublicationStatus.ONGOING,
                contentRating = ContentRating.SAFE,
                tags = listOf("本地标签"),
            ),
        )
        now = 110L
        repository.saveProgress(
            ProgressUpdate(
                sourceId = "dongman",
                mangaId = "local",
                comicTitle = "本地作品",
                chapterId = "local-ch",
                chapterTitle = "本地章",
                pageIndex = 1,
                pageCount = 10,
                verticalOffset = 10,
                updatedAt = 120L,
            ),
        )
        now = 130L
        repository.addSearchQuery("保留搜索")
        repository.upsertComicCache(
            Comic(sourceId = "dongman", id = "cache", title = "缓存作品"),
            listOf(Chapter(sourceId = "dongman", id = "cache-ch", mangaId = "cache", title = "缓存章", pageCount = 5)),
        )
    }

    private fun saveConfig(config: WebDavConfig = config()) {
        service.saveWebDavConfig(config)
    }

    private suspend fun expectSyncError(label: String, block: suspend () -> Unit): SyncException {
        try {
            block()
        } catch (e: SyncException) {
            assertFalse("[$label] 异常消息不应为空", e.message.isNullOrBlank())
            return e
        }
        fail("[$label] 应抛出 SyncException")
        throw AssertionError("unreachable")
    }

    private suspend fun expectCancellation(
        label: String,
        expected: CancellationException,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            assertSame("[$label] 应重抛原取消异常", expected, e)
            return
        }
        fail("[$label] 应重抛 CancellationException")
    }

    private fun names(dir: Path): List<String> =
        Files.newDirectoryStream(dir).use { stream -> stream.map { it.fileName.toString() }.sorted() }

    // ---------------------------------------------------------------------
    // Config / test connection
    // ---------------------------------------------------------------------

    @Test
    fun loadSaveConfigAndTestConnectionWrapErrorsWithoutLeakingPassword() {
        runBlocking {
            assertNull(service.loadWebDavConfig())

            val cfg = config()
            saveConfig(cfg)
            assertTrue(Files.isRegularFile(configFile))
            val rawConfigFile = Files.readString(configFile, StandardCharsets.UTF_8)
            assertFalse(rawConfigFile.contains("secret-pass"))
            assertEquals(cfg, service.loadWebDavConfig())

            service.testConnection(cfg)
            assertEquals(listOf(cfg), fakeClient.testCalls)

            val webDavError = WebDavException("认证失败（HTTP 401），请检查用户名和密码。")
            fakeClient.testError = webDavError
            val wrapped = expectSyncError("testConnection WebDavException") {
                service.testConnection(cfg)
            }
            assertEquals("认证失败（HTTP 401），请检查用户名和密码。", wrapped.message)
            assertSame(webDavError, wrapped.cause)
            assertFalse(wrapped.message.orEmpty().contains(cfg.password))

            val cancel = CancellationException("cancelled-test-connection")
            fakeClient.testError = cancel
            expectCancellation("testConnection cancellation", cancel) {
                service.testConnection(cfg)
            }

            val failingStore = WebDavConfigStore(
                root.resolve("failing-config.json"),
                FailingCipher(WebDavException("加密失败提示")),
            )
            val failingService = SyncService(
                repository = repository,
                webDavClient = fakeClient,
                configStore = failingStore,
                recoveryStore = recoveryStore,
            )
            val saveError = expectSyncError("save config WebDavException") {
                failingService.saveWebDavConfig(cfg)
            }
            assertEquals("加密失败提示", saveError.message)
            assertTrue(saveError.cause is WebDavException)

            // 配置文件损坏时 load 返回 null，不抛出泄漏信息的异常
            Files.writeString(configFile, "not-json", StandardCharsets.UTF_8)
            assertNull(service.loadWebDavConfig())
        }
    }

    // ---------------------------------------------------------------------
    // Export / import files
    // ---------------------------------------------------------------------

    @Test
    fun exportPackageJsonAndExportToFileWriteAtomicUtf8WithCounts() {
        runBlocking {
            seedLocal()
            serviceNow = 9_999L
            val exported = service.exportPackageJson()
            val pkg = codec.decode(exported)
            assertEquals("windows", pkg.source)
            assertEquals(9_999L, pkg.exportedAt)
            assertEquals(1, pkg.tables.bookshelf.size)
            assertEquals(1, pkg.tables.history.size)
            assertEquals(1, pkg.tables.chapterProgress.size)
            assertEquals("ongoing", pkg.tables.bookshelf.single().comic.status)

            val nestedDir = root.resolve("exports/nested")
            val target = nestedDir.resolve("baimiao-sync.json")
            val result = service.exportToFile(target)
            assertEquals(SyncTableCounts(1, 1, 1), result.counts)
            assertEquals("导出完成：书架 1，历史 1，进度 1", result.message)
            assertTrue(Files.isRegularFile(target))
            assertEquals(listOf("baimiao-sync.json"), names(nestedDir))
            assertEquals(exported, Files.readString(target, StandardCharsets.UTF_8))

            // 覆盖已有文件：仍是原子替换且无临时文件残留
            serviceNow = 10_000L
            val second = service.exportToFile(target)
            assertEquals("导出完成：书架 1，历史 1，进度 1", second.message)
            assertEquals(listOf("baimiao-sync.json"), names(nestedDir))
            val secondText = Files.readString(target, StandardCharsets.UTF_8)
            assertTrue(secondText.contains("\"exportedAt\":10000"))
            assertEquals(10_000L, codec.decode(secondText).exportedAt)

            // 目标父路径是普通文件：失败为可读 SyncException 且不破坏文件
            val blocker = root.resolve("blocker-file")
            Files.writeString(blocker, "keep", StandardCharsets.UTF_8)
            val badTarget = blocker.resolve("out.json")
            val writeError = expectSyncError("export failure") {
                service.exportToFile(badTarget)
            }
            assertTrue(writeError.message.orEmpty().contains("导出"))
            assertEquals("keep", Files.readString(blocker, StandardCharsets.UTF_8))
        }
    }

    @Test
    fun importMergeJsonValidatesThenMergesAndInvalidInputLeavesLocalUntouched() {
        runBlocking {
            seedLocal()
            val cloudTables = SyncTables(
                bookshelf = listOf(
                    shelf("local", "云端更新本地", updatedAt = 200L, addedAt = 50L),
                    shelf("new", "云端新增", updatedAt = 300L),
                ),
                history = listOf(
                    history("local", updatedAt = 300L, title = "云端新历史", chapterId = "new-ch", pageIndex = 1, pageCount = 10),
                ),
                chapterProgress = listOf(
                    progress(
                        chapterId = "local-ch",
                        updatedAt = 400L,
                        mangaId = "local",
                        pageIndex = 2,
                        pageCount = 10,
                        completed = true,
                        markedRead = true,
                        verticalOffset = 30,
                    ),
                ),
            )
            val result = service.importMergeJson(packageJson(cloudTables))
            assertEquals(SyncTableCounts(2, 1, 1), result.counts)
            assertEquals("导入完成：书架 2，历史 1，进度 1", result.message)
            assertEquals("云端更新本地", repository.getBookshelfItem("dongman", "local")!!.comic.title)
            assertEquals(50L, repository.getBookshelfItem("dongman", "local")!!.addedAt)
            assertEquals("云端新增", repository.getBookshelfItem("dongman", "new")!!.comic.title)
            val historyItem = repository.getHistory("dongman", "local")!!
            assertEquals("云端新历史", historyItem.comicTitle)
            assertEquals("new-ch", historyItem.chapterId)
            val progressItem = repository.getProgressForChapter("dongman", "local-ch")!!
            assertEquals(2, progressItem.pageIndex)
            assertEquals(10, progressItem.pageCount)
            assertEquals(30, progressItem.verticalOffset)
            assertTrue(progressItem.completed)
            assertTrue(progressItem.markedRead)
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertNotNull(repository.getCachedComic("dongman", "cache"))

            val before = repository.exportSyncTables()
            expectSyncError("invalid JSON import") {
                service.importMergeJson("{not-json")
            }
            val invalidPackage = """{"format":"baimiao-sync","formatVersion":1,"source":"android","tables":{"bookshelf":[{"comic":{"sourceId":"dongman","id":"bad","title":"坏","status":"bogus","contentRating":"safe"},"addedAt":1,"updatedAt":2}]}}"""
            expectSyncError("invalid enum import") {
                service.importMergeJson(invalidPackage)
            }
            assertEquals(before, repository.exportSyncTables())
            assertFalse(repository.isInBookshelf("dongman", "bad"))
        }
    }

    @Test
    fun importMergeFromFileHandlesValidMissingDirectoryOversizeAndInvalidUtf8() {
        runBlocking {
            seedLocal()
            val validFile = root.resolve("import-valid.json")
            Files.writeString(
                validFile,
                packageJson(SyncTables(bookshelf = listOf(shelf("file-new", "文件导入", updatedAt = 300L)))),
                StandardCharsets.UTF_8,
            )
            val result = service.importMergeFromFile(validFile)
            assertEquals(SyncTableCounts(2, 1, 1), result.counts)
            assertEquals("导入完成：书架 2，历史 1，进度 1", result.message)
            assertEquals("文件导入", repository.getBookshelfItem("dongman", "file-new")!!.comic.title)

            val before = repository.exportSyncTables()

            val missing = root.resolve("missing-sync.json")
            val missingError = expectSyncError("missing file") {
                service.importMergeFromFile(missing)
            }
            assertTrue(missingError.message.orEmpty().contains("不存在"))

            val directory = root.resolve("import-dir")
            Files.createDirectory(directory)
            expectSyncError("directory") {
                service.importMergeFromFile(directory)
            }

            val oversizeFile = root.resolve("oversize.json")
            RandomAccessFile(oversizeFile.toFile(), "rw").use { file ->
                file.setLength(MAX_SYNC_BYTES + 1L)
            }
            val oversizeError = expectSyncError("oversize file") {
                service.importMergeFromFile(oversizeFile)
            }
            assertTrue(oversizeError.message.orEmpty().contains("32 MiB"))
            assertTrue(oversizeError.message.orEmpty().contains("过大"))

            val badUtf8 = root.resolve("bad-utf8.json")
            Files.write(badUtf8, byteArrayOf(0xC3.toByte(), 0x28))
            val utf8Error = expectSyncError("invalid UTF-8") {
                service.importMergeFromFile(badUtf8)
            }
            assertTrue(utf8Error.message.orEmpty().contains("UTF-8"))

            val badJson = root.resolve("bad-json.json")
            Files.writeString(badJson, "not-json", StandardCharsets.UTF_8)
            expectSyncError("invalid JSON file") {
                service.importMergeFromFile(badJson)
            }

            assertEquals(before, repository.exportSyncTables())
        }
    }

    @Test
    fun overwriteImportWritesRecoverySnapshotRotatesAndPreservesOtherState() {
        runBlocking {
            seedLocal()
            val cfg = config()
            saveConfig(cfg)
            val configBytesBefore = Files.readAllBytes(configFile)
            val preOverwriteTables = repository.exportSyncTables()
            serviceNow = 7_000L

            val incoming = SyncTables(
                bookshelf = listOf(shelf("imported", "导入作品", updatedAt = 50L, addedAt = 40L)),
                history = listOf(history("imported", updatedAt = 60L, title = "导入历史", chapterId = "imp-ch", pageIndex = 1, pageCount = 5)),
                chapterProgress = listOf(
                    progress("imp-ch", updatedAt = 60L, mangaId = "imported", pageIndex = 1, pageCount = 5, completed = true),
                ),
            )
            val result = service.overwriteImportJson(packageJson(incoming))
            assertEquals(SyncTableCounts(1, 1, 1), result.counts)
            assertEquals("覆盖导入完成：书架 1，历史 1，进度 1", result.message)

            assertFalse(repository.isInBookshelf("dongman", "local"))
            assertNull(repository.getHistory("dongman", "local"))
            assertNull(repository.getProgressForChapter("dongman", "local-ch"))
            val importedItem = repository.getBookshelfItem("dongman", "imported")!!
            assertEquals("导入作品", importedItem.comic.title)
            assertEquals(40L, importedItem.addedAt)
            assertEquals("导入历史", repository.getHistory("dongman", "imported")!!.comicTitle)
            assertEquals(SyncTableCounts(1, 1, 1), repository.exportSyncTables().let {
                SyncTableCounts(it.bookshelf.size, it.history.size, it.chapterProgress.size)
            })

            // 恢复快照为覆盖前本地三表
            assertTrue(Files.isRegularFile(recoveryStore.latestFile))
            assertFalse(Files.exists(recoveryStore.previousFile))
            val snapshot = codec.decode(Files.readString(recoveryStore.latestFile, StandardCharsets.UTF_8))
            assertEquals("windows", snapshot.source)
            assertEquals(7_000L, snapshot.exportedAt)
            assertEquals(preOverwriteTables, snapshot.tables)
            assertEquals(listOf("latest.json"), names(recoveryStore.latestFile.parent))

            // 其它状态未动
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertNotNull(repository.getCachedComic("dongman", "cache"))
            assertEquals(cfg, service.loadWebDavConfig())
            assertTrue(configBytesBefore.contentEquals(Files.readAllBytes(configFile)))
            assertTrue(fakeClient.downloadCalls.isEmpty())
            assertTrue(fakeClient.uploadCalls.isEmpty())

            // 第二次覆盖导入前先写新快照，旧快照轮换到 previous.json
            now = 500L
            repository.addToBookshelf(
                Comic(sourceId = "dongman", id = "extra", title = "额外作品", status = PublicationStatus.ONGOING, contentRating = ContentRating.SAFE),
            )
            val secondPreTables = repository.exportSyncTables()
            val secondResult = service.overwriteImportJson(packageJson(SyncTables()))
            assertEquals(SyncTableCounts(0, 0, 0), secondResult.counts)
            assertEquals("覆盖导入完成：书架 0，历史 0，进度 0", secondResult.message)
            assertTrue(repository.exportSyncTables().bookshelf.isEmpty())
            assertTrue(repository.exportSyncTables().history.isEmpty())
            assertTrue(repository.exportSyncTables().chapterProgress.isEmpty())
            assertEquals(
                secondPreTables,
                codec.decode(Files.readString(recoveryStore.latestFile, StandardCharsets.UTF_8)).tables,
            )
            assertEquals(
                preOverwriteTables,
                codec.decode(Files.readString(recoveryStore.previousFile, StandardCharsets.UTF_8)).tables,
            )
            assertEquals(listOf("latest.json", "previous.json"), names(recoveryStore.latestFile.parent))
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertNotNull(repository.getCachedComic("dongman", "cache"))
        }
    }

    @Test
    fun overwriteImportAbortsOnInvalidInputOrRecoveryFailureWithoutTouchingLocalData() {
        runBlocking {
            seedLocal()
            val before = repository.exportSyncTables()
            val cloudTables = SyncTables(bookshelf = listOf(shelf("would-be", "不应导入", updatedAt = 500L)))

            // 输入非法：连恢复快照都不写
            expectSyncError("invalid overwrite input") {
                service.overwriteImportJson("{bad")
            }
            assertFalse(Files.exists(recoveryStore.latestFile))
            assertEquals(before, repository.exportSyncTables())

            // 恢复快照轮换失败（previous.json 为目录）：中止覆盖导入，本地不变
            val oldSnapshotJson = packageJson(
                SyncTables(bookshelf = listOf(shelf("old-snapshot", "旧快照", updatedAt = 10L))),
                exportedAt = 888L,
                source = "windows",
            )
            recoveryStore.saveSnapshot(oldSnapshotJson)
            Files.createDirectory(recoveryStore.previousFile)
            val failure = expectSyncError("recovery rotation failure") {
                service.overwriteImportJson(packageJson(cloudTables))
            }
            assertTrue(failure.message.orEmpty().contains("恢复快照"))
            assertEquals(before, repository.exportSyncTables())
            assertFalse(repository.isInBookshelf("dongman", "would-be"))
            assertEquals(oldSnapshotJson, Files.readString(recoveryStore.latestFile, StandardCharsets.UTF_8))
            assertTrue(Files.isDirectory(recoveryStore.previousFile))
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertNotNull(repository.getCachedComic("dongman", "cache"))
        }
    }

    @Test
    fun overwriteImportFromFileReadsAndValidatesFile() {
        runBlocking {
            seedLocal()
            val validFile = root.resolve("overwrite-valid.json")
            Files.writeString(
                validFile,
                packageJson(SyncTables(bookshelf = listOf(shelf("file-imported", "文件覆盖", updatedAt = 20L, addedAt = 10L)))),
                StandardCharsets.UTF_8,
            )
            val result = service.overwriteImportFromFile(validFile)
            assertEquals(SyncTableCounts(1, 0, 0), result.counts)
            assertEquals("覆盖导入完成：书架 1，历史 0，进度 0", result.message)
            assertTrue(repository.isInBookshelf("dongman", "file-imported"))
            assertFalse(repository.isInBookshelf("dongman", "local"))
            assertTrue(Files.isRegularFile(recoveryStore.latestFile))

            val before = repository.exportSyncTables()
            val latestBefore = Files.readString(recoveryStore.latestFile, StandardCharsets.UTF_8)
            expectSyncError("overwrite missing file") {
                service.overwriteImportFromFile(root.resolve("missing-overwrite.json"))
            }
            assertEquals(before, repository.exportSyncTables())
            assertEquals(latestBefore, Files.readString(recoveryStore.latestFile, StandardCharsets.UTF_8))
        }
    }

    // ---------------------------------------------------------------------
    // Clear
    // ---------------------------------------------------------------------

    @Test
    fun clearLocalSyncDataOnlyClearsThreeSyncTables() {
        runBlocking {
            seedLocal()
            val cfg = config()
            saveConfig(cfg)
            recoveryStore.saveSnapshot(packageJson(SyncTables()))
            val recoveryBytesBefore = Files.readAllBytes(recoveryStore.latestFile)
            val cachedBefore = repository.getCachedComic("dongman", "cache")

            val result = service.clearLocalSyncData()
            assertEquals(SyncTableCounts(0, 0, 0), result.counts)
            assertEquals("本机同步数据已清空", result.message)

            val tables = repository.exportSyncTables()
            assertTrue(tables.bookshelf.isEmpty())
            assertTrue(tables.history.isEmpty())
            assertTrue(tables.chapterProgress.isEmpty())
            assertFalse(repository.isInBookshelf("dongman", "local"))
            assertNull(repository.getHistory("dongman", "local"))
            assertNull(repository.getProgressForChapter("dongman", "local-ch"))

            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertEquals(cachedBefore, repository.getCachedComic("dongman", "cache"))
            assertEquals(cfg, service.loadWebDavConfig())
            assertTrue(recoveryBytesBefore.contentEquals(Files.readAllBytes(recoveryStore.latestFile)))
            assertTrue(fakeClient.downloadCalls.isEmpty())
            assertTrue(fakeClient.uploadCalls.isEmpty())
        }
    }

    // ---------------------------------------------------------------------
    // Upload / download / synchronize
    // ---------------------------------------------------------------------

    @Test
    fun uploadAndDownloadMergeHappyPathAnd404AndErrors() {
        runBlocking {
            // 未保存配置
            val noConfigUpload = expectSyncError("upload without config") { service.upload() }
            assertEquals("请先保存 WebDAV 配置。", noConfigUpload.message)
            val noConfigDownload = expectSyncError("download without config") { service.downloadMerge() }
            assertEquals("请先保存 WebDAV 配置。", noConfigDownload.message)

            seedLocal()
            val cfg = config()
            saveConfig(cfg)
            serviceNow = 5_000L

            val uploadResult = service.upload()
            assertEquals(SyncTableCounts(1, 1, 1), uploadResult.counts)
            assertEquals("上传完成：书架 1，历史 1，进度 1", uploadResult.message)
            assertEquals(1, fakeClient.uploadCalls.size)
            assertTrue(fakeClient.downloadCalls.isEmpty())
            val (uploadedConfig, uploadedText) = fakeClient.uploadCalls.single()
            assertEquals(cfg, uploadedConfig)
            assertFalse(uploadedText.contains("secret-pass"))
            val uploadedPkg = codec.decode(uploadedText)
            assertEquals("windows", uploadedPkg.source)
            assertEquals(5_000L, uploadedPkg.exportedAt)
            assertEquals(1, uploadedPkg.tables.bookshelf.size)
            assertEquals(1, uploadedPkg.tables.history.size)
            assertEquals(1, uploadedPkg.tables.chapterProgress.size)

            // 上传失败：WebDavException 包装 SyncException，本地不变
            val uploadError = WebDavException("上传云端失败提示")
            fakeClient.uploadError = uploadError
            val wrappedUpload = expectSyncError("upload failure") { service.upload() }
            assertEquals("上传云端失败提示", wrappedUpload.message)
            assertSame(uploadError, wrappedUpload.cause)
            assertEquals(1, repository.exportSyncTables().bookshelf.size)
            assertEquals(2, fakeClient.uploadCalls.size)
            fakeClient.uploadError = null
            fakeClient.uploadCalls.clear()

            // 下载合并 404（云端无文件）
            fakeClient.downloadResult = null
            val before404 = repository.exportSyncTables()
            val notFound = expectSyncError("download 404") { service.downloadMerge() }
            assertEquals("云端尚无同步文件，未改动本地。", notFound.message)
            assertEquals(before404, repository.exportSyncTables())
            assertTrue(fakeClient.uploadCalls.isEmpty())

            // 下载合并成功：LWW 合并，不上传
            val cloudTables = SyncTables(
                bookshelf = listOf(
                    shelf("local", "云端覆盖本地", updatedAt = 200L),
                    shelf("cloud", "云端作品", updatedAt = 300L),
                ),
                history = listOf(history("cloud", updatedAt = 300L)),
                chapterProgress = listOf(progress("cloud-ch", updatedAt = 300L, mangaId = "cloud")),
            )
            fakeClient.downloadResult = packageJson(cloudTables)
            val downloadResult = service.downloadMerge()
            assertEquals(SyncTableCounts(2, 2, 2), downloadResult.counts)
            assertEquals("下载合并完成：书架 2，历史 2，进度 2", downloadResult.message)
            assertTrue(fakeClient.uploadCalls.isEmpty()) // 未上传
            assertEquals("云端覆盖本地", repository.getBookshelfItem("dongman", "local")!!.comic.title)
            assertTrue(repository.isInBookshelf("dongman", "cloud"))
            assertEquals("历史-cloud", repository.getHistory("dongman", "cloud")!!.comicTitle)
            assertNotNull(repository.getProgressForChapter("dongman", "cloud-ch"))

            // 下载合并校验失败：不改本地
            val beforeInvalid = repository.exportSyncTables()
            fakeClient.downloadResult = """{"format":"baimiao-sync","formatVersion":1,"source":"android","tables":{"bookshelf":[{"comic":{"sourceId":"dongman","id":"bad","title":"坏","status":"bogus","contentRating":"safe"},"addedAt":1,"updatedAt":2}]}}"""
            expectSyncError("download invalid package") { service.downloadMerge() }
            assertEquals(beforeInvalid, repository.exportSyncTables())

            // WebDavException 与取消传播
            val downloadError = WebDavException("下载失败提示")
            fakeClient.downloadError = downloadError
            val wrappedDownload = expectSyncError("download WebDavException") { service.downloadMerge() }
            assertEquals("下载失败提示", wrappedDownload.message)
            assertSame(downloadError, wrappedDownload.cause)
            assertFalse(wrappedDownload.message.orEmpty().contains("secret-pass"))

            val cancel = CancellationException("cancel-download")
            fakeClient.downloadError = cancel
            expectCancellation("download cancellation", cancel) { service.downloadMerge() }
        }
    }

    @Test
    fun synchronizeCreatesCloudFileWhenMissing() {
        runBlocking {
            saveConfig()
            seedLocal()
            serviceNow = 6_000L
            fakeClient.downloadResult = null

            val result = service.synchronize()
            assertEquals(SyncTableCounts(1, 1, 1), result.counts)
            assertEquals("同步完成，已创建云端文件：书架 1，历史 1，进度 1", result.message)
            assertEquals(1, fakeClient.downloadCalls.size)
            assertEquals(1, fakeClient.uploadCalls.size)
            assertEquals(config(), fakeClient.downloadCalls.single())
            assertEquals(config(), fakeClient.uploadCalls.single().first)
            val uploaded = codec.decode(fakeClient.uploadCalls.single().second)
            assertEquals("windows", uploaded.source)
            assertEquals(6_000L, uploaded.exportedAt)
            assertEquals(repository.exportSyncTables(), uploaded.tables)
            assertFalse(fakeClient.uploadCalls.single().second.contains("secret-pass"))
        }
    }

    @Test
    fun synchronizeMergesCloudThenUploadsUnion() {
        runBlocking {
            saveConfig()
            seedLocal()
            serviceNow = 6_100L
            val cloudTables = SyncTables(
                bookshelf = listOf(shelf("cloud", "云端作品", updatedAt = 300L)),
                history = listOf(history("cloud", updatedAt = 300L)),
                chapterProgress = listOf(progress("cloud-ch", updatedAt = 300L, mangaId = "cloud")),
            )
            fakeClient.downloadResult = packageJson(cloudTables)

            val result = service.synchronize()
            assertEquals(SyncTableCounts(2, 2, 2), result.counts)
            assertEquals("同步完成：书架 2，历史 2，进度 2", result.message)
            assertEquals(1, fakeClient.downloadCalls.size)
            assertEquals(1, fakeClient.uploadCalls.size)
            assertTrue(repository.isInBookshelf("dongman", "cloud"))
            assertTrue(repository.isInBookshelf("dongman", "local"))
            assertNotNull(repository.getHistory("dongman", "cloud"))
            assertNotNull(repository.getProgressForChapter("dongman", "cloud-ch"))

            val uploadedText = fakeClient.uploadCalls.single().second
            assertFalse(uploadedText.contains("secret-pass"))
            val uploaded = codec.decode(uploadedText)
            assertEquals("windows", uploaded.source)
            assertEquals(6_100L, uploaded.exportedAt)
            assertEquals(SyncTableCounts(2, 2, 2), SyncTableCounts(
                uploaded.tables.bookshelf.size,
                uploaded.tables.history.size,
                uploaded.tables.chapterProgress.size,
            ))
            assertEquals(repository.exportSyncTables(), uploaded.tables)
        }
    }

    @Test
    fun synchronizeRejectsInvalidCloudWithoutTouchingLocalOrUploading() {
        runBlocking {
            saveConfig()
            seedLocal()
            val before = repository.exportSyncTables()
            val cachedBefore = repository.getCachedComic("dongman", "cache")

            fakeClient.downloadResult = """{"format":"baimiao-sync","formatVersion":2,"source":"android","tables":{}}"""
            val futureError = expectSyncError("future version cloud") { service.synchronize() }
            assertTrue(futureError.message.orEmpty().contains("升级"))
            assertEquals(before, repository.exportSyncTables())
            assertTrue(fakeClient.uploadCalls.isEmpty())

            fakeClient.downloadResult = """{"format":"baimiao-sync","formatVersion":1,"source":"android","tables":{"bookshelf":[{"comic":{"sourceId":"dongman","id":"bad","title":"坏","status":"bogus","contentRating":"safe"},"addedAt":1,"updatedAt":2}]}}"""
            expectSyncError("invalid cloud enum") { service.synchronize() }
            assertEquals(before, repository.exportSyncTables())
            assertTrue(fakeClient.uploadCalls.isEmpty())
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertEquals(cachedBefore, repository.getCachedComic("dongman", "cache"))

            val downloadError = WebDavException("下载失败提示")
            fakeClient.downloadError = downloadError
            val wrapped = expectSyncError("sync download error") { service.synchronize() }
            assertEquals("下载失败提示", wrapped.message)
            assertSame(downloadError, wrapped.cause)
            assertEquals(before, repository.exportSyncTables())
            assertTrue(fakeClient.uploadCalls.isEmpty())
            fakeClient.downloadError = null

            val cancel = CancellationException("cancel-sync-download")
            fakeClient.downloadError = cancel
            expectCancellation("sync download cancellation", cancel) { service.synchronize() }
            assertEquals(before, repository.exportSyncTables())
            assertTrue(fakeClient.uploadCalls.isEmpty())
        }
    }

    @Test
    fun synchronizeKeepsMergedLocalAndWarnsWhenUploadFails() {
        runBlocking {
            saveConfig()
            seedLocal()
            serviceNow = 6_200L
            val cloudTables = SyncTables(
                bookshelf = listOf(shelf("cloud", "已合并云端", updatedAt = 300L)),
                history = listOf(history("cloud", updatedAt = 300L)),
                chapterProgress = listOf(progress("cloud-ch", updatedAt = 300L, mangaId = "cloud")),
            )
            fakeClient.downloadResult = packageJson(cloudTables)
            val uploadError = WebDavException("服务器错误（HTTP 500）")
            fakeClient.uploadError = uploadError

            val failure = expectSyncError("sync upload failure") { service.synchronize() }
            assertEquals(
                "本地已合并，但上传云端失败，可重试“上传云端”或再次同步：服务器错误（HTTP 500）",
                failure.message,
            )
            assertSame(uploadError, failure.cause)
            assertFalse(failure.message.orEmpty().contains("secret-pass"))

            // 本地合并已提交并保留，不回滚
            assertTrue(repository.isInBookshelf("dongman", "local"))
            assertTrue(repository.isInBookshelf("dongman", "cloud"))
            assertEquals("已合并云端", repository.getBookshelfItem("dongman", "cloud")!!.comic.title)
            assertEquals("历史-cloud", repository.getHistory("dongman", "cloud")!!.comicTitle)
            assertNotNull(repository.getProgressForChapter("dongman", "cloud-ch"))
            assertEquals(1, fakeClient.uploadCalls.size)
            val attemptedUpload = codec.decode(fakeClient.uploadCalls.single().second)
            assertEquals(2, attemptedUpload.tables.bookshelf.size)
            assertEquals(2, attemptedUpload.tables.history.size)
            assertEquals(2, attemptedUpload.tables.chapterProgress.size)
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertNotNull(repository.getCachedComic("dongman", "cache"))
        }
    }

    @Test
    fun synchronizeRethrowsCancellationDuringUploadWhileKeepingMergedLocal() {
        runBlocking {
            saveConfig()
            seedLocal()
            val cloudTables = SyncTables(bookshelf = listOf(shelf("cloud-cancel", "取消时已合并", updatedAt = 300L)))
            fakeClient.downloadResult = packageJson(cloudTables)
            val cancel = CancellationException("cancel-sync-upload")
            fakeClient.uploadError = cancel

            expectCancellation("sync upload cancellation", cancel) { service.synchronize() }
            assertTrue(repository.isInBookshelf("dongman", "cloud-cancel"))
            assertTrue(repository.isInBookshelf("dongman", "local"))
            assertEquals(1, fakeClient.uploadCalls.size)
        }
    }

    @Test
    fun uploadRethrowsCancellation() {
        runBlocking {
            saveConfig()
            seedLocal()
            val cancel = CancellationException("cancel-upload")
            fakeClient.uploadError = cancel
            expectCancellation("upload cancellation", cancel) { service.upload() }
            assertEquals(1, fakeClient.uploadCalls.size)
            assertTrue(repository.isInBookshelf("dongman", "local"))
        }
    }
}
