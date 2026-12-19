package com.baimiao.desktop.data.backup

import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.data.db.AppDatabase
import com.baimiao.desktop.data.db.LibraryRepository
import com.baimiao.desktop.data.db.ProgressUpdate
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.SettingsStore
import com.baimiao.desktop.data.settings.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class BackupServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var repository: LibraryRepository
    private lateinit var settingsFile: Path
    private lateinit var settingsStore: SettingsStore
    private lateinit var backupService: BackupService
    private var now: Long = 1_000L
    private var backupNow: Long = 9_999L

    @Before
    fun setUp() {
        val root = tempFolder.root.toPath()
        db = AppDatabase(root.resolve("baimiao.db"))
        repository = LibraryRepository(db) { now }
        settingsFile = root.resolve("settings.json")
        settingsStore = SettingsStore(settingsFile)
        backupService = BackupService(repository, settingsStore, clock = { backupNow })
    }

    @After
    fun tearDown() {
        runBlocking { db.close() }
    }

    // ---------------------------------------------------------------------
    // 测试辅助
    // ---------------------------------------------------------------------

    private fun comic(
        id: String,
        title: String,
        sourceId: String = "dongman",
    ) = Comic(
        sourceId = sourceId,
        id = id,
        title = title,
        author = "作者$id",
        coverUrl = "https://example.com/$id/cover.jpg",
        description = "简介$id",
        status = PublicationStatus.ONGOING,
        tags = listOf("标签$id", "通用"),
    )

    private fun chapter(
        mangaId: String,
        id: String,
        title: String = "章节$id",
        number: String? = null,
        pageCount: Int = 10,
        sourceId: String = "dongman",
    ) = Chapter(
        sourceId = sourceId,
        id = id,
        mangaId = mangaId,
        title = title,
        number = number,
        pageCount = pageCount,
    )

    private fun update(
        comic: Comic,
        chapter: Chapter,
        pageIndex: Int,
        pageCount: Int = chapter.pageCount,
        verticalOffset: Int = 0,
        chapterIndex: Int = 0,
        updatedAt: Long,
    ) = ProgressUpdate(
        sourceId = comic.sourceId,
        mangaId = comic.id,
        comicTitle = comic.title,
        comicAuthor = comic.author,
        comicCoverUrl = comic.coverUrl,
        comicDescription = comic.description,
        comicStatus = comic.status,
        comicTags = comic.tags,
        chapterId = chapter.id,
        chapterTitle = chapter.title,
        chapterNumber = chapter.number,
        chapterIndex = chapterIndex,
        pageIndex = pageIndex,
        pageCount = pageCount,
        verticalOffset = verticalOffset,
        updatedAt = updatedAt,
    )

    // ---------------------------------------------------------------------
    // 测试
    // ---------------------------------------------------------------------

    @Test
    fun exportImportRoundTripRestoresLibraryDataAndSettings() = runBlocking {
        val comicA = comic("a", "作品A")
        val comicB = comic("b", "作品B")
        val chaptersA = listOf(
            chapter("a", "ca1", number = "1", pageCount = 10),
            chapter("a", "ca2", number = "2", pageCount = 12),
        )
        val chapterB = chapter("b", "cb1", number = "1", pageCount = 6)

        now = 100L
        repository.addToBookshelf(comicA)
        repository.upsertComicCache(comicA, chaptersA)
        repository.saveProgress(update(comicA, chaptersA[0], pageIndex = 2, verticalOffset = 30, updatedAt = 200L))
        repository.saveProgress(
            update(comicA, chaptersA[1], pageIndex = 11, pageCount = 12, updatedAt = 250L),
        )

        now = 300L
        repository.addToBookshelf(comicB)
        repository.upsertComicCache(comicB)
        repository.saveProgress(update(comicB, chapterB, pageIndex = 1, updatedAt = 220L))
        repository.hideHistory("dongman", "b") // B 仅保留进度与书架，无历史

        now = 310L
        repository.addSearchQuery("one")
        now = 320L
        repository.addSearchQuery("two")
        now = 330L
        repository.addSearchQuery("one")

        settingsStore.update { settings ->
            settings.copy(
                theme = ThemeMode.DARK,
                compactCovers = true,
                downloadConcurrency = 3,
                reader = settings.reader.copy(mode = ReaderMode.PAGED, preloadPages = 3),
                window = settings.window.copy(maximized = true, widthDp = 1400, heightDp = 900),
            )
        }

        val expectedSnapshot = repository.exportSnapshot()
        val expectedSettings = settingsStore.current
        backupNow = 9_999L
        val exported = backupService.exportJson()

        // 验证信封与导出内容
        val envelope = Json { ignoreUnknownKeys = true }
            .decodeFromString(BackupEnvelope.serializer(), exported)
        assertEquals(1, BackupService.SCHEMA_VERSION)
        assertEquals(BackupService.SCHEMA_VERSION, envelope.schemaVersion)
        assertEquals(AppInfo.version, envelope.appVersion)
        assertTrue(envelope.appVersion.isNotBlank())
        assertEquals(9_999L, envelope.exportedAt)
        assertEquals(expectedSettings, envelope.settings)
        assertEquals(expectedSnapshot, envelope.library)
        assertEquals(expectedSnapshot, repository.exportSnapshot())

        // 破坏性修改现有数据与设置
        val comicC = comic("c", "作品C")
        now = 400L
        repository.addToBookshelf(comicC)
        repository.upsertComicCache(comicC, listOf(chapter("c", "cc1")))
        repository.saveProgress(update(comicC, chapter("c", "cc1"), pageIndex = 1, updatedAt = 400L))
        repository.removeFromBookshelf("dongman", "a")
        repository.hideHistory("dongman", "a")
        repository.addSearchQuery("three")
        settingsStore.replace(AppSettings(theme = ThemeMode.LIGHT, compactCovers = false))
        assertEquals(listOf("three", "one", "two"), repository.getSearchHistory().map { it.query })
        assertFalse(repository.isInBookshelf("dongman", "a"))

        // 导入恢复
        val result = backupService.importJson(exported)
        assertEquals(1, result.schemaVersion)
        assertEquals(AppInfo.version, result.appVersion)
        assertEquals(9_999L, result.exportedAt)
        assertEquals(2, result.bookshelfCount)
        assertEquals(1, result.historyCount)
        assertEquals(3, result.progressCount)
        assertEquals(2, result.comicCacheCount)
        assertEquals(2, result.searchHistoryCount)
        assertEquals(expectedSettings, result.settings)
        assertEquals(expectedSettings, settingsStore.current)
        assertEquals(expectedSettings, SettingsStore(settingsFile).current)
        assertEquals(expectedSnapshot, repository.exportSnapshot())
        assertFalse(repository.isInBookshelf("dongman", "c"))
        assertTrue(repository.isInBookshelf("dongman", "a"))
        assertEquals(listOf("one", "two"), repository.getSearchHistory().map { it.query })
    }

    @Test
    fun invalidBackupsAreRejectedWithoutTouchingExistingData() = runBlocking {
        val comicA = comic("a", "已有作品")
        val chA = chapter("a", "ca1", number = "1", pageCount = 10)
        now = 100L
        repository.addToBookshelf(comicA)
        repository.upsertComicCache(comicA, listOf(chA))
        repository.saveProgress(update(comicA, chA, pageIndex = 3, updatedAt = 200L))
        now = 150L
        repository.addSearchQuery("已有搜索")
        settingsStore.update { it.copy(theme = ThemeMode.DARK, compactCovers = true) }

        backupNow = 5_000L
        val validJson = backupService.exportJson()
        val beforeSnapshot = repository.exportSnapshot()
        val beforeSettings = settingsStore.current

        val base = Json.parseToJsonElement(validJson).jsonObject
        val library = base.getValue("library").jsonObject
        val historyArray = library.getValue("history").jsonArray
        val badHistoryArray = JsonArray(
            historyArray.map { element ->
                JsonObject(element.jsonObject + ("pageIndex" to JsonPrimitive(-1)))
            },
        )
        val badPageJson = JsonObject(
            base + ("library" to JsonObject(library + ("history" to badHistoryArray))),
        ).toString()
        val futureVersionJson = JsonObject(base + ("schemaVersion" to JsonPrimitive(2))).toString()
        val zeroVersionJson = JsonObject(base + ("schemaVersion" to JsonPrimitive(0))).toString()
        val missingVersionJson = JsonObject(base - "schemaVersion").toString()
        val missingAppVersionJson = JsonObject(base - "appVersion").toString()
        val blankAppVersionJson = JsonObject(base + ("appVersion" to JsonPrimitive("   "))).toString()
        val missingLibraryJson = JsonObject(base - "library").toString()
        val blankShelfKeyJson = run {
            val bookshelf = library.getValue("bookshelf").jsonArray
            val badShelf = JsonArray(
                bookshelf.map { element ->
                    val record = element.jsonObject
                    val badComic = JsonObject(record.getValue("comic").jsonObject + ("id" to JsonPrimitive("")))
                    JsonObject(record + ("comic" to badComic))
                },
            )
            JsonObject(base + ("library" to JsonObject(library + ("bookshelf" to badShelf)))).toString()
        }

        val badInputs = listOf(
            "",
            "   ",
            "not json at all",
            "{",
            "{}",
            """{"schemaVersion":1}""",
            validJson.dropLast(10),
            futureVersionJson,
            zeroVersionJson,
            missingVersionJson,
            missingAppVersionJson,
            blankAppVersionJson,
            missingLibraryJson,
            badPageJson,
            blankShelfKeyJson,
        )

        for ((index, bad) in badInputs.withIndex()) {
            try {
                backupService.importJson(bad)
                fail("第 $index 个损坏备份应当被拒绝：${bad.take(80)}")
            } catch (e: BackupException) {
                assertTrue("异常消息不应为空", !e.message.isNullOrBlank())
            }
            assertEquals("第 $index 个损坏备份不应改动阅读数据", beforeSnapshot, repository.exportSnapshot())
            assertEquals("第 $index 个损坏备份不应改动设置", beforeSettings, settingsStore.current)
            assertEquals(beforeSettings, SettingsStore(settingsFile).current)
        }

        // 原备份仍可正常导入
        val result = backupService.importJson(validJson)
        assertEquals(1, result.bookshelfCount)
        assertEquals(1, result.historyCount)
        assertEquals(1, result.progressCount)
        assertEquals(1, result.comicCacheCount)
        assertEquals(1, result.searchHistoryCount)
    }

    @Test
    fun exportToFileWritesAtomicallyAndImportFromFileRestores() = runBlocking {
        val comicA = comic("a", "文件备份")
        val chA = chapter("a", "ca1", number = "1", pageCount = 8)
        now = 100L
        repository.addToBookshelf(comicA)
        repository.upsertComicCache(comicA, listOf(chA))
        repository.saveProgress(update(comicA, chA, pageIndex = 5, verticalOffset = 55, updatedAt = 200L))
        now = 110L
        repository.addSearchQuery("alpha")
        now = 120L
        repository.addSearchQuery("file-search")
        settingsStore.update { it.copy(theme = ThemeMode.DARK, compactCovers = true) }
        val expectedSnapshot = repository.exportSnapshot()
        val expectedSettings = settingsStore.current

        val backupDir = tempFolder.root.toPath().resolve("backups")
        val backupFile = backupDir.resolve("baimiao-backup.json")
        backupNow = 8_888L
        assertFalse(Files.exists(backupDir))
        backupService.exportToFile(backupFile)
        assertTrue(Files.isRegularFile(backupFile))
        assertEquals(listOf("baimiao-backup.json"), listFileNames(backupDir))
        val firstExport = Files.readString(backupFile, StandardCharsets.UTF_8)
        assertEquals(backupService.exportJson(), firstExport)

        // 覆盖已有备份文件：原子替换且无临时文件残留
        backupNow = 7_777L
        backupService.exportToFile(backupFile)
        assertEquals(listOf("baimiao-backup.json"), listFileNames(backupDir))
        val secondExport = Files.readString(backupFile, StandardCharsets.UTF_8)
        assertEquals(backupService.exportJson(), secondExport)
        assertTrue(secondExport.contains("7777"))

        // 修改现有数据后从文件恢复
        repository.saveProgress(update(comicA, chA, pageIndex = 7, updatedAt = 300L))
        repository.addSearchQuery("extra")
        settingsStore.replace(AppSettings(theme = ThemeMode.LIGHT))
        val result = backupService.importFromFile(backupFile)
        assertEquals(7_777L, result.exportedAt)
        assertEquals(1, result.bookshelfCount)
        assertEquals(1, result.historyCount)
        assertEquals(1, result.progressCount)
        assertEquals(1, result.comicCacheCount)
        assertEquals(2, result.searchHistoryCount)
        assertEquals(expectedSettings, settingsStore.current)
        assertEquals(expectedSnapshot, repository.exportSnapshot())

        // 文件不存在：抛出可读异常且不改动数据
        val missing = backupDir.resolve("missing.json")
        try {
            backupService.importFromFile(missing)
            fail("不存在的备份文件应抛出异常")
        } catch (e: BackupException) {
            assertNotNull(e.message)
            assertTrue(e.message!!.contains("不存在"))
        }
        assertEquals(expectedSnapshot, repository.exportSnapshot())
        assertEquals(expectedSettings, settingsStore.current)
    }

    private fun listFileNames(directory: Path): List<String> =
        Files.newDirectoryStream(directory).use { stream ->
            stream.map { it.fileName.toString() }.sorted()
        }
}
