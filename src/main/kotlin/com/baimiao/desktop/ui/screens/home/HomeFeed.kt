package com.baimiao.desktop.ui.screens.home

import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.data.db.BookshelfItem
import com.baimiao.desktop.data.db.ReadingHistorySummary

internal const val HOME_PAGE_LIMIT = 20
internal const val HOME_LATEST_LIMIT = 12
internal const val HOME_POPULAR_LIMIT = 12
internal const val DEMO_SOURCE_ID = "demo"

internal data class HomeCatalog(
    val featured: Comic?,
    val latestItems: List<Comic>,
    val popularItems: List<Comic>,
) {
    val isEmpty: Boolean get() = featured == null && latestItems.isEmpty() && popularItems.isEmpty()
}

/** 书架中检测到更新的作品；[history] 为最近一次阅读摘要，没有历史时为 null。 */
internal data class BookshelfUpdate(
    val comic: Comic,
    val history: ReadingHistorySummary?,
) {
    val progress: Float
        get() = if (history != null) homeProgressFraction(history.pageIndex, history.pageCount) else 0f
}

/** 阅读进度比例：与手机端一致，按当前所在页 (pageIndex + 1) / pageCount 计算并夹在 0..1。 */
internal fun homeProgressFraction(pageIndex: Int, pageCount: Int): Float {
    if (pageCount <= 0) return 0f
    return ((pageIndex.coerceAtLeast(0) + 1).toFloat() / pageCount.toFloat()).coerceIn(0f, 1f)
}

/** 去掉全部空白后再比较章节标题，避免“第 12 话 / 第12话”这类排版差异被当成更新。 */
internal fun compactChapterTitle(text: String?): String = text.orEmpty().filterNot { it.isWhitespace() }

/**
 * 候选 = latest + popular 按 sourceId:id 去重，第一个为 featured；
 * latestItems = latest 去重后剔除 featured 取前 12；
 * popularItems = popular 去重后剔除 featured 取前 12。
 */
internal fun buildHomeCatalog(latest: List<Comic>, popular: List<Comic>): HomeCatalog {
    val latestUnique = latest.distinctBy { it.key }
    val popularUnique = popular.distinctBy { it.key }
    val featured = (latestUnique + popularUnique).distinctBy { it.key }.firstOrNull()
    val latestItems = latestUnique.filterNot { it.key == featured?.key }.take(HOME_LATEST_LIMIT)
    val popularItems = popularUnique.filterNot { it.key == featured?.key }.take(HOME_POPULAR_LIMIT)
    return HomeCatalog(
        featured = featured,
        latestItems = latestItems,
        popularItems = popularItems,
    )
}

/**
 * 书架更新：只保留 latestChapter 非空、且与最近阅读章节标题（去空白后）不同的作品；
 * 没有阅读历史（history == null）的作品视为有更新。
 */
internal fun buildBookshelfUpdates(items: List<BookshelfItem>): List<BookshelfUpdate> = items.mapNotNull { item ->
    val latest = item.comic.latestChapter?.trim().orEmpty()
    if (latest.isEmpty()) return@mapNotNull null
    val history = item.history
    if (history != null && compactChapterTitle(latest) == compactChapterTitle(history.chapterTitle)) {
        return@mapNotNull null
    }
    BookshelfUpdate(comic = item.comic, history = history)
}
