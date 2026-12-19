package com.baimiao.desktop.data

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ChapterOrdering
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.core.reader.ProgressCoordinator
import com.baimiao.desktop.data.db.CachedComic
import com.baimiao.desktop.data.db.LibraryRepository
import com.baimiao.desktop.data.db.ProgressUpdate
import com.baimiao.desktop.data.download.DownloadStore
import com.baimiao.desktop.data.download.DownloadTask
import com.baimiao.desktop.data.source.SourceRegistry
import kotlinx.coroutines.CancellationException

data class DetailData(
    val comic: Comic,
    val chapters: List<Chapter>,
    val offline: Boolean = false,
    val offlineError: Throwable? = null,
)

data class ReaderPage(
    val index: Int,
    val imageUrl: String,
    val localFile: java.io.File? = null,
) {
    val model: Any get() = localFile ?: imageUrl
    val isLocal: Boolean get() = localFile != null
}

/**
 * Coordinates remote sources with local-first cache, downloaded chapters and progress persistence.
 * UI screens and the reader talk to this service instead of stitching those layers together.
 */
class CatalogService(
    private val sources: SourceRegistry,
    private val library: LibraryRepository,
    private val downloads: DownloadStore,
    private val progress: ProgressCoordinator,
) {
    private val maxChapterPages = 50

    /** Loads details + complete chapter list; falls back to local cache / downloads when offline. */
    suspend fun detailData(sourceId: String, mangaId: String, forceRefresh: Boolean = false): DetailData {
        val source = sources.require(sourceId)
        val cached = library.getCachedComic(sourceId, mangaId)
        try {
            val comic = if (forceRefresh) {
                source.detail(mangaId).also { fresh ->
                    // Refresh cached metadata immediately while chapters load.
                    cached?.chapters?.takeIf { it.isNotEmpty() }?.let { library.upsertComicCache(fresh, it) }
                }
            } else {
                source.detail(mangaId)
            }
            val fetchedChapters = fetchAllChapters(sourceId, mangaId)
            val chapters = ChapterOrdering.dedupeAndSort(
                if (fetchedChapters.isEmpty() && cached != null) cached.chapters else fetchedChapters,
                descending = false,
            )
            library.upsertComicCache(comic, chapters)
            return DetailData(comic = comic, chapters = chapters, offline = false)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            val fallback = cached ?: downloadFallback(sourceId, mangaId)
            if (fallback != null && (fallback.chapters.isNotEmpty() || cached != null)) {
                return DetailData(
                    comic = fallback.comic,
                    chapters = ChapterOrdering.dedupeAndSort(fallback.chapters, descending = false),
                    offline = true,
                    offlineError = error,
                )
            }
            throw error
        }
    }

    /** Loads every chapter feed page (max 50 x 100) keeping offset consistent with consumed raw slices. */
    suspend fun fetchAllChapters(sourceId: String, mangaId: String): List<Chapter> {
        val source = sources.require(sourceId)
        val all = ArrayList<Chapter>()
        var offset = 0
        var pages = 0
        while (pages < maxChapterPages) {
            val page = source.chapters(mangaId, offset, 100)
            all += page.items
            val next = page.nextOffset ?: (offset + page.items.size)
            if (!page.hasMore || next <= offset) break
            offset = next
            pages += 1
        }
        return ChapterOrdering.dedupe(all)
    }

    /**
     * Resolves chapter pages with offline-first semantics:
     * - fully downloaded chapter -> local files only (no network needed);
     * - partially downloaded -> fresh remote manifest with verified local files substituted;
     * - if refresh fails, persisted download page list is used as a fallback.
     */
    suspend fun readerPages(
        sourceId: String,
        mangaId: String,
        chapterId: String,
        dataSaver: Boolean,
    ): List<ReaderPage> {
        val persisted = runCatching { downloads.findTaskPages(sourceId, mangaId, chapterId) }.getOrNull().orEmpty()
        val localByIndex = persisted.associateBy { it.pageIndex }
        val allLocal = persisted.isNotEmpty() && persisted.all { page ->
            page.localPath?.let { path -> java.io.File(path).let { it.isFile && it.length() > 0L } } == true
        }
        if (allLocal) {
            return persisted.sortedBy { it.pageIndex }.map { page ->
                ReaderPage(index = page.pageIndex, imageUrl = page.imageUrl, localFile = java.io.File(page.localPath!!))
            }
        }
        return try {
            val remote = sources.require(sourceId).pages(chapterId, dataSaver)
            if (remote.isEmpty()) throw SourceException.NotFound()
            remote.map { page ->
                val local = localByIndex[page.index]?.let { saved ->
                    saved.localPath?.let(::java.io.File)?.takeIf { it.isFile && it.length() > 0L }
                }
                ReaderPage(index = page.index, imageUrl = page.imageUrl, localFile = local)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (persisted.isNotEmpty()) {
                persisted.sortedBy { it.pageIndex }.map { page ->
                    val local = page.localPath?.let(::java.io.File)?.takeIf { it.isFile && it.length() > 0L }
                    ReaderPage(index = page.pageIndex, imageUrl = page.imageUrl, localFile = local)
                }
            } else {
                throw error
            }
        }
    }

    suspend fun cacheComic(comic: Comic, chapters: List<Chapter>) {
        library.upsertComicCache(comic, chapters)
    }

    suspend fun cacheComicMetadata(comic: Comic) {
        library.upsertComicCache(comic, chapters = null)
    }

    fun recordProgress(update: ProgressUpdate) = progress.record(update)

    suspend fun flushProgress(timeoutMs: Long = 5_000L): Boolean = progress.flushWithTimeout(timeoutMs)

    suspend fun flushProgressUnbounded() = progress.flush()

    suspend fun findDownloadTask(sourceId: String, mangaId: String, chapterId: String): DownloadTask? =
        downloads.getTask(sourceId, mangaId, chapterId)

    suspend fun downloadTasksForComic(sourceId: String, mangaId: String): List<DownloadTask> =
        downloads.listTasks().filter { it.sourceId == sourceId && it.comicId == mangaId }

    suspend fun allDownloadTasks(): List<DownloadTask> = downloads.listTasks()

    /** Builds a playable catalog from downloaded chapter metadata when no cache exists. */
    suspend fun downloadFallback(sourceId: String, mangaId: String): CachedComic? {
        val tasks = downloadTasksForComic(sourceId, mangaId)
        if (tasks.isEmpty()) return null
        val first = tasks.first()
        val comic = Comic(
            sourceId = sourceId,
            id = mangaId,
            title = first.comicTitle.ifBlank { "未命名作品" },
            coverUrl = first.coverUrl,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            contentRating = com.baimiao.desktop.core.model.ContentRating.SAFE,
            status = PublicationStatus.UNKNOWN,
        )
        val chapters = tasks.map { task ->
            Chapter(
                sourceId = sourceId,
                id = task.chapterId,
                mangaId = mangaId,
                title = task.chapterTitle,
                number = task.chapterNumber,
                pageCount = task.totalPages,
            )
        }.sortedWith(compareBy<Chapter>({ it.number?.toBigDecimalOrNull() ?: java.math.BigDecimal(Double.MAX_VALUE) }, { it.title }))
        return CachedComic(comic = comic, chapters = chapters, updatedAt = first.createdAt)
    }
}
