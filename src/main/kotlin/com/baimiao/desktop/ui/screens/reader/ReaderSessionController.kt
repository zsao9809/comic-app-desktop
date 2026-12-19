package com.baimiao.desktop.ui.screens.reader

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.PlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.core.reader.LoadedChapter
import com.baimiao.desktop.core.reader.horizontalPreloadUrls
import com.baimiao.desktop.core.reader.nextChapterPrefetchUrls
import com.baimiao.desktop.core.reader.trimLoadedSections
import com.baimiao.desktop.data.db.ProgressUpdate
import com.baimiao.desktop.data.settings.ReaderMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** A loaded chapter with its core [LoadedChapter] view plus per-page models (local file or remote URL). */
data class LoadedSection(
    val loaded: LoadedChapter,
    val models: Map<String, ReaderPageModel>,
) {
    fun pagesSorted(): List<ReaderPageModel> = models.values.sortedBy { it.index }
}

@Stable
class ReaderSessionController(
    private val container: AppContainer,
    val sourceId: String,
    val mangaId: String,
    private val initialChapterId: String?,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
) {
    var loading by mutableStateOf(true)
        private set
    var initialError by mutableStateOf<String?>(null)
        private set
    var comic by mutableStateOf<Comic?>(null)
        private set
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
        private set
    var offlineData by mutableStateOf(false)
        private set
    var activeChapter by mutableStateOf<Chapter?>(null)
        private set
    var pages by mutableStateOf<List<ReaderPageModel>>(emptyList())
        private set
    var currentPage by mutableIntStateOf(0)
        private set
    var currentVerticalOffset by mutableIntStateOf(0)
        private set
    var sections by mutableStateOf<List<LoadedSection>>(emptyList())
        private set
    var windowVersion by mutableIntStateOf(0)
        private set
    var chapterLoading by mutableStateOf(false)
        private set
    var chapterError by mutableStateOf<String?>(null)
        private set
    var pendingChapterRetry by mutableStateOf<Chapter?>(null)
        private set
    var nextLoading by mutableStateOf(false)
        private set
    var nextError by mutableStateOf<String?>(null)
        private set
    var previousLoading by mutableStateOf(false)
        private set
    var previousError by mutableStateOf<String?>(null)
        private set
    var pendingPreviousRetry by mutableStateOf<Chapter?>(null)
        private set
    var leaving by mutableStateOf(false)
        private set

    private var loadedOnce = false
    private var loadGeneration = 0
    private var lastProgressAt = 0L
    private var verticalPreloadBlockedFor: String? = null
    private val prefetchedVertical = mutableSetOf<String>()
    private val horizontalPrefetchCache = mutableMapOf<String, List<ReaderPageModel>>()
    private var horizontalPrefetchFor: String? = null
    private var horizontalPrefetchJob: Job? = null
    private var previousPreloadBlockedFor: String? = null
    private var previousPreloadJob: Job? = null
    private val previousPrefetchCache = mutableMapOf<String, List<ReaderPageModel>>()
    private var previousPrefetchFor: String? = null
    private var previousPrefetchJob: Job? = null

    val currentChapterIndex: Int
        get() = chapters.indexOfFirst { it.id == activeChapter?.id }
    val hasNextChapter: Boolean
        get() = currentChapterIndex in 0 until chapters.lastIndex
    val hasPreviousChapter: Boolean
        get() = currentChapterIndex > 0
    val isLastChapter: Boolean
        get() = chapters.isNotEmpty() && currentChapterIndex == chapters.lastIndex
    val isFirstChapter: Boolean
        get() = currentChapterIndex <= 0
    val isLocalChapter: Boolean
        get() = pages.isNotEmpty() && pages.all { it.isLocal }

    fun start() {
        if (loadedOnce) return
        loadedOnce = true
        loadInitial()
    }

    fun retryInitial() {
        loadInitial()
    }

    private fun currentMode(): ReaderMode = container.settingsStore.current.reader.mode
    private fun dataSaver(): Boolean = container.settingsStore.current.reader.dataSaver

    private fun makeSection(
        chapter: Chapter,
        readerPages: List<ReaderPageModel>,
    ): LoadedSection {
        val models = LinkedHashMap<String, ReaderPageModel>()
        readerPages.forEach { page ->
            models["page:${chapter.id}:${page.index}"] = ReaderPageModel(
                index = page.index,
                imageUrl = page.imageUrl,
                localFile = page.localFile,
            )
        }
        val comicPages = readerPages.map { page ->
            ComicPage(
                index = page.index,
                imageUrl = page.localFile?.toURI()?.toString() ?: page.imageUrl,
            )
        }
        val isLocal = readerPages.isNotEmpty() && readerPages.all { it.isLocal }
        return LoadedSection(
            loaded = LoadedChapter(chapter = chapter, pages = comicPages, isLocal = isLocal),
            models = models,
        )
    }

    /** Drops vertical previous-preload and paged previous-manifest state (jobs and caches). */
    private fun clearPreviousState() {
        previousPreloadJob?.cancel()
        previousPreloadJob = null
        previousLoading = false
        previousError = null
        pendingPreviousRetry = null
        previousPreloadBlockedFor = null
        previousPrefetchJob?.cancel()
        previousPrefetchJob = null
        previousPrefetchFor = null
        previousPrefetchCache.clear()
    }

    private fun loadInitial() {
        val gen = ++loadGeneration
        loading = true
        initialError = null
        chapterError = null
        nextError = null
        nextLoading = false
        chapterLoading = false
        horizontalPrefetchJob?.cancel()
        horizontalPrefetchJob = null
        horizontalPrefetchFor = null
        horizontalPrefetchCache.clear()
        clearPreviousState()
        scope.launch {
            try {
                val detail = container.catalog.detailData(sourceId, mangaId)
                if (gen != loadGeneration) return@launch
                val readable = detail.chapters.filter { it.isReadable }
                if (readable.isEmpty()) {
                    initialError = "暂无可读章节。"
                    loading = false
                    return@launch
                }
                val history = runCatching { container.library.getHistory(sourceId, mangaId) }.getOrNull()
                val target = readable.firstOrNull { it.id == initialChapterId }
                    ?: readable.firstOrNull { it.id == history?.chapterId }
                    ?: readable.first()
                val fetchedPages = container.catalog.readerPages(sourceId, mangaId, target.id, dataSaver())
                if (gen != loadGeneration) return@launch
                if (fetchedPages.isEmpty()) throw SourceException.NotFound()
                val firstPages = fetchedPages.map { ReaderPageModel(it.index, it.imageUrl, it.localFile) }
                val progressMap = runCatching { container.library.getProgress(sourceId, mangaId) }.getOrDefault(emptyMap())
                val saved = progressMap[target.id]
                    ?: runCatching { container.library.getProgressForChapter(sourceId, target.id) }.getOrNull()
                val page = (saved?.pageIndex ?: 0).coerceIn(0, firstPages.lastIndex)
                val offset = (saved?.verticalOffset ?: 0).coerceAtLeast(0)
                comic = detail.comic
                chapters = readable
                offlineData = detail.offline
                activeChapter = target
                pages = firstPages
                currentPage = page
                currentVerticalOffset = offset
                nextError = null
                pendingChapterRetry = null
                verticalPreloadBlockedFor = null
                previousPreloadBlockedFor = null
                if (currentMode() == ReaderMode.VERTICAL) {
                    sections = listOf(makeSection(target, firstPages))
                    windowVersion += 1
                } else {
                    sections = emptyList()
                }
                loading = false
                recordProgress(page, offset)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (gen == loadGeneration) {
                    initialError = SourceErrorMessages.message(error)
                    loading = false
                }
            }
        }
    }

    /** Called by the UI whenever the persisted reading mode changes. */
    fun onModeChanged() {
        if (loading || activeChapter == null || pages.isEmpty()) return
        horizontalPrefetchJob?.cancel()
        horizontalPrefetchJob = null
        horizontalPrefetchFor = null
        horizontalPrefetchCache.clear()
        clearPreviousState()
        nextError = null
        nextLoading = false
        verticalPreloadBlockedFor = null
        if (currentMode() == ReaderMode.VERTICAL) {
            val chapter = activeChapter ?: return
            // Entering vertical mode starts a clean window around the current chapter.
            sections = listOf(makeSection(chapter, pages))
            windowVersion += 1
            recordProgress()
        } else {
            currentVerticalOffset = 0
            recordProgress()
        }
    }

    fun recordCurrentProgress() {
        recordProgress(currentPage, currentVerticalOffset)
    }

    private fun recordProgress(pageIndex: Int = currentPage, offset: Int = currentVerticalOffset): ProgressUpdate? {
        val currentComic = comic ?: return null
        val chapter = activeChapter ?: return null
        val currentPages = pages
        if (currentPages.isEmpty()) return null
        val now = maxOf(System.currentTimeMillis(), lastProgressAt + 1L)
        lastProgressAt = now
        val chapterIndex = chapters.indexOfFirst { it.id == chapter.id }.coerceAtLeast(0)
        val safePage = pageIndex.coerceIn(0, currentPages.lastIndex)
        val update = ProgressUpdate(
            sourceId = currentComic.sourceId,
            mangaId = currentComic.id,
            comicTitle = currentComic.title,
            comicAuthor = currentComic.author,
            comicCoverUrl = currentComic.coverUrl,
            comicDescription = currentComic.description,
            comicStatus = currentComic.status,
            comicTags = currentComic.tags,
            chapterId = chapter.id,
            chapterTitle = chapter.title,
            chapterNumber = chapter.number,
            chapterIndex = chapterIndex,
            pageIndex = safePage,
            pageCount = currentPages.size,
            verticalOffset = if (currentMode() == ReaderMode.VERTICAL) offset.coerceAtLeast(0) else 0,
            updatedAt = now,
        )
        container.catalog.recordProgress(update)
        return update
    }

    fun leave(onBack: () -> Unit) {
        if (leaving) return
        leaving = true
        recordCurrentProgress()
        scope.launch {
            runCatching { container.catalog.flushProgress(2_500L) }
            onBack()
        }
    }

    fun openChapter(target: Chapter, explicitPage: Int? = null) {
        if (chapters.none { it.id == target.id }) return
        val gen = ++loadGeneration
        recordCurrentProgress()
        // Consume a cached manifest (next-chapter prefetch or previous-chapter prefetch) and drop
        // every other cached chapter from the old context so stale entries never leak across opens.
        val cachedPages = horizontalPrefetchCache.remove(target.id) ?: previousPrefetchCache.remove(target.id)
        horizontalPrefetchCache.clear()
        previousPrefetchCache.clear()
        chapterLoading = true
        chapterError = null
        pendingChapterRetry = null
        nextError = null
        nextLoading = false
        verticalPreloadBlockedFor = null
        horizontalPrefetchFor = null
        horizontalPrefetchJob?.cancel()
        horizontalPrefetchJob = null
        clearPreviousState()
        scope.launch {
            runCatching { container.catalog.flushProgress(2_000L) }
            if (gen != loadGeneration) return@launch
            try {
                val newPages = cachedPages
                    ?: container.catalog.readerPages(sourceId, mangaId, target.id, dataSaver())
                        .map { ReaderPageModel(it.index, it.imageUrl, it.localFile) }
                if (gen != loadGeneration) return@launch
                if (newPages.isEmpty()) throw SourceException.NotFound()
                val progressMap = runCatching { container.library.getProgress(sourceId, mangaId) }.getOrDefault(emptyMap())
                val saved = progressMap[target.id]
                    ?: runCatching { container.library.getProgressForChapter(sourceId, target.id) }.getOrNull()
                val page = (explicitPage ?: saved?.pageIndex ?: 0).coerceIn(0, newPages.lastIndex)
                val offset = if (explicitPage != null) 0 else (saved?.verticalOffset ?: 0).coerceAtLeast(0)
                activeChapter = target
                pages = newPages
                currentPage = page
                currentVerticalOffset = offset
                if (currentMode() == ReaderMode.VERTICAL) {
                    sections = listOf(makeSection(target, newPages))
                    windowVersion += 1
                }
                chapterLoading = false
                pendingChapterRetry = null
                chapterError = null
                recordProgress(page, offset)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (gen == loadGeneration) {
                    chapterLoading = false
                    chapterError = SourceErrorMessages.message(error)
                    pendingChapterRetry = target
                }
            }
        }
    }

    fun retryChapter() {
        val target = pendingChapterRetry ?: return
        openChapter(target)
    }

    fun dismissChapterError() {
        chapterError = null
        pendingChapterRetry = null
    }

    fun dismissNextError() {
        nextError = null
    }

    fun dismissPreviousError() {
        previousError = null
        pendingPreviousRetry = null
        // Closing the banner must not immediately re-trigger the same failed preload via the
        // position observer; a manual retry (or switching chapters) clears this guard.
        previousPreloadBlockedFor = previousChapter()?.id
    }

    fun retryPrevious() {
        previousError = null
        pendingPreviousRetry = null
        previousPreloadBlockedFor = null
        preloadPreviousVertical()
    }

    fun nextChapter(): Chapter? {
        val index = currentChapterIndex
        if (index < 0 || index >= chapters.lastIndex) return null
        return chapters.getOrNull(index + 1)
    }

    fun previousChapter(): Chapter? {
        val index = currentChapterIndex
        if (index <= 0) return null
        return chapters.getOrNull(index - 1)
    }

    /** Paged (and seek) direct page change within the current chapter. */
    fun setPagedPage(index: Int) {
        if (pages.isEmpty()) return
        val safe = index.coerceIn(0, pages.lastIndex)
        if (safe == currentPage) return
        currentPage = safe
        currentVerticalOffset = 0
        recordProgress(safe, 0)
    }

    fun goNextPage() {
        if (pages.isEmpty()) return
        if (currentPage < pages.lastIndex) {
            setPagedPage(currentPage + 1)
            return
        }
        val next = nextChapter()
        if (next != null) {
            openChapter(next, explicitPage = 0)
        } else {
            onMessage("已经是最后一话。")
        }
    }

    fun goPreviousPage() {
        if (pages.isEmpty()) return
        if (currentPage > 0) {
            setPagedPage(currentPage - 1)
            return
        }
        val previous = previousChapter() ?: return
        openChapter(previous)
    }

    fun goNextChapter() {
        val next = nextChapter()
        if (next == null) {
            onMessage("已经是最后一话。")
            return
        }
        openChapter(next, explicitPage = 0)
    }

    fun goPreviousChapter() {
        val previous = previousChapter()
        if (previous == null) {
            onMessage("已经是第一话。")
            return
        }
        openChapter(previous)
    }

    /** Called by the vertical list reporter with the first visible page entry and its pixel offset. */
    fun onVerticalPosition(entry: com.baimiao.desktop.core.reader.PageEntry, offset: Int) {
        val section = sections.firstOrNull { it.loaded.chapter.id == entry.chapterId } ?: return
        val targetPages = section.pagesSorted()
        if (targetPages.isEmpty()) return
        val newPage = entry.pageIndex.coerceIn(0, targetPages.lastIndex)
        val safeOffset = offset.coerceAtLeast(0)
        val chapterChanged = activeChapter?.id != entry.chapterId
        val pageChanged = chapterChanged || currentPage != newPage
        val offsetChanged = abs(safeOffset - currentVerticalOffset) >= 24
        if (chapterChanged) {
            activeChapter = section.loaded.chapter
            pages = targetPages
            previousPreloadBlockedFor = null
        }
        currentPage = newPage
        currentVerticalOffset = safeOffset
        if (chapterChanged || pageChanged || offsetChanged) {
            recordProgress(newPage, safeOffset)
        }
    }

    fun preloadNextVertical() {
        if (nextLoading || chapterLoading || loading) return
        val mode = currentMode()
        if (mode != ReaderMode.VERTICAL) return
        val anchor = activeChapter ?: return
        val next = nextChapter() ?: return
        if (sections.any { it.loaded.chapter.id == next.id }) return
        if (verticalPreloadBlockedFor == next.id) return
        nextLoading = true
        nextError = null
        scope.launch {
            try {
                val loadedPages = container.catalog.readerPages(sourceId, mangaId, next.id, dataSaver())
                    .map { ReaderPageModel(it.index, it.imageUrl, it.localFile) }
                if (loadedPages.isEmpty()) throw SourceException.NotFound()
                if (currentMode() != ReaderMode.VERTICAL) {
                    nextLoading = false
                    return@launch
                }
                if (sections.none { it.loaded.chapter.id == anchor.id }) {
                    nextLoading = false
                    return@launch
                }
                if (sections.any { it.loaded.chapter.id == next.id }) {
                    nextLoading = false
                    return@launch
                }
                val nextSection = makeSection(next, loadedPages)
                val merged = (sections + nextSection).distinctBy { it.loaded.chapter.id }
                val trimmedIds = trimLoadedSections(
                    sections = merged.map { it.loaded },
                    currentChapterId = activeChapter?.id ?: anchor.id,
                    towardEnd = true,
                ).map { it.chapter.id }
                val trimmed = trimmedIds.mapNotNull { id -> merged.firstOrNull { it.loaded.chapter.id == id } }
                sections = trimmed
                nextLoading = false
                nextError = null
                if (trimmed.none { it.loaded.chapter.id == next.id }) {
                    // The current chapter alone exceeded the page budget; do not retry in a tight loop.
                    verticalPreloadBlockedFor = next.id
                    return@launch
                }
                val prefetched = trimmed.firstOrNull { it.loaded.chapter.id == next.id }?.loaded ?: nextSection.loaded
                if (prefetchedVertical.add(next.id)) {
                    val urls = nextChapterPrefetchUrls(ReaderMode.VERTICAL, prefetched, 2)
                    urls.forEach { url -> enqueuePrefetch(url) }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                nextLoading = false
                nextError = SourceErrorMessages.message(error)
            }
        }
    }

    fun preloadPreviousVertical() {
        if (previousLoading || chapterLoading || loading) return
        if (currentMode() != ReaderMode.VERTICAL) return
        val anchor = activeChapter ?: return
        val previous = previousChapter() ?: return
        if (sections.any { it.loaded.chapter.id == previous.id }) return
        if (previousPreloadBlockedFor == previous.id) return
        previousLoading = true
        previousError = null
        pendingPreviousRetry = null
        previousPreloadJob?.cancel()
        previousPreloadJob = scope.launch {
            try {
                val loadedPages = container.catalog.readerPages(sourceId, mangaId, previous.id, dataSaver())
                    .map { ReaderPageModel(it.index, it.imageUrl, it.localFile) }
                if (loadedPages.isEmpty()) throw SourceException.NotFound()
                if (currentMode() != ReaderMode.VERTICAL) {
                    previousLoading = false
                    return@launch
                }
                val currentSections = sections
                if (activeChapter?.id != anchor.id || previousChapter()?.id != previous.id) {
                    previousLoading = false
                    return@launch
                }
                if (currentSections.none { it.loaded.chapter.id == anchor.id }) {
                    previousLoading = false
                    return@launch
                }
                if (currentSections.any { it.loaded.chapter.id == previous.id }) {
                    previousLoading = false
                    return@launch
                }
                val previousSection = makeSection(previous, loadedPages)
                // Merge in ascending chapter order and trim toward the start so the current
                // chapter and its preceding window are kept. The LazyColumn keeps its scroll
                // position because every entry key is stable and windowVersion is NOT bumped:
                // items are simply inserted before the current page.
                val merged = (listOf(previousSection) + currentSections)
                    .distinctBy { it.loaded.chapter.id }
                    .sortedBy { section ->
                        val order = chapters.indexOfFirst { it.id == section.loaded.chapter.id }
                        if (order < 0) Int.MAX_VALUE else order
                    }
                val keptIds = trimLoadedSections(
                    sections = merged.map { it.loaded },
                    currentChapterId = activeChapter?.id ?: anchor.id,
                    towardEnd = false,
                ).map { it.chapter.id }
                val trimmed = keptIds.mapNotNull { id -> merged.firstOrNull { it.loaded.chapter.id == id } }
                sections = trimmed
                previousLoading = false
                previousError = null
                pendingPreviousRetry = null
                if (trimmed.none { it.loaded.chapter.id == previous.id }) {
                    // The current chapter window exceeded the section/page budget; block a tight retry loop.
                    previousPreloadBlockedFor = previous.id
                } else {
                    previousPreloadBlockedFor = null
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                previousLoading = false
                previousError = SourceErrorMessages.message(error)
                pendingPreviousRetry = previous
            }
        }
    }

    fun prefetchNextHorizontal() {
        val mode = currentMode()
        if (mode != ReaderMode.PAGED) return
        val currentPages = pages
        if (currentPages.isEmpty()) return
        val preload = container.settingsStore.current.reader.preloadPages.coerceIn(0, 4)
        if (!shouldPreloadHorizontalNext(currentPage, currentPages.lastIndex, preload, mode)) return
        val next = nextChapter() ?: return
        if (horizontalPrefetchCache.containsKey(next.id) || horizontalPrefetchFor == next.id) return
        horizontalPrefetchFor = next.id
        horizontalPrefetchJob?.cancel()
        horizontalPrefetchJob = scope.launch {
            try {
                val loadedPages = container.catalog.readerPages(sourceId, mangaId, next.id, dataSaver())
                    .map { ReaderPageModel(it.index, it.imageUrl, it.localFile) }
                if (loadedPages.isNotEmpty()) {
                    horizontalPrefetchCache[next.id] = loadedPages
                    val loaded = makeSection(next, loadedPages).loaded
                    horizontalPreloadUrls(loaded, preload).forEach { url -> enqueuePrefetch(url) }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Prefetch failure is non-fatal; opening the chapter retries normally.
            } finally {
                if (horizontalPrefetchFor == next.id) horizontalPrefetchFor = null
            }
        }
    }

    fun prefetchPreviousHorizontal() {
        val mode = currentMode()
        if (mode != ReaderMode.PAGED) return
        val preload = container.settingsStore.current.reader.preloadPages.coerceIn(0, 4)
        if (!shouldPreloadHorizontalPrevious(currentPage, preload, mode)) return
        val previous = previousChapter() ?: return
        if (sections.any { it.loaded.chapter.id == previous.id }) return
        if (previousPrefetchCache.containsKey(previous.id) || previousPrefetchFor == previous.id) return
        val anchorId = activeChapter?.id
        previousPrefetchFor = previous.id
        previousPrefetchJob?.cancel()
        previousPrefetchJob = scope.launch {
            try {
                val loadedPages = container.catalog.readerPages(sourceId, mangaId, previous.id, dataSaver())
                    .map { ReaderPageModel(it.index, it.imageUrl, it.localFile) }
                if (loadedPages.isNotEmpty() && currentMode() == ReaderMode.PAGED && activeChapter?.id == anchorId) {
                    previousPrefetchCache[previous.id] = loadedPages
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Silent: prefetching the previous manifest is best-effort and never blocks reading.
            } finally {
                if (previousPrefetchFor == previous.id) previousPrefetchFor = null
            }
        }
    }

    private fun enqueuePrefetch(url: String) {
        val request = ImageRequest.Builder(PlatformContext.INSTANCE)
            .data(url)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
        container.imageLoader.enqueue(request)
    }
}

/** Display model for one reader page: local file (offline) or remote URL, plus its index. */
data class ReaderPageModel(
    val index: Int,
    val imageUrl: String,
    val localFile: java.io.File? = null,
) {
    val model: Any get() = localFile ?: imageUrl
    val isLocal: Boolean get() = localFile != null
}
