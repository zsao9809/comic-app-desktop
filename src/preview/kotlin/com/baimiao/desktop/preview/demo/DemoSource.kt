package com.baimiao.desktop.preview.demo

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ChapterListPage
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicListPage
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.Paging
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceEndpointProbe
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.core.model.SourceTag
import java.math.BigDecimal

/**
 * Offline, original demo catalog used only in preview builds for UI testing and offline
 * evaluation. Ported from Android `DemoSource.kt`: 8 fictional titles, 92 chapters, 4 pages per
 * chapter, 7 filter tags. All covers/pages use `demoimg://` URLs served from bundled classpath
 * assets, so it never performs network I/O.
 *
 * Downloading is deliberately unsupported (`capabilities.supportsDownload = false`) because the
 * custom URL schemes cannot be fetched by the OkHttp page downloader.
 */
class DemoSource(private val clock: () -> Long = System::currentTimeMillis) : ComicSource {
    private val now: Long = clock()

    override val id: String = SOURCE_ID
    override val name: String = "演示书库"
    override val description: String = "内置原创示例 · 离线体验与界面测试 · 仅预览版"
    override val websiteUrl: String = ""
    override val isOfficial: Boolean = false
    override val isAdultContent: Boolean = false

    override val capabilities: SourceCapabilities = SourceCapabilities(
        supportsLatest = true,
        supportsSort = true,
        supportedSorts = MangaSort.entries,
        supportsStatusFilter = true,
        supportsStatusWithQuery = true,
        supportsTagFilter = true,
        supportsTagWithQuery = true,
        supportsMultiTagFilter = false,
        supportsDataSaver = false,
        supportsAuthorSearch = true,
        supportsTagSearch = true,
        supportsDownload = false,
        defaultSort = MangaSort.RELEVANCE,
        searchHint = "搜索演示作品、作者或标签",
        sourceNote = "全部作品均为原创虚构示例，仅用于离线体验与界面测试，仅预览版提供；不支持离线下载。",
    )

    private val demoTags: List<SourceTag> = listOf(
        SourceTag("fantasy", "奇幻", "题材"),
        SourceTag("mystery", "悬疑", "题材"),
        SourceTag("romance", "恋爱", "题材"),
        SourceTag("slice", "日常", "题材"),
        SourceTag("drama", "剧情", "题材"),
        SourceTag("healing", "治愈", "主题"),
        SourceTag("youth", "青春", "主题"),
    )

    private val tagNameById: Map<String, String> = demoTags.associate { it.id to it.name }

