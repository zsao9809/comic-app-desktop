package com.baimiao.desktop.data.db

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val dbJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val tagsSerializer = ListSerializer(String.serializer())
private val chaptersSerializer = ListSerializer(Chapter.serializer())

private fun PreparedStatement.setStringOrNull(index: Int, value: String?) {
    if (value == null) setNull(index, Types.VARCHAR) else setString(index, value)
}

private fun encodeTags(tags: List<String>): String = dbJson.encodeToString(tagsSerializer, tags)

private fun decodeTags(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { dbJson.decodeFromString(tagsSerializer, raw) }.getOrDefault(emptyList())
}

private fun encodeStatus(status: PublicationStatus): String = status.name

private fun decodeStatus(raw: String?): PublicationStatus =
    PublicationStatus.entries.firstOrNull { it.name == raw || it.wireValue == raw } ?: PublicationStatus.UNKNOWN

/** 规范化导入的搜索历史：trim、去重（保留最新时间）、按时间降序并截断到上限。 */
internal fun normalizeSearchEntries(entries: List<SearchHistoryEntry>): List<SearchHistoryEntry> {
    val byQuery = LinkedHashMap<String, SearchHistoryEntry>()
    for (entry in entries) {
        val query = entry.query.trim()
        if (query.isEmpty()) continue
        val normalized = SearchHistoryEntry(query = query, searchedAt = entry.searchedAt.coerceAtLeast(0L))
        val existing = byQuery[query]
        if (existing == null || normalized.searchedAt > existing.searchedAt) {
            byQuery[query] = normalized
        }
    }
    return byQuery.values.sortedByDescending { it.searchedAt }.take(LibraryRepository.MAX_SEARCH_HISTORY)
}

private const val PROGRESS_COLUMNS =
    "source_id, chapter_id, manga_id, page_index, page_count, vertical_offset, completed, marked_read, updated_at"

private val HISTORY_COLUMNS = """
    h.source_id AS h_source_id,
    h.manga_id AS h_manga_id,
    h.comic_title AS h_comic_title,
    h.comic_author AS h_comic_author,
    h.comic_cover_url AS h_comic_cover_url,
    h.comic_description AS h_comic_description,
    h.comic_status AS h_comic_status,
    h.comic_tags_json AS h_comic_tags_json,
    h.chapter_id AS h_chapter_id,
    h.chapter_title AS h_chapter_title,
    h.chapter_number AS h_chapter_number,
    h.chapter_index AS h_chapter_index,
    h.page_index AS h_page_index,
    h.page_count AS h_page_count,
    h.vertical_offset AS h_vertical_offset,
    h.updated_at AS h_updated_at
""".trimIndent()

private val BOOKSHELF_SELECT = """
    SELECT
        b.source_id AS b_source_id,
        b.manga_id AS b_manga_id,
        b.comic_json AS b_comic_json,
        b.added_at AS b_added_at,
        h.chapter_id AS h_chapter_id,
        h.chapter_title AS h_chapter_title,
        h.chapter_number AS h_chapter_number,
        h.chapter_index AS h_chapter_index,
        h.page_index AS h_page_index,
        h.page_count AS h_page_count,
        h.vertical_offset AS h_vertical_offset,
        h.updated_at AS h_updated_at,
        EXISTS (
            SELECT 1 FROM chapter_progress p
            WHERE p.source_id = b.source_id AND p.manga_id = b.manga_id
        ) AS has_progress
    FROM bookshelf b
    LEFT JOIN reading_history h ON h.source_id = b.source_id AND h.manga_id = b.manga_id
""".trimIndent()

private const val SQL_UPSERT_BOOKSHELF = """
    INSERT INTO bookshelf (source_id, manga_id, title, comic_json, added_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?)
    ON CONFLICT(source_id, manga_id) DO UPDATE SET
        title = excluded.title,
        comic_json = excluded.comic_json,
        updated_at = excluded.updated_at
"""

private const val SQL_UPSERT_PROGRESS = """
    INSERT INTO chapter_progress (
        source_id, chapter_id, manga_id, page_index, page_count,
        vertical_offset, completed, marked_read, updated_at
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(source_id, chapter_id) DO UPDATE SET
        manga_id = excluded.manga_id,
        page_index = excluded.page_index,
        page_count = excluded.page_count,
        vertical_offset = excluded.vertical_offset,
        completed = excluded.completed,
        marked_read = excluded.marked_read,
        updated_at = excluded.updated_at
"""

private const val SQL_UPSERT_HISTORY = """
    INSERT INTO reading_history (
        source_id, manga_id, comic_title, comic_author, comic_cover_url, comic_description,
        comic_status, comic_tags_json, chapter_id, chapter_title, chapter_number, chapter_index,
        page_index, page_count, vertical_offset, updated_at
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(source_id, manga_id) DO UPDATE SET
        comic_title = excluded.comic_title,
        comic_author = excluded.comic_author,
        comic_cover_url = excluded.comic_cover_url,
        comic_description = excluded.comic_description,
        comic_status = excluded.comic_status,
        comic_tags_json = excluded.comic_tags_json,
        chapter_id = excluded.chapter_id,
        chapter_title = excluded.chapter_title,
        chapter_number = excluded.chapter_number,
        chapter_index = excluded.chapter_index,
        page_index = excluded.page_index,
        page_count = excluded.page_count,
        vertical_offset = excluded.vertical_offset,
        updated_at = excluded.updated_at
"""

