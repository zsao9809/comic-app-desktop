package com.baimiao.desktop.core.model

import kotlinx.serialization.Serializable

/** Official desktop sources. Experimental Android sources are deliberately not part of this build. */
enum class SourceId(val wire: String, val displayName: String) {
    DONGMAN("dongman", "咚漫"),
    MANGADEX("mangadex", "MangaDex");

    companion object {
        fun fromWire(value: String): SourceId? = entries.firstOrNull { it.wire == value }
        val official: List<SourceId> = listOf(DONGMAN, MANGADEX)
        const val DEFAULT_WIRE = "dongman"
    }
}

@Serializable
data class MangaKey(val sourceId: String, val mangaId: String) {
    val value: String get() = "$sourceId:$mangaId"
}

@Serializable
enum class PublicationStatus(val wireValue: String, val label: String) {
    ONGOING("ongoing", "连载中"),
    COMPLETED("completed", "已完结"),
    HIATUS("hiatus", "休刊"),
    CANCELLED("cancelled", "已取消"),
    UNKNOWN("unknown", "状态未知");

    companion object {
        fun fromWire(value: String?): PublicationStatus =
            entries.firstOrNull { it.wireValue == value } ?: UNKNOWN

        val filterable: List<PublicationStatus> = listOf(ONGOING, COMPLETED, HIATUS, CANCELLED)
    }
}

@Serializable
enum class ContentRating(val wireValue: String) {
    SAFE("safe"),
    SUGGESTIVE("suggestive"),
    EROTICA("erotica"),
    PORNOGRAPHIC("pornographic");

    companion object {
        fun fromWire(value: String?): ContentRating =
            entries.firstOrNull { it.wireValue == value } ?: SAFE
    }
}

@Serializable
data class Comic(
    val sourceId: String,
    val id: String,
    val title: String,
    val altTitle: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: PublicationStatus = PublicationStatus.UNKNOWN,
    val contentRating: ContentRating = ContentRating.SAFE,
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val originalLanguage: String? = null,
    val availableLanguages: List<String> = emptyList(),
    val latestChapter: String? = null,
    val followedCount: Int? = null,
    val updatedAt: Long? = null,
) {
    val key: MangaKey get() = MangaKey(sourceId, id)
    val creatorLine: String? get() = author?.takeIf { it.isNotBlank() } ?: artist?.takeIf { it.isNotBlank() }
}

@Serializable
data class Chapter(
    val sourceId: String,
    val id: String,
    val mangaId: String,
    val title: String,
    val number: String? = null,
    val volume: String? = null,
    val language: String = "zh",
    val pageCount: Int = 0,
    val publishedAt: Long? = null,
    val scanlationGroup: String? = null,
    val externalUrl: String? = null,
) {
    /** External-only chapters are not readable in-app. Some sources (Dongman) only learn the real page count when opening. */
    val isReadable: Boolean get() = externalUrl.isNullOrBlank()

    val displayTitle: String
        get() {
            val chapterNumber = number?.trim()?.takeIf { it.isNotEmpty() }
                ?: return title.ifBlank { "无标题章节" }
            val label = "第 $chapterNumber 话"
            val clean = title.trim()
            if (clean.isEmpty()) return label
            val compact = clean.replace(" ", "")
            val alreadyNumbered = compact.contains("第${chapterNumber}话") ||
                compact.contains("第${chapterNumber}話") ||
                CHAPTER_MARKER.containsMatchIn(compact)
            return if (alreadyNumbered) clean else "$label · $clean"
        }

    companion object {
        private val CHAPTER_MARKER = Regex("^第[0-9一二三四五六七八九十百千零〇两.]+[话話回]")
    }
}

