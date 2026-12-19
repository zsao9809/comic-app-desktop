package com.baimiao.desktop.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncPackageCodecTest {

    private val codec = SyncPackageCodec()

    private val minimalComicJson =
        """{"sourceId":"dongman","id":"m1","title":"作品","status":"ongoing","contentRating":"safe"}"""
    private val minimalBookshelfJson =
        """{"comic":$minimalComicJson,"addedAt":100,"updatedAt":200}"""
    private val minimalHistoryJson =
        """{"sourceId":"dongman","mangaId":"m1","comicTitle":"作品","chapterId":"c1","chapterTitle":"第一话","pageIndex":0,"pageCount":0,"updatedAt":100}"""
    private val minimalProgressJson =
        """{"sourceId":"dongman","chapterId":"c1","mangaId":"m1","mangaTitle":"","chapterTitle":"","pageIndex":0,"pageCount":0,"completed":false,"updatedAt":100}"""

    private fun tablesJson(
        bookshelf: String = "[]",
        history: String = "[]",
        chapterProgress: String = "[]",
        extra: String = "",
    ): String {
        val extraField = if (extra.isBlank()) "" else ",$extra"
        return """{"bookshelf":$bookshelf,"history":$history,"chapterProgress":$chapterProgress$extraField}"""
    }

    private fun envelope(
        format: String = "\"baimiao-sync\"",
        formatVersion: String = "1",
        source: String = "\"windows\"",
        exportedAt: String? = "1700000000000",
        tables: String = tablesJson(),
        summary: String? = """{"bookshelf":0,"history":0,"chapterProgress":0}""",
        extraRoot: String = "",
    ): String {
        val parts = mutableListOf<String>()
        parts += "\"format\":$format"
        parts += "\"formatVersion\":$formatVersion"
        parts += "\"source\":$source"
        if (exportedAt != null) parts += "\"exportedAt\":$exportedAt"
        parts += "\"tables\":$tables"
        if (summary != null) parts += "\"summary\":$summary"
        if (extraRoot.isNotBlank()) parts += extraRoot
        return parts.joinToString(prefix = "{", postfix = "}", separator = ",")
    }

    private fun expectInvalid(json: String, label: String = "package"): SyncException {
        try {
            codec.decode(json)
        } catch (e: SyncException) {
            assertFalse("[$label] 异常消息不应为空", e.message.isNullOrBlank())
            return e
        }
        fail("[$label] 应当被拒绝")
        throw AssertionError("unreachable")
    }

    private fun expectSyncError(label: String = "encode", block: () -> Unit): SyncException {
        try {
            block()
        } catch (e: SyncException) {
            assertFalse("[$label] 异常消息不应为空", e.message.isNullOrBlank())
            return e
        }
        fail("[$label] 应当抛出 SyncException")
        throw AssertionError("unreachable")
    }

    private fun samplePackage(): SyncPackage = SyncPackage(
        source = "windows",
        exportedAt = 1_700_000_000_000L,
        summary = SyncSummary(bookshelf = 99, history = 99, chapterProgress = 99),
        tables = SyncTables(
            bookshelf = listOf(
                SyncBookshelfRow(
                    comic = SyncComic(
                        sourceId = "mangadex",
                        id = "b",
                        title = "Beta",
                        altTitle = "别名",
                        description = "简介",
                        coverUrl = "https://example.test/b.jpg",
                        author = "作者",
                        artist = "画师",
                        status = "completed",
                        contentRating = "suggestive",
                        tags = listOf("奇幻", "冒险"),
                        year = 2024,
                        originalLanguage = "ja",
                        availableLanguages = listOf("zh", "ja"),
                        latestChapter = "第 12 话",
                        followedCount = 42,
                        updatedAt = 1_700_000_000_123L,
                    ),
                    addedAt = 1_600_000_000_000L,
                    updatedAt = 1_650_000_000_000L,
                ),
                SyncBookshelfRow(
                    comic = SyncComic(
                        sourceId = "dongman",
                        id = "a",
                        title = "Alpha",
                        status = "ongoing",
                        contentRating = "safe",
                    ),
                    addedAt = 100L,
                    updatedAt = 200L,
                ),
            ),
            history = listOf(
                SyncHistoryRow(
                    sourceId = "mangadex",
                    mangaId = "b",
                    comicTitle = "Beta",
                    comicAuthor = "作者",
                    comicCoverUrl = "https://example.test/b.jpg",
                    comicDescription = "简介",
                    comicStatus = "completed",
                    comicTags = listOf("奇幻"),
                    chapterId = "ch-2",
                    chapterTitle = "第 12 话",
                    chapterNumber = "12",
                    chapterIndex = 11,
                    pageIndex = 3,
                    pageCount = 20,
                    verticalOffset = 1200,
                    updatedAt = 1_700_000_000_456L,
                ),
                SyncHistoryRow(
                    sourceId = "dongman",
                    mangaId = "a",
                    comicTitle = "Alpha",
                    chapterId = "ch-1",
                    chapterTitle = "第 1 话",
                    pageIndex = 0,
                    pageCount = 0,
                    updatedAt = 300L,
                ),
            ),
            chapterProgress = listOf(
                SyncProgressRow(
                    sourceId = "mangadex",
                    chapterId = "ch-2",
                    mangaId = "b",
                    mangaTitle = "Beta",
                    chapterTitle = "第 12 话",
                    pageIndex = 7,
                    pageCount = 20,
                    verticalOffset = 800,
                    completed = true,
                    markedRead = true,
                    updatedAt = 1_700_000_000_789L,
                ),
                SyncProgressRow(
                    sourceId = "dongman",
                    chapterId = "ch-1",
                    mangaId = "a",
                    mangaTitle = "",
                    chapterTitle = "",
                    updatedAt = 400L,
                ),
            ),
        ),
    )

    @Test
    fun fullPackageRoundTripsWithSortedTablesAndActualSummary() {
        val pkg = samplePackage()
        val encoded = codec.encode(pkg)
        val root = Json.parseToJsonElement(encoded).jsonObject

        assertEquals("baimiao-sync", root.getValue("format").jsonPrimitive.content)
        assertEquals(1, root.getValue("formatVersion").jsonPrimitive.int)
        assertEquals("windows", root.getValue("source").jsonPrimitive.content)
        assertEquals(1_700_000_000_000L, root.getValue("exportedAt").jsonPrimitive.content.toLong())
        assertEquals(2, root.getValue("summary").jsonObject.getValue("bookshelf").jsonPrimitive.int)
        assertEquals(2, root.getValue("summary").jsonObject.getValue("history").jsonPrimitive.int)
        assertEquals(2, root.getValue("summary").jsonObject.getValue("chapterProgress").jsonPrimitive.int)

        val tables = root.getValue("tables").jsonObject
        val shelfKeys = tables.getValue("bookshelf").jsonArray.map { element ->
            val comic = element.jsonObject.getValue("comic").jsonObject
            comic.getValue("sourceId").jsonPrimitive.content to comic.getValue("id").jsonPrimitive.content
        }
        assertEquals(listOf("dongman" to "a", "mangadex" to "b"), shelfKeys)
        val historyKeys = tables.getValue("history").jsonArray.map { element ->
            val obj = element.jsonObject
            obj.getValue("sourceId").jsonPrimitive.content to obj.getValue("mangaId").jsonPrimitive.content
        }
        assertEquals(listOf("dongman" to "a", "mangadex" to "b"), historyKeys)
        val progressKeys = tables.getValue("chapterProgress").jsonArray.map { element ->
            val obj = element.jsonObject
            obj.getValue("sourceId").jsonPrimitive.content to obj.getValue("chapterId").jsonPrimitive.content
        }
        assertEquals(listOf("dongman" to "ch-1", "mangadex" to "ch-2"), progressKeys)

        // 可选字段即使为 null/default 也必须完整输出
        val firstComic = tables.getValue("bookshelf").jsonArray[0].jsonObject.getValue("comic").jsonObject
        listOf(
            "sourceId", "id", "title", "altTitle", "description", "coverUrl", "author", "artist",
            "status", "contentRating", "tags", "year", "originalLanguage", "availableLanguages",
            "latestChapter", "followedCount", "updatedAt",
        ).forEach { key -> assertTrue("comic 应输出字段 $key", firstComic.containsKey(key)) }
        assertEquals(JsonNull, firstComic.getValue("altTitle"))
        assertEquals("safe", firstComic.getValue("contentRating").jsonPrimitive.content)
        val firstHistory = tables.getValue("history").jsonArray[0].jsonObject
        listOf(
            "sourceId", "mangaId", "comicTitle", "comicAuthor", "comicCoverUrl", "comicDescription",
            "comicStatus", "comicTags", "chapterId", "chapterTitle", "chapterNumber", "chapterIndex",
            "pageIndex", "pageCount", "verticalOffset", "updatedAt",
        ).forEach { key -> assertTrue("history 应输出字段 $key", firstHistory.containsKey(key)) }
        assertEquals("unknown", firstHistory.getValue("comicStatus").jsonPrimitive.content)
        val firstProgress = tables.getValue("chapterProgress").jsonArray[0].jsonObject
        listOf(
            "sourceId", "chapterId", "mangaId", "mangaTitle", "chapterTitle", "pageIndex",
            "pageCount", "verticalOffset", "completed", "markedRead", "updatedAt",
        ).forEach { key -> assertTrue("chapterProgress 应输出字段 $key", firstProgress.containsKey(key)) }

        val decoded = codec.decode(encoded)
        val expected = pkg.copy(
            format = SYNC_FORMAT,
            formatVersion = SYNC_FORMAT_VERSION,
            summary = SyncSummary(2, 2, 2),
            tables = SyncTables(
                bookshelf = pkg.tables.bookshelf.sortedWith(
                    compareBy<SyncBookshelfRow>({ it.comic.sourceId }, { it.comic.id }),
                ),
                history = pkg.tables.history.sortedWith(
                    compareBy<SyncHistoryRow>({ it.sourceId }, { it.mangaId }),
                ),
                chapterProgress = pkg.tables.chapterProgress.sortedWith(
                    compareBy<SyncProgressRow>({ it.sourceId }, { it.chapterId }),
                ),
            ),
        )
        assertEquals(expected, decoded)
    }

    @Test
    fun encodeSortsByUnicodeCodePointOrder() {
        val low = "\uE000"
        val high = "\uD83D\uDE00" // U+1F600; UTF-16 starts with D83D, code point is > U+E000
        val pkg = SyncPackage(
            source = "windows",
            exportedAt = 1L,
            tables = SyncTables(
                bookshelf = listOf(
                    SyncBookshelfRow(
                        SyncComic("dongman", high, "High", status = "ongoing", contentRating = "safe"),
                        addedAt = 1L,
                        updatedAt = 1L,
                    ),
                    SyncBookshelfRow(
                        SyncComic("dongman", low, "Low", status = "ongoing", contentRating = "safe"),
                        addedAt = 1L,
                        updatedAt = 1L,
                    ),
                ),
            ),
        )
        val decoded = codec.decode(codec.encode(pkg))
        assertEquals(listOf(low, high), decoded.tables.bookshelf.map { it.comic.id })
    }

    @Test
    fun decodeAcceptsArbitrarySourceMissingExportedAtAndMissingTablesAsEmpty() {
        val json = envelope(
            source = "\"android\"",
            exportedAt = null,
            tables = tablesJson(bookshelf = "[$minimalBookshelfJson]"),
            summary = null,
            extraRoot = "\"unknownRoot\":{\"ignored\":true}",
        )
        val pkg = codec.decode(json)
        assertEquals("android", pkg.source)
        assertNull(pkg.exportedAt)
        assertEquals(1, pkg.tables.bookshelf.size)
        assertTrue(pkg.tables.history.isEmpty())
        assertTrue(pkg.tables.chapterProgress.isEmpty())
        assertEquals(SyncSummary(1, 0, 0), pkg.summary)

        val emptyTables = codec.decode(envelope(tables = "{}", summary = null, exportedAt = null))
        assertTrue(emptyTables.tables.bookshelf.isEmpty())
        assertTrue(emptyTables.tables.history.isEmpty())
        assertTrue(emptyTables.tables.chapterProgress.isEmpty())
        assertEquals(SyncSummary(0, 0, 0), emptyTables.summary)
    }

    @Test
    fun decodeIgnoresUnknownFieldsAndSummaryTypeErrors() {
        val json = """
            {
              "format": "baimiao-sync",
              "formatVersion": 1,
              "source": "custom-client",
              "unknownRoot": 123,
              "tables": {
                "unknownTable": {"anything": [1, 2, 3]},
                "bookshelf": [
                  {
                    "comic": {
                      "sourceId": "dongman",
                      "id": "m1",
                      "title": "作品",
                      "status": "ongoing",
                      "contentRating": "safe",
                      "unknownComic": true
                    },
                    "addedAt": 1,
                    "updatedAt": 2,
                    "unknownRow": "ignored"
                  }
                ],
                "history": [],
                "chapterProgress": []
              },
              "summary": "not-an-object"
            }
        """.trimIndent()
        val pkg = codec.decode(json)
        assertEquals("custom-client", pkg.source)
        assertNull(pkg.exportedAt)
        assertEquals(1, pkg.tables.bookshelf.size)
        assertEquals("m1", pkg.tables.bookshelf.single().comic.id)
        assertEquals(SyncSummary(1, 0, 0), pkg.summary)

        // summary 类型错误/缺失不影响解析
        val missingSummary = codec.decode(
            envelope(
                tables = tablesJson(history = "[$minimalHistoryJson]"),
                summary = null,
            ),
        )
        assertEquals(1, missingSummary.tables.history.size)
        assertEquals(SyncSummary(0, 1, 0), missingSummary.summary)
    }

    @Test
    fun decodeFillsOptionalDefaultsAndAcceptsEmptyTitles() {
        val json = envelope(
            exportedAt = null,
            summary = null,
            tables = """
                {
                  "bookshelf": [
                    {
                      "comic": {
                        "sourceId": "dongman",
                        "id": "m1",
                        "title": "",
                        "altTitle": null,
                        "description": null,
                        "coverUrl": null,
                        "author": null,
                        "artist": null,
                        "status": "ongoing",
                        "contentRating": "safe",
                        "tags": null,
                        "year": null,
                        "originalLanguage": null,
                        "availableLanguages": null,
                        "latestChapter": null,
                        "followedCount": null,
                        "updatedAt": null
                      },
                      "addedAt": 0,
                      "updatedAt": 0
                    }
                  ],
                  "history": [
                    {
                      "sourceId": "dongman",
                      "mangaId": "m1",
                      "comicTitle": "",
                      "comicAuthor": null,
                      "comicCoverUrl": null,
                      "comicDescription": null,
                      "comicStatus": null,
                      "comicTags": null,
                      "chapterId": "c1",
                      "chapterTitle": "",
                      "chapterNumber": null,
                      "chapterIndex": null,
                      "pageIndex": 0,
                      "pageCount": 0,
                      "verticalOffset": null,
                      "updatedAt": 0
                    }
                  ],
                  "chapterProgress": [
                    {
                      "sourceId": "dongman",
                      "chapterId": "c1",
                      "mangaId": "m1",
                      "mangaTitle": "",
                      "chapterTitle": "",
                      "pageIndex": 0,
                      "pageCount": 0,
                      "verticalOffset": null,
                      "completed": false,
                      "markedRead": null,
                      "updatedAt": 0
                    }
                  ]
                }
            """.trimIndent(),
        )
        val pkg = codec.decode(json)
        val shelf = pkg.tables.bookshelf.single()
        assertNull(shelf.comic.altTitle)
        assertNull(shelf.comic.description)
        assertNull(shelf.comic.coverUrl)
        assertNull(shelf.comic.author)
        assertNull(shelf.comic.artist)
        assertNull(shelf.comic.year)
        assertNull(shelf.comic.originalLanguage)
        assertNull(shelf.comic.latestChapter)
        assertNull(shelf.comic.followedCount)
        assertNull(shelf.comic.updatedAt)
        assertTrue(shelf.comic.tags.isEmpty())
        assertTrue(shelf.comic.availableLanguages.isEmpty())
        assertEquals("", shelf.comic.title)

        val history = pkg.tables.history.single()
        assertNull(history.comicAuthor)
        assertNull(history.comicCoverUrl)
        assertNull(history.comicDescription)
        assertEquals("unknown", history.comicStatus)
        assertTrue(history.comicTags.isEmpty())
        assertNull(history.chapterNumber)
        assertEquals(0, history.chapterIndex)
        assertEquals(0, history.verticalOffset)
        assertEquals("", history.comicTitle)
        assertEquals("", history.chapterTitle)

        val progress = pkg.tables.chapterProgress.single()
        assertEquals("", progress.mangaTitle)
        assertEquals("", progress.chapterTitle)
        assertEquals(0, progress.verticalOffset)
        assertFalse(progress.completed)
        assertFalse(progress.markedRead)
        assertEquals(SyncSummary(1, 1, 1), pkg.summary)
    }

    @Test
    fun androidFieldDifferencesRoundTrip() {
        val androidLikeJson = envelope(
            source = "\"android\"",
            exportedAt = null,
            tables = """
                {
                  "bookshelf": [
                    {
                      "comic": {
                        "sourceId": "dongman",
                        "id": "m1",
                        "title": "手机作品",
                        "status": "hiatus",
                        "contentRating": "erotica",
                        "tags": ["标签"],
                        "availableLanguages": ["zh"],
                        "followedCount": null,
                        "updatedAt": null
                      },
                      "addedAt": 10,
                      "updatedAt": 20
                    }
                  ],
                  "history": [
                    {
                      "sourceId": "dongman",
                      "mangaId": "m1",
                      "comicTitle": "手机作品",
                      "comicCoverUrl": "https://example.test/c.jpg",
                      "chapterId": "c1",
                      "chapterTitle": "第 1 话",
                      "chapterNumber": "1",
                      "pageIndex": 2,
                      "pageCount": 10,
                      "updatedAt": 30
                    }
                  ],
                  "chapterProgress": [
                    {
                      "sourceId": "dongman",
                      "chapterId": "c1",
                      "mangaId": "m1",
                      "mangaTitle": "手机作品",
                      "chapterTitle": "第 1 话",
                      "pageIndex": 2,
                      "pageCount": 10,
                      "completed": true,
                      "updatedAt": 30
                    }
                  ]
                }
            """.trimIndent(),
        )
        val decoded = codec.decode(androidLikeJson)
        assertNull(decoded.tables.bookshelf.single().comic.followedCount)
        assertNull(decoded.tables.bookshelf.single().comic.updatedAt)
        assertEquals("hiatus", decoded.tables.bookshelf.single().comic.status)
        assertEquals("erotica", decoded.tables.bookshelf.single().comic.contentRating)
        assertEquals("unknown", decoded.tables.history.single().comicStatus)
        assertEquals(0, decoded.tables.history.single().chapterIndex)
        assertEquals(0, decoded.tables.history.single().verticalOffset)
        assertEquals(0, decoded.tables.chapterProgress.single().verticalOffset)
        assertFalse(decoded.tables.chapterProgress.single().markedRead)

        val encoded = codec.encode(decoded.copy(exportedAt = 777L))
        val roundTripped = codec.decode(encoded)
        assertEquals(decoded.copy(exportedAt = 777L), roundTripped)
        val root = Json.parseToJsonElement(encoded).jsonObject
        val tables = root.getValue("tables").jsonObject
        assertEquals(
            JsonNull,
            tables.getValue("bookshelf").jsonArray[0].jsonObject
                .getValue("comic").jsonObject.getValue("followedCount"),
        )
        assertEquals(777L, root.getValue("exportedAt").jsonPrimitive.content.toLong())
    }

    @Test
    fun duplicatePrimaryKeysValidateAllRecordsThenLastWins() {
        val firstShelf = """{"comic":{"sourceId":"dongman","id":"m1","title":"旧标题","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}"""
        val secondShelfValid = """{"comic":{"sourceId":"dongman","id":"m1","title":"新标题","status":"completed","contentRating":"safe"},"addedAt":3,"updatedAt":4}"""
        val firstHistory = """{"sourceId":"dongman","mangaId":"m1","comicTitle":"旧历史","chapterId":"c1","chapterTitle":"旧章节","pageIndex":0,"pageCount":0,"updatedAt":1}"""
        val secondHistory = """{"sourceId":"dongman","mangaId":"m1","comicTitle":"新历史","chapterId":"c2","chapterTitle":"新章节","pageIndex":1,"pageCount":5,"updatedAt":9}"""
        val firstProgress = """{"sourceId":"dongman","chapterId":"c1","mangaId":"m1","mangaTitle":"旧作品","chapterTitle":"旧章节","pageIndex":0,"pageCount":0,"completed":false,"updatedAt":1}"""
        val secondProgress = """{"sourceId":"dongman","chapterId":"c1","mangaId":"m1","mangaTitle":"新作品","chapterTitle":"新章节","pageIndex":3,"pageCount":10,"completed":true,"markedRead":true,"updatedAt":9}"""
        val json = envelope(
            tables = tablesJson(
                bookshelf = "[$firstShelf,$secondShelfValid]",
                history = "[$firstHistory,$secondHistory]",
                chapterProgress = "[$firstProgress,$secondProgress]",
            ),
        )
        val pkg = codec.decode(json)
        assertEquals(1, pkg.tables.bookshelf.size)
        assertEquals("新标题", pkg.tables.bookshelf.single().comic.title)
        assertEquals(3L, pkg.tables.bookshelf.single().addedAt)
        assertEquals("新历史", pkg.tables.history.single().comicTitle)
        assertEquals("c2", pkg.tables.history.single().chapterId)
        assertEquals("新作品", pkg.tables.chapterProgress.single().mangaTitle)
        assertTrue(pkg.tables.chapterProgress.single().completed)
        assertEquals(4L, pkg.tables.bookshelf.single().updatedAt)

        // 被覆盖的第一条记录非法时整包仍应拒绝
        val invalidFirst = """{"comic":{"sourceId":"dongman","id":"m1","title":"旧标题","status":"invalid","contentRating":"safe"},"addedAt":1,"updatedAt":2}"""
        expectInvalid(
            envelope(tables = tablesJson(bookshelf = "[$invalidFirst,$secondShelfValid]")),
            "duplicate first invalid",
        )
    }

    @Test
    fun encodeRejectsDuplicatePrimaryKeysAndInvalidRecords() {
        val row = SyncBookshelfRow(
            SyncComic("dongman", "m1", "作品", status = "ongoing", contentRating = "safe"),
            addedAt = 1L,
            updatedAt = 2L,
        )
        expectSyncError("duplicate bookshelf") {
            codec.encode(
                SyncPackage(
                    exportedAt = 1L,
                    tables = SyncTables(bookshelf = listOf(row, row.copy(updatedAt = 3L))),
                ),
            )
        }
        expectSyncError("invalid status") {
            codec.encode(
                SyncPackage(
                    exportedAt = 1L,
                    tables = SyncTables(
                        bookshelf = listOf(
                            row.copy(comic = row.comic.copy(status = "ONGOING")),
                        ),
                    ),
                ),
            )
        }
        expectSyncError("negative timestamp") {
            codec.encode(
                SyncPackage(
                    exportedAt = -1L,
                ),
            )
        }
    }

    @Test
    fun envelopeValidationRejectsMalformedFields() {
        expectInvalid("", "empty")
        expectInvalid("not json", "garbage")
        expectInvalid("{", "broken json")
        expectInvalid("[]", "root array")
        expectInvalid("null", "root null")
        expectInvalid("""{"formatVersion":1,"source":"windows","tables":{}}""", "missing format")
        expectInvalid(envelope(format = "\"other\""), "wrong format")
        expectInvalid(envelope(format = "1"), "numeric format")
        expectInvalid(envelope(format = "null"), "null format")
        expectInvalid("""{"format":"baimiao-sync","source":"windows","tables":{}}""", "missing version")
        expectInvalid(envelope(formatVersion = "0"), "version zero")
        expectInvalid(envelope(formatVersion = "-1"), "negative version")
        expectInvalid(envelope(formatVersion = "\"1\""), "string version")
        expectInvalid(envelope(formatVersion = "1.0"), "decimal version")
        expectInvalid(envelope(formatVersion = "true"), "boolean version")
        expectInvalid(envelope(formatVersion = "null"), "null version")

        val future = expectInvalid(envelope(formatVersion = "2"), "future version")
        assertTrue(future.message.orEmpty().contains("升级"))
        val farFuture = expectInvalid(envelope(formatVersion = "999999999999999999999"), "far future version")
        assertTrue(farFuture.message.orEmpty().contains("升级"))

        expectInvalid(envelope(source = "\"\""), "empty source")
        expectInvalid(envelope(source = "\"   \""), "blank source")
        expectInvalid(envelope(source = "123"), "numeric source")
        expectInvalid(envelope(source = "null"), "null source")
        expectInvalid("""{"format":"baimiao-sync","formatVersion":1,"tables":{}}""", "missing source")

        expectInvalid(envelope(exportedAt = "\"123\""), "string exportedAt")
        expectInvalid(envelope(exportedAt = "123.0"), "decimal exportedAt")
        expectInvalid(envelope(exportedAt = "1.5"), "fraction exportedAt")
        expectInvalid(envelope(exportedAt = "-1"), "negative exportedAt")
        expectInvalid(envelope(exportedAt = "true"), "boolean exportedAt")
        expectInvalid(envelope(exportedAt = "null"), "null exportedAt")
        expectInvalid(envelope(exportedAt = "999999999999999999999999999"), "overflow exportedAt")

        expectInvalid("""{"format":"baimiao-sync","formatVersion":1,"source":"windows"}""", "missing tables")
        expectInvalid(envelope(tables = "null"), "null tables")
        expectInvalid(envelope(tables = "[]"), "array tables")
        expectInvalid(envelope(tables = "\"x\""), "string tables")
        expectInvalid(envelope(tables = tablesJson(bookshelf = "{}")), "object bookshelf table")
        expectInvalid(envelope(tables = tablesJson(bookshelf = "null")), "null bookshelf table")
        expectInvalid(envelope(tables = tablesJson(history = "\"x\"")), "string history table")
        expectInvalid(envelope(tables = tablesJson(chapterProgress = "123")), "numeric progress table")
        expectInvalid(envelope(tables = tablesJson(bookshelf = "[123]")), "non-object bookshelf record")
        expectInvalid(envelope(tables = tablesJson(history = "[[]]")), "array history record")
        expectInvalid(envelope(tables = tablesJson(chapterProgress = "[null]")), "null progress record")
    }

    @Test
    fun bookshelfValidationRejectsMalformedFieldsAndEnums() {
        fun comic(overrides: Map<String, String> = emptyMap(), remove: String? = null): String {
            val fields = linkedMapOf(
                "sourceId" to "\"dongman\"",
                "id" to "\"m1\"",
                "title" to "\"作品\"",
                "status" to "\"ongoing\"",
                "contentRating" to "\"safe\"",
            )
            if (remove != null) fields.remove(remove)
            fields.putAll(overrides)
            return fields.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
                "\"$k\":$v"
            }
        }
        fun shelf(comicObj: String? = comic()): String {
            val comicPart = if (comicObj == null) "" else "\"comic\":$comicObj,"
            return """{$comicPart"addedAt":10,"updatedAt":20}"""
        }
        fun invalidShelf(comicObj: String? = comic(), label: String) {
            expectInvalid(
                envelope(tables = tablesJson(bookshelf = "[${shelf(comicObj)}]")),
                label,
            )
        }

        invalidShelf(comicObj = null, label = "missing comic")
        invalidShelf(comicObj = "null", label = "null comic")
        invalidShelf(comicObj = "[]", label = "array comic")
        for (field in listOf("sourceId", "id", "title", "status", "contentRating")) {
            invalidShelf(comicObj = comic(remove = field), label = "missing comic.$field")
        }
        invalidShelf(comicObj = comic(mapOf("sourceId" to "\"\"")), label = "empty sourceId")
        invalidShelf(comicObj = comic(mapOf("sourceId" to "\"  \"")), label = "blank sourceId")
        invalidShelf(comicObj = comic(mapOf("id" to "\"\"")), label = "empty id")
        invalidShelf(comicObj = comic(mapOf("title" to "123")), label = "numeric title")
        invalidShelf(comicObj = comic(mapOf("title" to "null")), label = "null title")
        for (status in listOf("\"ONGOING\"", "\"unknown \"", "\"bogus\"", "1", "null")) {
            invalidShelf(
                comicObj = comic(mapOf("status" to status)),
                label = "invalid status $status",
            )
        }
        for (rating in listOf("\"SAFE\"", "\"bogus\"", "1", "null")) {
            invalidShelf(
                comicObj = comic(mapOf("contentRating" to rating)),
                label = "invalid rating $rating",
            )
        }
        // 将外层 required 字段改坏：直接构造记录
        val badRecords = listOf(
            """{"comic":${comic()},"updatedAt":1}""",
            """{"comic":${comic()},"addedAt":1}""",
            """{"comic":${comic()},"addedAt":"1","updatedAt":1}""",
            """{"comic":${comic()},"addedAt":1.5,"updatedAt":1}""",
            """{"comic":${comic()},"addedAt":true,"updatedAt":1}""",
            """{"comic":${comic()},"addedAt":-1,"updatedAt":1}""",
            """{"comic":${comic()},"addedAt":1,"updatedAt":-1}""",
            """{"comic":${comic()},"addedAt":1,"updatedAt":"1"}""",
        )
        badRecords.forEachIndexed { index, record ->
            expectInvalid(
                envelope(tables = tablesJson(bookshelf = "[$record]")),
                "bad bookshelf record $index",
            )
        }

        val badOptionalValues = listOf(
            "\"altTitle\":1", "\"altTitle\":{}", "\"description\":true", "\"coverUrl\":[]",
            "\"author\":1", "\"artist\":false", "\"originalLanguage\":1", "\"latestChapter\":[]",
            "\"year\":\"2024\"", "\"year\":2024.5", "\"year\":true", "\"year\":{}",
            "\"followedCount\":\"10\"", "\"followedCount\":1.5", "\"followedCount\":false",
            "\"updatedAt\":\"1\"", "\"updatedAt\":-1", "\"updatedAt\":1.5", "\"updatedAt\":true",
            "\"tags\":\"x\"", "\"tags\":[1]", "\"tags\":[null]", "\"tags\":{}",
            "\"availableLanguages\":\"zh\"", "\"availableLanguages\":[true]",
        )
        for (bad in badOptionalValues) {
            val invalidComic = comic().dropLast(1) + ",$bad}"
            invalidShelf(comicObj = invalidComic, label = "bad optional $bad")
        }
    }

    @Test
    fun historyValidationRejectsMalformedFieldsEnumsAndPages() {
        fun history(fields: Map<String, String>): String =
            fields.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) -> "\"$k\":$v" }

        val base = linkedMapOf(
            "sourceId" to "\"dongman\"",
            "mangaId" to "\"m1\"",
            "comicTitle" to "\"作品\"",
            "chapterId" to "\"c1\"",
            "chapterTitle" to "\"第一话\"",
            "pageIndex" to "0",
            "pageCount" to "0",
            "updatedAt" to "100",
        )
        fun invalidHistory(overrides: Map<String, String> = emptyMap(), remove: List<String> = emptyList(), label: String) {
            val fields = LinkedHashMap(base)
            remove.forEach { fields.remove(it) }
            fields.putAll(overrides)
            expectInvalid(
                envelope(tables = tablesJson(history = "[${history(fields)}]")),
                label,
            )
        }

        for (field in listOf("sourceId", "mangaId", "comicTitle", "chapterId", "chapterTitle", "pageIndex", "pageCount", "updatedAt")) {
            invalidHistory(remove = listOf(field), label = "history missing $field")
        }
        invalidHistory(mapOf("sourceId" to "\"\""), label = "history empty sourceId")
        invalidHistory(mapOf("sourceId" to "\" \""), label = "history blank sourceId")
        invalidHistory(mapOf("mangaId" to "\"\""), label = "history empty mangaId")
        invalidHistory(mapOf("chapterId" to "\"\""), label = "history empty chapterId")
        invalidHistory(mapOf("comicTitle" to "1"), label = "history numeric comicTitle")
        invalidHistory(mapOf("chapterTitle" to "null"), label = "history null chapterTitle")
        invalidHistory(mapOf("updatedAt" to "-1"), label = "history negative updatedAt")
        invalidHistory(mapOf("updatedAt" to "\"1\""), label = "history string updatedAt")
        invalidHistory(mapOf("updatedAt" to "1.5"), label = "history decimal updatedAt")
        invalidHistory(mapOf("updatedAt" to "true"), label = "history bool updatedAt")
        invalidHistory(mapOf("pageIndex" to "-1"), label = "history negative pageIndex")
        invalidHistory(mapOf("pageCount" to "-1"), label = "history negative pageCount")
        invalidHistory(mapOf("pageIndex" to "10", "pageCount" to "10"), label = "history pageIndex == pageCount")
        invalidHistory(mapOf("pageIndex" to "11", "pageCount" to "10"), label = "history pageIndex > pageCount")
        invalidHistory(mapOf("pageIndex" to "1", "pageCount" to "0"), label = "history nonzero index with zero count")
        invalidHistory(mapOf("pageIndex" to "\"0\""), label = "history string pageIndex")
        invalidHistory(mapOf("pageCount" to "1.0"), label = "history decimal pageCount")
        invalidHistory(mapOf("comicStatus" to "\"bogus\""), label = "history bad comicStatus")
        invalidHistory(mapOf("comicStatus" to "1"), label = "history numeric comicStatus")
        val badOptionalValues = listOf(
            "\"comicAuthor\":1", "\"comicCoverUrl\":[]", "\"comicDescription\":false",
            "\"comicTags\":\"x\"", "\"comicTags\":[1]", "\"comicTags\":[null]",
            "\"chapterNumber\":1", "\"chapterNumber\":true",
            "\"chapterIndex\":-1", "\"chapterIndex\":\"1\"", "\"chapterIndex\":1.5", "\"chapterIndex\":true",
            "\"verticalOffset\":-1", "\"verticalOffset\":\"1\"", "\"verticalOffset\":1.5",
        )
        for (bad in badOptionalValues) {
            val invalid = history(base).dropLast(1) + ",$bad}"
            expectInvalid(
                envelope(tables = tablesJson(history = "[$invalid]")),
                "history bad optional $bad",
            )
        }
    }

    @Test
    fun progressValidationRejectsMalformedFieldsBooleansAndPages() {
        fun progress(fields: Map<String, String>): String =
            fields.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) -> "\"$k\":$v" }

        val base = linkedMapOf(
            "sourceId" to "\"dongman\"",
            "chapterId" to "\"c1\"",
            "mangaId" to "\"m1\"",
            "mangaTitle" to "\"作品\"",
            "chapterTitle" to "\"第一话\"",
            "pageIndex" to "0",
            "pageCount" to "0",
            "completed" to "false",
            "updatedAt" to "100",
        )
        fun invalidProgress(overrides: Map<String, String> = emptyMap(), remove: List<String> = emptyList(), label: String) {
            val fields = LinkedHashMap(base)
            remove.forEach { fields.remove(it) }
            fields.putAll(overrides)
            expectInvalid(
                envelope(tables = tablesJson(chapterProgress = "[${progress(fields)}]")),
                label,
            )
        }

        for (field in listOf("sourceId", "chapterId", "mangaId", "mangaTitle", "chapterTitle", "pageIndex", "pageCount", "completed", "updatedAt")) {
            invalidProgress(remove = listOf(field), label = "progress missing $field")
        }
        invalidProgress(mapOf("sourceId" to "\"\""), label = "progress empty sourceId")
        invalidProgress(mapOf("chapterId" to "\" \""), label = "progress blank chapterId")
        invalidProgress(mapOf("mangaId" to "\"\""), label = "progress empty mangaId")
        invalidProgress(mapOf("mangaTitle" to "1"), label = "progress numeric mangaTitle")
        invalidProgress(mapOf("chapterTitle" to "null"), label = "progress null chapterTitle")
        invalidProgress(mapOf("completed" to "1"), label = "progress completed 1")
        invalidProgress(mapOf("completed" to "\"true\""), label = "progress completed string")
        invalidProgress(mapOf("completed" to "null"), label = "progress completed null")
        invalidProgress(mapOf("markedRead" to "1"), label = "progress markedRead 1")
        invalidProgress(mapOf("markedRead" to "\"false\""), label = "progress markedRead string")
        invalidProgress(mapOf("updatedAt" to "\"100\""), label = "progress string updatedAt")
        invalidProgress(mapOf("updatedAt" to "-1"), label = "progress negative updatedAt")
        invalidProgress(mapOf("updatedAt" to "100.0"), label = "progress decimal updatedAt")
        invalidProgress(mapOf("updatedAt" to "true"), label = "progress boolean updatedAt")
        invalidProgress(mapOf("pageIndex" to "-1"), label = "progress negative pageIndex")
        invalidProgress(mapOf("pageCount" to "-1"), label = "progress negative pageCount")
        invalidProgress(mapOf("pageIndex" to "5", "pageCount" to "5"), label = "progress pageIndex == pageCount")
        invalidProgress(mapOf("pageIndex" to "1", "pageCount" to "0"), label = "progress nonzero index zero count")
        invalidProgress(mapOf("pageIndex" to "1.0"), label = "progress decimal pageIndex")
        invalidProgress(mapOf("verticalOffset" to "-1"), label = "progress negative verticalOffset")
        invalidProgress(mapOf("verticalOffset" to "\"0\""), label = "progress string verticalOffset")
        invalidProgress(mapOf("verticalOffset" to "1.5"), label = "progress decimal verticalOffset")
        invalidProgress(mapOf("verticalOffset" to "true"), label = "progress boolean verticalOffset")
    }

    @Test
    fun rejectsDeeplyNestedJsonWithReadableErrorInsteadOfStackOverflow() {
        val nested = "[".repeat(5000) + "]".repeat(5000)
        val json = envelope(tables = """{"bookshelf":$nested}""")
        val error = expectInvalid(json, "deep nesting")
        assertTrue(error.message.orEmpty().contains("嵌套"))
    }

    @Test
    fun enforces32MiBBoundOnDecode() {
        val oversized = " ".repeat((MAX_SYNC_BYTES + 1L).toInt())
        val error = expectInvalid(oversized, "oversized")
        assertTrue(error.message.orEmpty().contains("过大"))
        assertTrue(error.message.orEmpty().contains("32 MiB"))

        val minimal = envelope(tables = "{}", summary = null, exportedAt = null)
        val compact = minimal.replace(" ", "")
        val minimalBytes = compact.toByteArray(Charsets.UTF_8).size.toLong()
        assertTrue(minimalBytes < MAX_SYNC_BYTES)
        assertEquals(MAX_SYNC_BYTES, SyncPackageCodec.MAX_BYTES)

        // 超过上限的多字节 UTF-8（字符数小于上限但字节数超限）
        val multiByteOverhead = MAX_SYNC_BYTES / 3L + 1L
        val multibyte = "中".repeat(multiByteOverhead.toInt())
        val multiError = expectInvalid(multibyte, "multibyte oversized")
        assertTrue(multiError.message.orEmpty().contains("过大"))

        // 恰好 32 MiB（UTF-8 字节数）应被接受，再多 1 字节拒绝
        val base = envelope(tables = "{}", summary = null, exportedAt = null)
        val padding = (MAX_SYNC_BYTES - base.toByteArray(Charsets.UTF_8).size.toLong()).toInt()
        val exact = base + " ".repeat(padding)
        assertEquals(MAX_SYNC_BYTES, exact.toByteArray(Charsets.UTF_8).size.toLong())
        assertEquals(SYNC_FORMAT, codec.decode(exact).format)
        val exactError = expectInvalid(exact + " ", "exact + 1")
        assertTrue(exactError.message.orEmpty().contains("过大"))
    }
}