    private val demoManga: List<Comic> = listOf(
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-yamatsuki",
            title = "月落青崖",
            altTitle = "Moon Over the Green Cliff",
            description = "山中无甲子，寒尽不知年。\n\n一个替人抄书的年轻人，在月色最好的那晚走进山里。他听见山在呼吸，也听见一个被自己遗忘的名字。\n\n原创虚构示例。",
            coverUrl = DemoImageUrl.cover("demo_cover_1.webp"),
            author = "砚舟",
            artist = "砚舟",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            tags = listOf("奇幻", "水墨", "文学"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 12 话",
            updatedAt = now - 2 * HOUR,
        ),
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-night-flight",
            title = "夜航",
            altTitle = "Night Passage",
            description = "一艘只在无月之夜出现的船，载着没能说完告别的人。\n\n原创示例作品。",
            coverUrl = DemoImageUrl.cover("demo_cover_2.webp"),
            author = "迟野",
            artist = "迟野",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            tags = listOf("悬疑", "奇幻", "海上"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 8 话",
            updatedAt = now - 6 * HOUR,
        ),
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-silent-rain",
            title = "无声雨",
            altTitle = "The Quiet Rain",
            description = "城市下了整整一个月的雨，只有她听得见雨停之后的声音。\n\n原创示例作品。",
            coverUrl = DemoImageUrl.cover("demo_cover_3.webp"),
            author = "林雾",
            artist = "林雾",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            tags = listOf("日常", "治愈", "都市"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 16 话",
            updatedAt = now - 1 * DAY,
        ),
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-paper-city",
            title = "纸上城",
            description = "一座用纸搭起来的城市，正在等待最后一位绘图师。\n\n原创示例作品。",
            coverUrl = DemoImageUrl.cover("demo_cover_4.webp"),
            author = "安屿",
            artist = "安屿",
            status = PublicationStatus.COMPLETED,
            contentRating = ContentRating.SAFE,
            tags = listOf("科幻", "建筑", "思辨"),
            year = 2025,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 10 话",
            updatedAt = now - 2 * DAY,
        ),
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-white-bird",
            title = "白鸟",
            description = "外婆说，人走后会变成一只白鸟。她在海边等了三个夏天。\n\n原创示例作品。",
            coverUrl = DemoImageUrl.cover("demo_cover_5.webp"),
            author = "鹿川",
            artist = "鹿川",
            status = PublicationStatus.COMPLETED,
            contentRating = ContentRating.SAFE,
            tags = listOf("治愈", "家庭", "短篇"),
            year = 2025,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 6 话",
            updatedAt = now - 4 * DAY,
        ),
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-lychee-lane",
            title = "荔枝巷",
            description = "夏天、旧巷、冰镇荔枝，还有一场迟到了十年的告白。\n\n原创示例作品。",
            coverUrl = DemoImageUrl.cover("demo_cover_6.webp"),
            author = "苏木",
            artist = "苏木",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            tags = listOf("恋爱", "青春", "美食"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 24 话",
            updatedAt = now - 8 * HOUR,
        ),
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-before-wind-stops",
            title = "风停之前",
            description = "小城的风穿过旧电线、天台和没有寄出的信。\n\n原创示例作品。",
            coverUrl = DemoImageUrl.cover("demo_cover_7.webp"),
            author = "顾南",
            artist = "顾南",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            tags = listOf("青春", "校园", "成长"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 9 话",
            updatedAt = now - 3 * DAY,
        ),
        Comic(
            sourceId = SOURCE_ID,
            id = "demo-deep-sea-letter",
            title = "深海来信",
            description = "每隔七年，海底会寄来一封没有署名的信。\n\n原创示例作品。",
            coverUrl = DemoImageUrl.cover("demo_cover_8.webp"),
            author = "谢知遥",
            artist = "谢知遥",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            tags = listOf("奇幻", "悬疑", "海洋"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 7 话",
            updatedAt = now - 5 * DAY,
        ),
    )

    private val chapterCounts: Map<String, Int> = linkedMapOf(
        "demo-yamatsuki" to 12,
        "demo-night-flight" to 8,
        "demo-silent-rain" to 16,
        "demo-paper-city" to 10,
        "demo-white-bird" to 6,
        "demo-lychee-lane" to 24,
        "demo-before-wind-stops" to 9,
        "demo-deep-sea-letter" to 7,
    )

    private val chaptersByManga: Map<String, List<Chapter>> = demoManga.associate { manga ->
        val count = chapterCounts[manga.id] ?: 1
        val baseTime = manga.updatedAt ?: now
        manga.id to (1..count).map { number ->
            Chapter(
                sourceId = SOURCE_ID,
                id = "${manga.id}-chapter-$number",
                mangaId = manga.id,
                title = "第 $number 话",
                number = number.toString(),
                language = "zh",
                pageCount = PAGE_COUNT,
                publishedAt = baseTime - (count - number) * DAY,
                scanlationGroup = "白描示例组",
            )
        }.sortedByDescending { BigDecimal(it.number ?: "0") }
    }

    override suspend fun popular(limit: Int, offset: Int): ComicListPage =
        page(demoManga, limit, offset)

    override suspend fun latest(limit: Int, offset: Int): ComicListPage =
        page(demoManga.sortedByDescending { it.updatedAt }, limit, offset)

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): ComicListPage {
        val query = filters.query.trim()
        val selectedTagNames = tagNamesForIds(filters.tagIds)
        val results = demoManga.filter { manga ->
            val matchesQuery = query.isEmpty() ||
                manga.title.contains(query, ignoreCase = true) ||
                manga.altTitle?.contains(query, ignoreCase = true) == true ||
                manga.author?.contains(query, ignoreCase = true) == true ||
                manga.artist?.contains(query, ignoreCase = true) == true ||
                manga.tags.any { it.contains(query, ignoreCase = true) }
            val matchesStatus = filters.statuses.isEmpty() || manga.status in filters.statuses
            val matchesTags = selectedTagNames.isEmpty() ||
                manga.tags.any { tag -> selectedTagNames.contains(tag) }
            matchesQuery && matchesStatus && matchesTags
        }.let { list ->
            when (filters.sort) {
                MangaSort.LATEST -> list.sortedByDescending { it.updatedAt }
                MangaSort.POPULAR, MangaSort.RELEVANCE -> list
                MangaSort.TITLE -> list.sortedBy { it.title }
                MangaSort.YEAR -> list.sortedByDescending { it.year }
            }
        }
        return page(results, limit, offset)
    }

    override suspend fun detail(mangaId: String): Comic =
        demoManga.firstOrNull { it.id == mangaId } ?: throw SourceException.NotFound()

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage {
        detail(mangaId)
        val all = chaptersByManga[mangaId].orEmpty()
        val slice = Paging.slice(all, offset, limit)
        return ChapterListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> =
        (1..PAGE_COUNT).map { index ->
            ComicPage(
                index = index - 1,
                imageUrl = DemoImageUrl.page("demo_page_$index.webp"),
                width = 900,
                height = 1320,
            )
        }

    override suspend fun tags(): List<SourceTag> = demoTags

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> = emptyList()

    override fun clearTransientCache() = Unit

    private fun tagNamesForIds(ids: Set<String>): Set<String> =
        ids.mapNotNull { tagNameById[it] }.toSet()

    private fun page(items: List<Comic>, limit: Int, offset: Int): ComicListPage {
        val slice = Paging.slice(items, offset, limit)
        return ComicListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    companion object {
        const val SOURCE_ID: String = "demo"
        const val PAGE_COUNT: Int = 4
        private const val HOUR: Long = 60L * 60L * 1_000L
        private const val DAY: Long = 24L * HOUR
    }
}