@Serializable
data class ComicPage(
    val index: Int,
    val imageUrl: String,
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class ComicListPage(
    val items: List<Comic>,
    val hasMore: Boolean,
    val total: Int? = null,
    val nextOffset: Int? = null,
)

@Serializable
data class ChapterListPage(
    val items: List<Chapter>,
    val hasMore: Boolean,
    val total: Int? = null,
    val nextOffset: Int? = null,
)

@Serializable
data class SourceTag(val id: String, val name: String, val group: String)

@Serializable
enum class MangaSort(val label: String) {
    POPULAR("人气"),
    LATEST("最近更新"),
    RELEVANCE("相关度"),
    TITLE("标题"),
    YEAR("年份"),
}

@Serializable
enum class ExploreSection(val label: String) {
    POPULAR("热门"),
    LATEST("最新"),
}

@Serializable
data class SearchFilters(
    val query: String = "",
    val tagIds: Set<String> = emptySet(),
    val statuses: Set<PublicationStatus> = emptySet(),
    val sort: MangaSort = MangaSort.RELEVANCE,
) {
    val hasActiveFilters: Boolean get() = tagIds.isNotEmpty() || statuses.isNotEmpty()
}

data class SourceCapabilities(
    val supportsLatest: Boolean = true,
    val supportsSort: Boolean = true,
    val supportedSorts: List<MangaSort> = MangaSort.entries,
    val supportsStatusFilter: Boolean = true,
    val supportsStatusWithQuery: Boolean = true,
    val supportsTagFilter: Boolean = true,
    val supportsTagWithQuery: Boolean = true,
    val supportsMultiTagFilter: Boolean = false,
    val supportsDataSaver: Boolean = false,
    val supportsAuthorSearch: Boolean = true,
    val supportsTagSearch: Boolean = true,
    val supportsDownload: Boolean = true,
    val defaultSort: MangaSort = MangaSort.POPULAR,
    val searchHint: String = "搜索作品、作者",
    val sourceNote: String = "",
)

/** Content source boundary. Release builds only register Dongman and MangaDex; preview sources are loaded via SPI in preview builds. */
interface ComicSource {
    val id: String
    val name: String
    val description: String
    val websiteUrl: String
    val capabilities: SourceCapabilities

    val isOfficial: Boolean get() = id == SOURCE_ID_DONGMAN || id == SOURCE_ID_MANGADEX
    val isPreviewOnly: Boolean get() = !isOfficial
    val isAdultContent: Boolean get() = false
    val supportsNetworkReset: Boolean get() = false

    /**
     * Short noun for what [resetNetworkState] clears, used in source-info labels and reset
     * messages. Defaults to "线路" (API/web endpoint candidates and health); JMComic overrides this
     * with "图床" because its reset only covers image hosts.
     */
    val networkResetLabel: String get() = "线路"

    val requiresAgeConfirmation: Boolean get() = isAdultContent

    suspend fun popular(limit: Int, offset: Int): ComicListPage
    suspend fun latest(limit: Int, offset: Int): ComicListPage
    suspend fun search(filters: SearchFilters, limit: Int, offset: Int): ComicListPage
    suspend fun detail(mangaId: String): Comic
    suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage
    suspend fun pages(chapterId: String, dataSaver: Boolean = false): List<ComicPage>
    suspend fun tags(): List<SourceTag> = emptyList()

    fun sortFor(query: String, sort: MangaSort): MangaSort = when {
        sort == MangaSort.RELEVANCE && query.isBlank() -> MangaSort.POPULAR
        else -> sort
    }

    /** Pure metadata used by the source speed-test screen; never performs network I/O itself. */
    fun diagnosticEndpoints(): List<SourceEndpointProbe> = emptyList()

    /** Resets image-host/domain health caches for preview sources that manage mirrors. */
    fun resetNetworkState(): Boolean = false

    fun clearTransientCache() {}

    companion object {
        const val SOURCE_ID_DONGMAN = "dongman"
        const val SOURCE_ID_MANGADEX = "mangadex"
        const val SOURCE_ID_MANHUASHE = "manhuashe"
        const val SOURCE_ID_ZAI_MANHUA = "zaimanhua"
        const val SOURCE_ID_COPYMANGA = "copymanga"
        const val SOURCE_ID_JMCOMIC = "jmcomic"
        const val SOURCE_ID_DEMO = "demo"
    }
}