private const val SQL_UPSERT_CACHE_KEEP_CHAPTERS = """
    INSERT INTO comic_cache (source_id, manga_id, comic_json, chapters_json, updated_at)
    VALUES (?, ?, ?, ?, ?)
    ON CONFLICT(source_id, manga_id) DO UPDATE SET
        comic_json = excluded.comic_json,
        updated_at = excluded.updated_at
"""

private const val SQL_UPSERT_CACHE_WITH_CHAPTERS = """
    INSERT INTO comic_cache (source_id, manga_id, comic_json, chapters_json, updated_at)
    VALUES (?, ?, ?, ?, ?)
    ON CONFLICT(source_id, manga_id) DO UPDATE SET
        comic_json = excluded.comic_json,
        chapters_json = excluded.chapters_json,
        updated_at = excluded.updated_at
"""

/**
 * 本地持久化仓库：书架、阅读历史、章节进度、搜索历史、作品/章节缓存与快照导入导出。
 *
 * 所有时间戳来自注入的 [clock]（[saveProgress] 使用 [ProgressUpdate.updatedAt]），便于测试确定性。
 */
class LibraryRepository(
    private val database: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    // ---------------------------------------------------------------------
    // 书架
    // ---------------------------------------------------------------------

    /** 加入书架；重复加入只刷新作品元数据与 updated_at，不重置 added_at。 */
    suspend fun addToBookshelf(comic: Comic) {
        require(comic.sourceId.isNotBlank()) { "comic.sourceId 不能为空" }
        require(comic.id.isNotBlank()) { "comic.id 不能为空" }
        database.transaction { conn ->
            val now = clock()
            val comicJson = dbJson.encodeToString(Comic.serializer(), comic)
            conn.prepareStatement(SQL_UPSERT_BOOKSHELF).use { st ->
                st.setString(1, comic.sourceId)
                st.setString(2, comic.id)
                st.setString(3, comic.title)
                st.setString(4, comicJson)
                st.setLong(5, now)
                st.setLong(6, now)
                st.executeUpdate()
            }
        }
    }

    /** 只移出书架，保留历史、阅读进度与下载。 */
    suspend fun removeFromBookshelf(sourceId: String, mangaId: String) {
        database.transaction { conn ->
            conn.prepareStatement("DELETE FROM bookshelf WHERE source_id = ? AND manga_id = ?").use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeUpdate()
            }
        }
    }

    suspend fun isInBookshelf(sourceId: String, mangaId: String): Boolean =
        database.read { conn ->
            conn.prepareStatement("SELECT 1 FROM bookshelf WHERE source_id = ? AND manga_id = ? LIMIT 1").use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeQuery().use { rs -> rs.next() }
            }
        }

    suspend fun getBookshelfItem(sourceId: String, mangaId: String): BookshelfItem? =
        database.read { conn ->
            conn.prepareStatement("$BOOKSHELF_SELECT\nWHERE b.source_id = ? AND b.manga_id = ?").use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeQuery().use { rs -> if (rs.next()) mapBookshelfRow(rs) else null }
            }
        }

    suspend fun listBookshelf(
        sort: BookshelfSort = BookshelfSort.RECENT_READ,
        filter: BookshelfFilter = BookshelfFilter.ALL,
    ): List<BookshelfItem> = database.read { conn ->
        val items = conn.prepareStatement(BOOKSHELF_SELECT).use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(mapBookshelfRow(rs))
                }
            }
        }
        items
            .asSequence()
            .filter { item ->
                when (filter) {
                    BookshelfFilter.ALL -> true
                    BookshelfFilter.READING -> item.isReading
                    BookshelfFilter.UNREAD -> !item.isReading
                }
            }
            .sortedWith(bookshelfComparator(sort))
            .toList()
    }

    // ---------------------------------------------------------------------
    // 历史
    // ---------------------------------------------------------------------

    /** 全部阅读历史，按 updatedAt 降序。 */
    suspend fun listHistory(): List<HistoryItem> = database.read { conn ->
        conn.prepareStatement(
            """
            SELECT $HISTORY_COLUMNS,
                EXISTS (
                    SELECT 1 FROM bookshelf b
                    WHERE b.source_id = h.source_id AND b.manga_id = h.manga_id
                ) AS in_bookshelf
            FROM reading_history h
            ORDER BY h.updated_at DESC, h.source_id ASC, h.manga_id ASC
            """.trimIndent(),
        ).use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(mapHistoryItem(rs))
                }
            }
        }
    }

    suspend fun getHistory(sourceId: String, mangaId: String): HistoryItem? = database.read { conn ->
        conn.prepareStatement(
            """
            SELECT $HISTORY_COLUMNS,
                EXISTS (
                    SELECT 1 FROM bookshelf b
                    WHERE b.source_id = h.source_id AND b.manga_id = h.manga_id
                ) AS in_bookshelf
            FROM reading_history h
            WHERE h.source_id = ? AND h.manga_id = ?
            """.trimIndent(),
        ).use { st ->
            st.setString(1, sourceId)
            st.setString(2, mangaId)
            st.executeQuery().use { rs -> if (rs.next()) mapHistoryItem(rs) else null }
        }
    }

    /** 仅隐藏历史行，保留章节进度与书架。 */
    suspend fun hideHistory(sourceId: String, mangaId: String) {
        database.transaction { conn ->
            conn.prepareStatement("DELETE FROM reading_history WHERE source_id = ? AND manga_id = ?").use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeUpdate()
            }
        }
    }

    /** 删除该作品的历史与全部章节进度；保留书架、缓存、搜索历史。 */
    suspend fun removeHistoryAndProgress(sourceId: String, mangaId: String) {
        database.transaction { conn ->
            conn.prepareStatement("DELETE FROM reading_history WHERE source_id = ? AND manga_id = ?").use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeUpdate()
            }
            conn.prepareStatement("DELETE FROM chapter_progress WHERE source_id = ? AND manga_id = ?").use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeUpdate()
            }
        }
    }

    /** 清空全部历史与章节进度；保留书架、缓存、搜索历史。 */
    suspend fun clearHistoryAndProgress() {
        database.transaction { conn ->
            conn.createStatement().use { st ->
                st.executeUpdate("DELETE FROM reading_history")
                st.executeUpdate("DELETE FROM chapter_progress")
            }
        }
    }

    /** [clearHistoryAndProgress] 的语义别名，便于“清除全部阅读进度”的 UI 调用。 */
    suspend fun clearAllReadingProgress() = clearHistoryAndProgress()

    // ---------------------------------------------------------------------
    // 阅读进度
    // ---------------------------------------------------------------------

    /**
     * 单事务写入章节进度与阅读历史。
     *
     * - pageCount<=0 或 chapterId/sourceId/mangaId 为空时忽略；
     * - completed 粘性：已完成为 true 或本次到达末页即保持 true；
     * - 历史只在 update.updatedAt >= 现有历史 updated_at 时覆盖，避免迟到的旧章节回写；
     * - 已读完章节回看第 0 页（页数不变、历史仍指向该章）时，历史页码保留旧值，进度正常写入。
     */
    suspend fun saveProgress(update: ProgressUpdate) {
        if (update.sourceId.isBlank() || update.mangaId.isBlank() || update.chapterId.isBlank() || update.pageCount <= 0) {
            return
        }
        val safePage = update.pageIndex.coerceIn(0, update.pageCount - 1)
        val safeOffset = update.verticalOffset.coerceAtLeast(0)

        database.transaction { conn ->
            val existing = selectProgressRow(conn, update.sourceId, update.chapterId)
            val completed = existing?.completed == true || safePage >= update.pageCount - 1
            val markedRead = existing?.markedRead == true

            upsertProgressRow(
                conn,
                ChapterProgress(
                    sourceId = update.sourceId,
                    chapterId = update.chapterId,
                    mangaId = update.mangaId,
                    pageIndex = safePage,
                    pageCount = update.pageCount,
                    verticalOffset = safeOffset,
                    completed = completed,
                    markedRead = markedRead,
                    updatedAt = update.updatedAt,
                ),
            )

            val previousHistory = selectHistoryRecord(conn, update.sourceId, update.mangaId)
            if (previousHistory == null || update.updatedAt >= previousHistory.updatedAt) {
                val historyPage = if (
                    existing?.completed == true &&
                    safePage == 0 &&
                    previousHistory != null &&
                    previousHistory.chapterId == update.chapterId &&
                    previousHistory.pageCount == update.pageCount
                ) {
                    previousHistory.pageIndex.coerceIn(0, update.pageCount - 1)
                } else {
                    safePage
                }
                upsertHistoryRow(
                    conn,
                    HistoryRecord(
                        sourceId = update.sourceId,
                        mangaId = update.mangaId,
                        comicTitle = update.comicTitle,
                        comicAuthor = update.comicAuthor,
                        comicCoverUrl = update.comicCoverUrl,
                        comicDescription = update.comicDescription,
                        comicStatus = update.comicStatus,
                        comicTags = update.comicTags,
                        chapterId = update.chapterId,
                        chapterTitle = update.chapterTitle,
                        chapterNumber = update.chapterNumber,
                        chapterIndex = update.chapterIndex,
                        pageIndex = historyPage,
                        pageCount = update.pageCount,
                        verticalOffset = safeOffset,
                        updatedAt = update.updatedAt,
                    ),
                )
            }
        }
    }

    /** 某作品全部章节进度，key 为 chapterId。 */
    suspend fun getProgress(sourceId: String, mangaId: String): Map<String, ChapterProgress> =
        database.read { conn ->
            conn.prepareStatement(
                "SELECT $PROGRESS_COLUMNS FROM chapter_progress WHERE source_id = ? AND manga_id = ? ORDER BY chapter_id ASC",
            ).use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeQuery().use { rs ->
                    val result = LinkedHashMap<String, ChapterProgress>()
                    while (rs.next()) {
                        val progress = mapProgressRow(rs)
                        result[progress.chapterId] = progress
                    }
                    result
                }
            }
        }

    suspend fun getProgressForChapter(sourceId: String, chapterId: String): ChapterProgress? =
        database.read { conn -> selectProgressRow(conn, sourceId, chapterId) }

    /**
     * 手动标记章节已读/未读。
     *
     * - read=true：completed=1、marked_read=1；pageCount 未知时保留现有/0，已知时取现有与 chapter.pageCount 较大者；
     *   pageCount>0 时 pageIndex 取 max(现有, pageCount-1)；
     * - read=false：清 completed/marked_read、pageIndex=0、verticalOffset=0；若历史指向该章同步重置历史页码与偏移。
     * 不创建或重排阅读历史。
     */
    suspend fun markChapterRead(comic: Comic, chapter: Chapter, read: Boolean) {
        require(comic.sourceId.isNotBlank()) { "comic.sourceId 不能为空" }
        require(comic.id.isNotBlank()) { "comic.id 不能为空" }
        if (chapter.id.isBlank()) return
        database.transaction { conn ->
            applyChapterReadState(conn, comic, chapter, read, clock())
        }
    }

    /**
     * 批量标记章节已读/未读（单事务，逐章语义与 [markChapterRead] 完全一致）。
     *
     * 空白 chapterId 忽略，重复 chapter.id 去重；不创建或重排阅读历史。
     */
    suspend fun markChaptersRead(comic: Comic, chapters: List<Chapter>, read: Boolean) {
        require(comic.sourceId.isNotBlank()) { "comic.sourceId 不能为空" }
        require(comic.id.isNotBlank()) { "comic.id 不能为空" }
        val targets = chapters.filter { it.id.isNotBlank() }.distinctBy { it.id }
        if (targets.isEmpty()) return
        database.transaction { conn ->
            val now = clock()
            for (chapter in targets) {
                applyChapterReadState(conn, comic, chapter, read, now)
            }
        }
    }

    /** [markChaptersRead] 的语义别名，便于“全选已读/未读”UI 调用。 */
    suspend fun markAllChaptersRead(comic: Comic, chapters: List<Chapter>, read: Boolean) =
        markChaptersRead(comic, chapters, read)

    private fun applyChapterReadState(
        conn: Connection,
        comic: Comic,
        chapter: Chapter,
        read: Boolean,
        now: Long,
    ) {
        val existing = selectProgressRow(conn, comic.sourceId, chapter.id)
        if (read) {
            val pageCount = if (chapter.pageCount > 0) {
                maxOf(chapter.pageCount, existing?.pageCount ?: 0)
            } else {
                existing?.pageCount ?: 0
            }
            val pageIndex = if (pageCount > 0) {
                maxOf(existing?.pageIndex ?: 0, pageCount - 1)
            } else {
                existing?.pageIndex ?: 0
            }
            upsertProgressRow(
                conn,
                ChapterProgress(
                    sourceId = comic.sourceId,
                    chapterId = chapter.id,
                    mangaId = comic.id,
                    pageIndex = pageIndex,
                    pageCount = pageCount,
                    verticalOffset = existing?.verticalOffset ?: 0,
                    completed = true,
                    markedRead = true,
                    updatedAt = now,
                ),
            )
        } else {
            if (existing != null) {
                upsertProgressRow(
                    conn,
                    existing.copy(
                        mangaId = comic.id,
                        pageIndex = 0,
                        verticalOffset = 0,
                        completed = false,
                        markedRead = false,
                        updatedAt = now,
                    ),
                )
            }
            conn.prepareStatement(
                "UPDATE reading_history SET page_index = 0, vertical_offset = 0 " +
                    "WHERE source_id = ? AND manga_id = ? AND chapter_id = ?",
            ).use { st ->
                st.setString(1, comic.sourceId)
                st.setString(2, comic.id)
                st.setString(3, chapter.id)
                st.executeUpdate()
            }
        }
    }

    // ---------------------------------------------------------------------
    // 阅读统计
    // ---------------------------------------------------------------------

    /**
     * 阅读统计：书架收藏数、已读完章节数（completed=1）、本周更新章节数与本周活跃天数。
     *
     * 本周从本地时区（[ZoneId.systemDefault]）包含 [nowMillis] 的日期所在周的周一 00:00 起算。
     */
    suspend fun getReadingStats(nowMillis: Long = clock()): ReadingStats {
        val zone = ZoneId.systemDefault()
        val currentDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val weekStart = currentDate
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
        return database.read { conn ->
            val libraryCount = conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM bookshelf").use { rs ->
                    if (rs.next()) rs.getInt(1) else 0
                }
            }
            val completedChapters = conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM chapter_progress WHERE completed = 1").use { rs ->
                    if (rs.next()) rs.getInt(1) else 0
                }
            }
            val weeklyUpdatedAt = conn.prepareStatement(
                "SELECT updated_at FROM chapter_progress WHERE updated_at >= ?",
            ).use { st ->
                st.setLong(1, weekStart)
                st.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) add(rs.getLong("updated_at"))
                    }
                }
            }
            val activeDays = weeklyUpdatedAt.mapTo(HashSet()) { timestamp ->
                Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
            }.size
            ReadingStats(
                libraryCount = libraryCount,
                completedChapters = completedChapters,
                chaptersThisWeek = weeklyUpdatedAt.size,
                activeDaysThisWeek = activeDays,
            )
        }
    }

    // ---------------------------------------------------------------------
    // 搜索历史
    // ---------------------------------------------------------------------

    /** 记录搜索词：trim 后忽略空串；重复词置顶；只保留最近 [MAX_SEARCH_HISTORY] 条。 */
    suspend fun addSearchQuery(query: String) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return
        database.transaction { conn ->
            val now = clock()
            val nextSeq = conn.createStatement().use { st ->
                st.executeQuery("SELECT COALESCE(MAX(seq), 0) + 1 FROM search_history").use { rs ->
                    if (rs.next()) rs.getLong(1) else 1L
                }
            }
            conn.prepareStatement(
                """
                INSERT INTO search_history (query, searched_at, seq) VALUES (?, ?, ?)
                ON CONFLICT(query) DO UPDATE SET searched_at = excluded.searched_at, seq = excluded.seq
                """.trimIndent(),
            ).use { st ->
                st.setString(1, normalized)
                st.setLong(2, now)
                st.setLong(3, nextSeq)
                st.executeUpdate()
            }
            conn.prepareStatement(
                """
                DELETE FROM search_history WHERE query NOT IN (
                    SELECT query FROM search_history ORDER BY searched_at DESC, seq DESC LIMIT ?
                )
                """.trimIndent(),
            ).use { st ->
                st.setInt(1, MAX_SEARCH_HISTORY)
                st.executeUpdate()
            }
        }
    }

    /** 搜索历史，按最近搜索时间降序。 */
    suspend fun getSearchHistory(): List<SearchHistoryEntry> = database.read { conn -> readSearchHistory(conn) }

    suspend fun removeSearchQuery(query: String) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return
        database.transaction { conn ->
            conn.prepareStatement("DELETE FROM search_history WHERE query = ?").use { st ->
                st.setString(1, normalized)
                st.executeUpdate()
            }
        }
    }

    suspend fun clearSearchHistory() {
        database.transaction { conn ->
            conn.createStatement().use { st -> st.executeUpdate("DELETE FROM search_history") }
        }
    }

    // ---------------------------------------------------------------------
    // 作品 / 章节缓存
    // ---------------------------------------------------------------------

    /**
     * 写入作品缓存。[chapters] 为 null 时保留已有章节缓存（没有则存空列表），否则整体替换章节列表。
     */
    suspend fun upsertComicCache(comic: Comic, chapters: List<Chapter>? = null) {
        require(comic.sourceId.isNotBlank()) { "comic.sourceId 不能为空" }
        require(comic.id.isNotBlank()) { "comic.id 不能为空" }
        val comicJson = dbJson.encodeToString(Comic.serializer(), comic)
        database.transaction { conn ->
            val now = clock()
            if (chapters == null) {
                val emptyChaptersJson = dbJson.encodeToString(chaptersSerializer, emptyList<Chapter>())
                conn.prepareStatement(SQL_UPSERT_CACHE_KEEP_CHAPTERS).use { st ->
                    st.setString(1, comic.sourceId)
                    st.setString(2, comic.id)
                    st.setString(3, comicJson)
                    st.setString(4, emptyChaptersJson)
                    st.setLong(5, now)
                    st.executeUpdate()
                }
            } else {
                val chaptersJson = dbJson.encodeToString(chaptersSerializer, chapters)
                conn.prepareStatement(SQL_UPSERT_CACHE_WITH_CHAPTERS).use { st ->
                    st.setString(1, comic.sourceId)
                    st.setString(2, comic.id)
                    st.setString(3, comicJson)
                    st.setString(4, chaptersJson)
                    st.setLong(5, now)
                    st.executeUpdate()
                }
            }
        }
    }

    /**
     * 只更新已缓存作品的摘要字段（latestChapter 与可选 updatedAt），保留章节列表与缓存写入时间。
     * 返回是否命中已有缓存行。
     */
    suspend fun updateCachedComicSummary(
        sourceId: String,
        mangaId: String,
        latestChapter: String?,
        updatedAt: Long? = null,
    ): Boolean = database.transaction { conn ->
        val existingJson = conn.prepareStatement(
            "SELECT comic_json FROM comic_cache WHERE source_id = ? AND manga_id = ?",
        ).use { st ->
            st.setString(1, sourceId)
            st.setString(2, mangaId)
            st.executeQuery().use { rs -> if (rs.next()) rs.getString("comic_json") else null }
        } ?: return@transaction false
        val existing = dbJson.decodeFromString(Comic.serializer(), existingJson)
        val updated = existing.copy(
            latestChapter = latestChapter,
            updatedAt = updatedAt ?: existing.updatedAt,
        )
        conn.prepareStatement(
            "UPDATE comic_cache SET comic_json = ? WHERE source_id = ? AND manga_id = ?",
        ).use { st ->
            st.setString(1, dbJson.encodeToString(Comic.serializer(), updated))
            st.setString(2, sourceId)
            st.setString(3, mangaId)
            st.executeUpdate()
        }
        true
    }

    suspend fun getCachedComic(sourceId: String, mangaId: String): CachedComic? =
        database.read { conn ->
            conn.prepareStatement(
                "SELECT comic_json, chapters_json, updated_at FROM comic_cache WHERE source_id = ? AND manga_id = ?",
            ).use { st ->
                st.setString(1, sourceId)
                st.setString(2, mangaId)
                st.executeQuery().use { rs ->
                    if (rs.next()) {
                        CachedComic(
                            comic = dbJson.decodeFromString(Comic.serializer(), rs.getString("comic_json")),
                            chapters = dbJson.decodeFromString(chaptersSerializer, rs.getString("chapters_json")),
                            updatedAt = rs.getLong("updated_at"),
                        )
                    } else {
                        null
                    }
                }
            }
        }

    // ---------------------------------------------------------------------
    // 快照导出 / 导入（BackupService 使用；下载任务不在其中）
    // ---------------------------------------------------------------------

    /** 导出全部本地阅读数据（书架、历史、进度、作品/章节缓存、搜索历史）。 */
    suspend fun exportSnapshot(): LibrarySnapshot = database.read { conn ->
        val bookshelf = conn.prepareStatement(
            "SELECT source_id, manga_id, comic_json, added_at, updated_at FROM bookshelf " +
                "ORDER BY added_at ASC, source_id ASC, manga_id ASC",
        ).use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            BookshelfRecord(
                                comic = dbJson.decodeFromString(Comic.serializer(), rs.getString("comic_json")),
                                addedAt = rs.getLong("added_at"),
                                updatedAt = rs.getLong("updated_at"),
                            ),
                        )
                    }
                }
            }
        }
        val history = conn.prepareStatement(
            "SELECT $HISTORY_COLUMNS FROM reading_history h " +
                "ORDER BY h.updated_at DESC, h.source_id ASC, h.manga_id ASC",
        ).use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(mapHistoryRecord(rs))
                }
            }
        }
        val progress = conn.prepareStatement(
            "SELECT $PROGRESS_COLUMNS FROM chapter_progress ORDER BY source_id ASC, chapter_id ASC",
        ).use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(mapProgressRow(rs))
                }
            }
        }
        val comicCache = conn.prepareStatement(
            "SELECT comic_json, chapters_json, updated_at FROM comic_cache ORDER BY source_id ASC, manga_id ASC",
        ).use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            CachedComic(
                                comic = dbJson.decodeFromString(Comic.serializer(), rs.getString("comic_json")),
                                chapters = dbJson.decodeFromString(chaptersSerializer, rs.getString("chapters_json")),
                                updatedAt = rs.getLong("updated_at"),
                            ),
                        )
                    }
                }
            }
        }
        val searchHistory = readSearchHistory(conn)
        LibrarySnapshot(
            bookshelf = bookshelf,
            history = history,
            progress = progress,
            comicCache = comicCache,
            searchHistory = searchHistory,
        )
    }

    /**
     * 用快照整体替换现有阅读数据（单事务，失败自动回滚）。
     * 调用方（[com.baimiao.desktop.data.backup.BackupService]）需在调用前完成字段校验。
     */
    suspend fun importSnapshot(snapshot: LibrarySnapshot) {
        val searchEntries = normalizeSearchEntries(snapshot.searchHistory)
        database.transaction { conn ->
            conn.createStatement().use { st ->
                st.executeUpdate("DELETE FROM bookshelf")
                st.executeUpdate("DELETE FROM reading_history")
                st.executeUpdate("DELETE FROM chapter_progress")
                st.executeUpdate("DELETE FROM comic_cache")
                st.executeUpdate("DELETE FROM search_history")
            }

            conn.prepareStatement(
                "INSERT OR REPLACE INTO bookshelf (source_id, manga_id, title, comic_json, added_at, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?)",
            ).use { st ->
                for (record in snapshot.bookshelf) {
                    val comic = record.comic
                    require(comic.sourceId.isNotBlank() && comic.id.isNotBlank()) { "书架记录缺少作品标识" }
                    st.setString(1, comic.sourceId)
                    st.setString(2, comic.id)
                    st.setString(3, comic.title)
                    st.setString(4, dbJson.encodeToString(Comic.serializer(), comic))
                    st.setLong(5, record.addedAt.coerceAtLeast(0L))
                    st.setLong(6, record.updatedAt.coerceAtLeast(0L))
                    st.executeUpdate()
                }
            }

            for (record in snapshot.history) {
                require(record.sourceId.isNotBlank() && record.mangaId.isNotBlank() && record.chapterId.isNotBlank()) {
                    "历史记录缺少必要标识"
                }
                val pageCount = record.pageCount.coerceAtLeast(0)
                val pageIndex = normalizePageIndex(record.pageIndex, pageCount)
                upsertHistoryRow(
                    conn,
                    record.copy(
                        chapterIndex = record.chapterIndex.coerceAtLeast(0),
                        pageIndex = pageIndex,
                        pageCount = pageCount,
                        verticalOffset = record.verticalOffset.coerceAtLeast(0),
                        updatedAt = record.updatedAt.coerceAtLeast(0L),
                    ),
                )
            }

            for (record in snapshot.progress) {
                require(record.sourceId.isNotBlank() && record.chapterId.isNotBlank() && record.mangaId.isNotBlank()) {
                    "阅读进度缺少必要标识"
                }
                val pageCount = record.pageCount.coerceAtLeast(0)
                upsertProgressRow(
                    conn,
                    record.copy(
                        pageIndex = normalizePageIndex(record.pageIndex, pageCount),
                        pageCount = pageCount,
                        verticalOffset = record.verticalOffset.coerceAtLeast(0),
                        updatedAt = record.updatedAt.coerceAtLeast(0L),
                    ),
                )
            }

            conn.prepareStatement(
                "INSERT OR REPLACE INTO comic_cache (source_id, manga_id, comic_json, chapters_json, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?)",
            ).use { st ->
                for (record in snapshot.comicCache) {
                    val comic = record.comic
                    require(comic.sourceId.isNotBlank() && comic.id.isNotBlank()) { "作品缓存缺少作品标识" }
                    st.setString(1, comic.sourceId)
                    st.setString(2, comic.id)
                    st.setString(3, dbJson.encodeToString(Comic.serializer(), comic))
                    st.setString(4, dbJson.encodeToString(chaptersSerializer, record.chapters))
                    st.setLong(5, record.updatedAt.coerceAtLeast(0L))
                    st.executeUpdate()
                }
            }

            conn.prepareStatement(
                "INSERT OR REPLACE INTO search_history (query, searched_at, seq) VALUES (?, ?, ?)",
            ).use { st ->
                val total = searchEntries.size
                searchEntries.forEachIndexed { index, entry ->
                    st.setString(1, entry.query)
                    st.setLong(2, entry.searchedAt)
                    st.setLong(3, (total - index).toLong())
                    st.executeUpdate()
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // 内部行映射与 SQL 辅助
    // ---------------------------------------------------------------------

    private fun bookshelfComparator(sort: BookshelfSort): Comparator<BookshelfItem> = when (sort) {
        BookshelfSort.RECENT_READ -> compareBy<BookshelfItem> { it.lastReadAt == null }
            .thenByDescending { it.lastReadAt ?: Long.MIN_VALUE }
            .thenByDescending { it.addedAt }
            .thenBy { it.comic.sourceId }
            .thenBy { it.comic.id }
        BookshelfSort.ADDED -> compareByDescending<BookshelfItem> { it.addedAt }
            .thenBy { it.comic.sourceId }
            .thenBy { it.comic.id }
        BookshelfSort.TITLE -> compareBy<BookshelfItem> { it.comic.title.lowercase(Locale.ROOT) }
            .thenBy { it.comic.title }
            .thenBy { it.comic.sourceId }
            .thenBy { it.comic.id }
    }

    private fun mapBookshelfRow(rs: ResultSet): BookshelfItem {
        val comic = dbJson.decodeFromString(Comic.serializer(), rs.getString("b_comic_json"))
        val historyChapterId = rs.getString("h_chapter_id")
        val summary = if (historyChapterId == null) {
            null
        } else {
            ReadingHistorySummary(
                chapterId = historyChapterId,
                chapterTitle = rs.getString("h_chapter_title") ?: "",
                chapterNumber = rs.getString("h_chapter_number"),
                chapterIndex = rs.getInt("h_chapter_index"),
                pageIndex = rs.getInt("h_page_index"),
                pageCount = rs.getInt("h_page_count"),
                verticalOffset = rs.getInt("h_vertical_offset"),
                updatedAt = rs.getLong("h_updated_at"),
            )
        }
        return BookshelfItem(
            comic = comic,
            addedAt = rs.getLong("b_added_at"),
            lastReadAt = summary?.updatedAt,
            history = summary,
            hasProgress = rs.getInt("has_progress") != 0,
        )
    }

    private fun mapHistoryRecord(rs: ResultSet): HistoryRecord = HistoryRecord(
        sourceId = rs.getString("h_source_id") ?: "",
        mangaId = rs.getString("h_manga_id") ?: "",
        comicTitle = rs.getString("h_comic_title") ?: "",
        comicAuthor = rs.getString("h_comic_author"),
        comicCoverUrl = rs.getString("h_comic_cover_url"),
        comicDescription = rs.getString("h_comic_description"),
        comicStatus = decodeStatus(rs.getString("h_comic_status")),
        comicTags = decodeTags(rs.getString("h_comic_tags_json")),
        chapterId = rs.getString("h_chapter_id") ?: "",
        chapterTitle = rs.getString("h_chapter_title") ?: "",
        chapterNumber = rs.getString("h_chapter_number"),
        chapterIndex = rs.getInt("h_chapter_index"),
        pageIndex = rs.getInt("h_page_index"),
        pageCount = rs.getInt("h_page_count"),
        verticalOffset = rs.getInt("h_vertical_offset"),
        updatedAt = rs.getLong("h_updated_at"),
    )

    private fun mapHistoryItem(rs: ResultSet): HistoryItem {
        val record = mapHistoryRecord(rs)
        return HistoryItem(
            sourceId = record.sourceId,
            mangaId = record.mangaId,
            comicTitle = record.comicTitle,
            comicAuthor = record.comicAuthor,
            comicCoverUrl = record.comicCoverUrl,
            comicDescription = record.comicDescription,
            comicStatus = record.comicStatus,
            comicTags = record.comicTags,
            chapterId = record.chapterId,
            chapterTitle = record.chapterTitle,
            chapterNumber = record.chapterNumber,
            chapterIndex = record.chapterIndex,
            pageIndex = record.pageIndex,
            pageCount = record.pageCount,
            verticalOffset = record.verticalOffset,
            updatedAt = record.updatedAt,
            inBookshelf = rs.getInt("in_bookshelf") != 0,
        )
    }

    private fun mapProgressRow(rs: ResultSet): ChapterProgress = ChapterProgress(
        sourceId = rs.getString("source_id") ?: "",
        chapterId = rs.getString("chapter_id") ?: "",
        mangaId = rs.getString("manga_id") ?: "",
        pageIndex = rs.getInt("page_index"),
        pageCount = rs.getInt("page_count"),
        verticalOffset = rs.getInt("vertical_offset"),
        completed = rs.getInt("completed") != 0,
        markedRead = rs.getInt("marked_read") != 0,
        updatedAt = rs.getLong("updated_at"),
    )

    private fun selectProgressRow(conn: Connection, sourceId: String, chapterId: String): ChapterProgress? =
        conn.prepareStatement(
            "SELECT $PROGRESS_COLUMNS FROM chapter_progress WHERE source_id = ? AND chapter_id = ?",
        ).use { st ->
            st.setString(1, sourceId)
            st.setString(2, chapterId)
            st.executeQuery().use { rs -> if (rs.next()) mapProgressRow(rs) else null }
        }

    private fun selectHistoryRecord(conn: Connection, sourceId: String, mangaId: String): HistoryRecord? =
        conn.prepareStatement(
            "SELECT $HISTORY_COLUMNS FROM reading_history h WHERE h.source_id = ? AND h.manga_id = ?",
        ).use { st ->
            st.setString(1, sourceId)
            st.setString(2, mangaId)
            st.executeQuery().use { rs -> if (rs.next()) mapHistoryRecord(rs) else null }
        }

    private fun readSearchHistory(conn: Connection): List<SearchHistoryEntry> =
        conn.prepareStatement(
            "SELECT query, searched_at FROM search_history ORDER BY searched_at DESC, seq DESC",
        ).use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(SearchHistoryEntry(query = rs.getString("query") ?: "", searchedAt = rs.getLong("searched_at")))
                    }
                }
            }
        }

    private fun upsertProgressRow(conn: Connection, progress: ChapterProgress) {
        conn.prepareStatement(SQL_UPSERT_PROGRESS).use { st ->
            st.setString(1, progress.sourceId)
            st.setString(2, progress.chapterId)
            st.setString(3, progress.mangaId)
            st.setInt(4, progress.pageIndex)
            st.setInt(5, progress.pageCount)
            st.setInt(6, progress.verticalOffset)
            st.setInt(7, if (progress.completed) 1 else 0)
            st.setInt(8, if (progress.markedRead) 1 else 0)
            st.setLong(9, progress.updatedAt)
            st.executeUpdate()
        }
    }

    private fun upsertHistoryRow(conn: Connection, record: HistoryRecord) {
        conn.prepareStatement(SQL_UPSERT_HISTORY).use { st ->
            st.setString(1, record.sourceId)
            st.setString(2, record.mangaId)
            st.setString(3, record.comicTitle)
            st.setStringOrNull(4, record.comicAuthor)
            st.setStringOrNull(5, record.comicCoverUrl)
            st.setStringOrNull(6, record.comicDescription)
            st.setString(7, encodeStatus(record.comicStatus))
            st.setString(8, encodeTags(record.comicTags))
            st.setString(9, record.chapterId)
            st.setString(10, record.chapterTitle)
            st.setStringOrNull(11, record.chapterNumber)
            st.setInt(12, record.chapterIndex)
            st.setInt(13, record.pageIndex)
            st.setInt(14, record.pageCount)
            st.setInt(15, record.verticalOffset)
            st.setLong(16, record.updatedAt)
            st.executeUpdate()
        }
    }

    private fun normalizePageIndex(pageIndex: Int, pageCount: Int): Int =
        if (pageCount > 0) pageIndex.coerceIn(0, pageCount - 1) else pageIndex.coerceAtLeast(0)

    companion object {
        const val MAX_SEARCH_HISTORY: Int = 20
    }
}
