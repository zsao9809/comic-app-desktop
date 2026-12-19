package com.baimiao.desktop.ui.screens.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicListPage
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.db.BookshelfFilter
import com.baimiao.desktop.data.db.BookshelfItem
import com.baimiao.desktop.data.db.BookshelfSort
import com.baimiao.desktop.data.db.HistoryItem
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BrandMark
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.ErrorState
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.components.SectionTitle
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HeroIndigo = Color(0xFF263A57)
private val HeroCream = Color(0xFFF6F2E8)

private object HomeStrings {
    const val PAGE_TITLE = "首页"
    const val SUBTITLE_SUFFIX = "今天读点什么"
    const val SEARCH = "搜索漫画"
    const val REFRESH = "刷新首页"
    const val REFRESHING = "刷新中…"
    const val RETRY = "重试"
    const val UNKNOWN_SOURCE = "未知来源"
    const val PREVIEW_SOURCE_TAG = "预览源"
    const val PREVIEW_EDITION_TAG = "预览版"
    const val CONTINUE_KICKER = "继续阅读"
    const val TODAY_PICK_KICKER = "最近上架"
    const val VIEW_COMIC = "查看作品"
    const val ERROR_TITLE = "没能翻开首页"
    const val EMPTY_TITLE = "今天还没有更新"
    const val EMPTY_MESSAGE = "内容源暂时没有新的中文作品。稍后再来，或去发现页换一组筛选条件。"
    const val GO_DISCOVER = "去发现"
    const val UPDATES_TITLE = "书架更新"
    const val UPDATES_ACTION = "全部"
    const val SECTION_LATEST = "最近更新"
    const val SECTION_LATEST_DEMO = "今夜上新"
    const val SECTION_POPULAR = "热门作品"
    const val SECTION_POPULAR_DEMO = "值得再读"
    const val SOURCE_UNAVAILABLE = "当前内容源不可用，请到设置里重新选择内容源。"
    const val SKELETON_DESCRIPTION = "正在加载首页内容"
    const val UNTITLED_COMIC = "未命名作品"
    const val UNTITLED_CHAPTER = "无标题章节"

    fun dateSubtitle(date: String) = "$date · $SUBTITLE_SUFFIX"
    fun sourceTag(name: String) = "来源 · $name"
    fun updatedTo(latest: String) = "更新至$latest"
    fun continueAction(title: String) = "继续阅读《$title》"
    fun openComicAction(title: String) = "查看《$title》详情"
    fun cardDescription(title: String, meta: String) = "《$title》，$meta"
    fun pickDescription(title: String, meta: String) = "最近上架《$title》，$meta，查看作品"

    fun continueDescription(title: String, chapter: String, page: String?): String =
        if (page != null) "继续阅读《$title》，$chapter，$page" else "继续阅读《$title》，$chapter"

    fun updateDescription(title: String, subtitle: String, hasHistory: Boolean): String =
        if (hasHistory) "《$title》，$subtitle，点击继续阅读" else "《$title》，$subtitle，点击查看详情"
}

/** 首页某一轮加载的四个并发结果；[Result] 已独立捕获异常（取消异常除外）。 */
private data class HomeLoadOutcome(
    val history: Result<List<HistoryItem>>,
    val bookshelf: Result<List<BookshelfItem>>,
    val latest: Result<ComicListPage>,
    val popular: Result<ComicListPage>,
)

private data class HomeUiState(
    val continueReading: HistoryItem? = null,
    val updates: List<BookshelfUpdate> = emptyList(),
    val featured: Comic? = null,
    val latestItems: List<Comic> = emptyList(),
    val popularItems: List<Comic> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
) {
    val catalog: HomeCatalog get() = HomeCatalog(featured, latestItems, popularItems)
    val hasCatalog: Boolean get() = !catalog.isEmpty
    val hasContent: Boolean get() = hasCatalog || continueReading != null || updates.isNotEmpty()
}

private suspend fun <T> loadAttempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (c: CancellationException) {
    throw c
} catch (t: Throwable) {
    Result.failure(t)
}

/**
 * 合并一轮加载结果：
 * - 目录请求（latest/popular）任一成功即替换目录，两个都失败时保留旧目录并记录错误；
 * - 任一目录请求失败都会生成错误文案（有旧内容时由顶部 InlineNotice 呈现）；
 * - 本地历史/书架读取独立更新，失败时保留旧值并生成磁盘错误文案。
 */
private fun applyHomeOutcome(current: HomeUiState, outcome: HomeLoadOutcome): HomeUiState {
    val latestPage = outcome.latest.getOrNull()
    val popularPage = outcome.popular.getOrNull()
    val catalogSucceeded = latestPage != null || popularPage != null
    val catalogError = (outcome.latest.exceptionOrNull() ?: outcome.popular.exceptionOrNull())
        ?.let { SourceErrorMessages.message(it) }
    val localFailure = outcome.history.exceptionOrNull() ?: outcome.bookshelf.exceptionOrNull()
    val localError = localFailure?.let { SourceErrorMessages.diskMessage(it) }

    val catalog = if (catalogSucceeded) {
        buildHomeCatalog(
            latest = latestPage?.items.orEmpty(),
            popular = popularPage?.items.orEmpty(),
        )
    } else {
        current.catalog
    }
    val continueReading = if (outcome.history.isSuccess) {
        outcome.history.getOrNull()?.firstOrNull()
    } else {
        current.continueReading
    }
    val updates = if (outcome.bookshelf.isSuccess) {
        buildBookshelfUpdates(outcome.bookshelf.getOrDefault(emptyList()))
    } else {
        current.updates
    }
    return current.copy(
        continueReading = continueReading,
        updates = updates,
        featured = catalog.featured,
        latestItems = catalog.latestItems,
        popularItems = catalog.popularItems,
        loading = false,
        refreshing = false,
        error = catalogError ?: localError,
    )
}

/**
 * 首页：继续阅读/最近上架 Hero、书架更新、最近更新（或今夜上新）三列网格与热门作品（或值得再读）横栏。
 *
 * - 以 settings.defaultSource 为来源；切换来源时清空旧目录并显示骨架；
 * - 刷新时先清来源瞬时缓存、保留旧内容，成功后整体替换，失败保留旧内容并在顶部给出重试；
 * - 首屏无内容失败显示整页 ErrorState；目录为空显示 EmptyState；
 * - 每次进入组合（含从阅读器返回）都会重新读取历史、书架与目录。
 */
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenComic: (Comic) -> Unit,
    onOpenReader: (sourceId: String, mangaId: String, chapterId: String) -> Unit,
    onOpenSearch: () -> Unit,
    onGoDiscover: () -> Unit,
    onGoBookshelf: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val settings by container.settingsStore.state.collectAsState()
    val sourceId = settings.defaultSource
    val source = container.sources.get(sourceId)
    val sourceName = source?.name ?: HomeStrings.UNKNOWN_SOURCE
    val sourceMark = when {
        source?.isPreviewOnly == true -> HomeStrings.PREVIEW_SOURCE_TAG
        AppInfo.isPreview -> HomeStrings.PREVIEW_EDITION_TAG
        else -> null
    }

    var state by remember { mutableStateOf(HomeUiState()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var loadedSourceId by remember { mutableStateOf<String?>(null) }
    var requestGeneration by remember { mutableIntStateOf(0) }
    // 切源时重新创建列表状态回到顶部；同一来源刷新时保留滚动位置。
    val listState = remember(sourceId) { LazyListState(0, 0) }

    LaunchedEffect(sourceId, refreshTick) {
        requestGeneration += 1
        val generation = requestGeneration
        val isInitial = loadedSourceId == null
        val isSwitch = loadedSourceId != null && loadedSourceId != sourceId
        if (isInitial || isSwitch) {
            state = HomeUiState(loading = true, refreshing = false, error = null)
        } else {
            val current = state
            // 刷新：有内容就保留并标记 refreshing；无内容（首屏失败后的重试）回到骨架。
            state = current.copy(
                loading = !current.hasContent,
                refreshing = current.hasContent,
                error = null,
            )
        }
        loadedSourceId = sourceId
        if (!isInitial) {
            // 清空来源的瞬时缓存，确保刷新/切源拿到新内容；失败不影响请求。
            runCatching { container.sources.clearCaches() }
        }

        val activeSource = try {
            container.sources.require(sourceId)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (generation != requestGeneration) return@LaunchedEffect
            val message = if (e is IllegalArgumentException) {
                HomeStrings.SOURCE_UNAVAILABLE
            } else {
                SourceErrorMessages.message(e)
            }
            state = state.copy(loading = false, refreshing = false, error = message)
            return@LaunchedEffect
        }

        val outcome = coroutineScope {
            val historyDeferred = async { loadAttempt { container.library.listHistory() } }
            val bookshelfDeferred = async {
                loadAttempt { container.library.listBookshelf(BookshelfSort.RECENT_READ, BookshelfFilter.ALL) }
            }
            val latestDeferred = async {
                loadAttempt { activeSource.latest(limit = HOME_PAGE_LIMIT, offset = 0) }
            }
            val popularDeferred = async {
                loadAttempt { activeSource.popular(limit = HOME_PAGE_LIMIT, offset = 0) }
            }
            HomeLoadOutcome(
                history = historyDeferred.await(),
                bookshelf = bookshelfDeferred.await(),
                latest = latestDeferred.await(),
                popular = popularDeferred.await(),
            )
        }
        if (generation != requestGeneration) return@LaunchedEffect
        state = applyHomeOutcome(state, outcome)
    }

    val requestRefresh = {
        if (!state.loading && !state.refreshing) {
            refreshTick += 1
        }
    }

    CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
        Box(modifier.fillMaxSize().background(colors.paper)) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 1160.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(),
            ) {
                HomeHeader(
                    sourceName = sourceName,
                    sourceMark = sourceMark,
                    refreshing = state.refreshing,
                    refreshEnabled = !state.loading && !state.refreshing,
                    onSearch = onOpenSearch,
                    onRefresh = requestRefresh,
                )
                Hairline()

                val current = state
                when {
                    current.loading && !current.hasContent -> {
                        HomeSkeleton(Modifier.weight(1f).fillMaxWidth())
                    }
                    current.error != null && !current.hasContent -> {
                        FullPageMessage(Modifier.weight(1f).fillMaxWidth()) {
                            ErrorState(
                                title = HomeStrings.ERROR_TITLE,
                                message = current.error.orEmpty(),
                                onRetry = requestRefresh,
                            )
                        }
                    }
                    !current.hasContent -> {
                        FullPageMessage(Modifier.weight(1f).fillMaxWidth()) {
                            EmptyState(
                                title = HomeStrings.EMPTY_TITLE,
                                message = HomeStrings.EMPTY_MESSAGE,
                                actionText = HomeStrings.GO_DISCOVER,
                                onAction = onGoDiscover,
                            )
                        }
                    }
                    else -> {
                        HomeFeedList(
                            state = current,
                            sourceId = sourceId,
                            sourceName = sourceName,
                            listState = listState,
                            onOpenComic = onOpenComic,
                            onOpenReader = onOpenReader,
                            onGoBookshelf = onGoBookshelf,
                            onGoDiscover = onGoDiscover,
                            onRetry = requestRefresh,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(
    sourceName: String,
    sourceMark: String?,
    refreshing: Boolean,
    refreshEnabled: Boolean,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val today = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("M 月 d 日", Locale.CHINA)) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp)
            .padding(top = 18.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(compact = true)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.width(0.6.dp).height(14.dp).background(colors.rule))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = HomeStrings.PAGE_TITLE,
                    style = BaimiaoType.titleLarge,
                    color = colors.ink,
                    maxLines = 1,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = HomeStrings.dateSubtitle(today),
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                HomeTag(
                    text = HomeStrings.sourceTag(sourceName),
                    background = colors.indigoSoft,
                    foreground = colors.indigo,
                )
                if (sourceMark != null) {
                    Spacer(Modifier.width(5.dp))
                    HomeTag(
                        text = sourceMark,
                        background = colors.sealSoft,
                        foreground = colors.seal,
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = colors.indigo,
                        strokeWidth = 1.5.dp,
                    )
                }
            }
            BaimiaoButton(
                text = HomeStrings.SEARCH,
                onClick = onSearch,
                leadingIcon = Icons.Outlined.Search,
                primary = false,
                minHeight = 42.dp,
            )
            BaimiaoButton(
                text = if (refreshing) HomeStrings.REFRESHING else HomeStrings.REFRESH,
                onClick = onRefresh,
                leadingIcon = Icons.Outlined.Refresh,
                primary = false,
                enabled = refreshEnabled,
                minHeight = 42.dp,
            )
        }
    }
}

@Composable
private fun HomeTag(text: String, background: Color, foreground: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(2.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelSmall,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun HomeFeedList(
    state: HomeUiState,
    sourceId: String,
    sourceName: String,
    listState: LazyListState,
    onOpenComic: (Comic) -> Unit,
    onOpenReader: (sourceId: String, mangaId: String, chapterId: String) -> Unit,
    onGoBookshelf: () -> Unit,
    onGoDiscover: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val edge = 28.dp
    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(top = 14.dp, bottom = 40.dp),
    ) {
        val inlineError = state.error
        if (inlineError != null) {
            item(key = "home-inline-error") {
                InlineNotice(
                    message = inlineError,
                    actionText = HomeStrings.RETRY,
                    onAction = onRetry,
                    tone = NoticeTone.ERROR,
                    modifier = Modifier.padding(horizontal = edge).padding(bottom = 12.dp),
                )
            }
        }

        val history = state.continueReading
        val featured = state.featured
        if (history != null || featured != null) {
            item(key = "home-hero") {
                val heroModifier = Modifier.padding(horizontal = edge)
                if (history != null) {
                    val comicTitle = history.comicTitle.ifBlank { HomeStrings.UNTITLED_COMIC }
                    val chapter = Formatters.chapterLabel(history.chapterTitle, history.chapterNumber)
                        .ifBlank { HomeStrings.UNTITLED_CHAPTER }
                    val pageDetail = if (history.pageCount > 0) {
                        Formatters.pageLabel(history.pageIndex, history.pageCount)
                    } else {
                        null
                    }
                    HomeHero(
                        kicker = HomeStrings.CONTINUE_KICKER,
                        title = comicTitle,
                        subtitle = chapter,
                        coverTitle = comicTitle,
                        coverUrl = history.comicCoverUrl,
                        progress = if (history.pageCount > 0) {
                            homeProgressFraction(history.pageIndex, history.pageCount)
                        } else {
                            null
                        },
                        detail = pageDetail,
                        trailingLabel = null,
                        onClickLabel = HomeStrings.continueAction(comicTitle),
                        description = HomeStrings.continueDescription(comicTitle, chapter, pageDetail),
                        onClick = { onOpenReader(history.sourceId, history.mangaId, history.chapterId) },
                        modifier = heroModifier,
                    )
                } else if (featured != null) {
                    val title = featured.title.ifBlank { HomeStrings.UNTITLED_COMIC }
                    val meta = comicMeta(featured, sourceName)
                    HomeHero(
                        kicker = HomeStrings.TODAY_PICK_KICKER,
                        title = title,
                        subtitle = meta,
                        coverTitle = title,
                        coverUrl = featured.coverUrl,
                        progress = null,
                        detail = null,
                        trailingLabel = HomeStrings.VIEW_COMIC,
                        onClickLabel = HomeStrings.openComicAction(title),
                        description = HomeStrings.pickDescription(title, meta),
                        onClick = { onOpenComic(featured) },
                        modifier = heroModifier,
                    )
                }
            }
        }

        if (state.updates.isNotEmpty()) {
            item(key = "home-updates-header") {
                SectionTitle(
                    title = HomeStrings.UPDATES_TITLE,
                    actionText = HomeStrings.UPDATES_ACTION,
                    onAction = onGoBookshelf,
                    modifier = Modifier.padding(horizontal = edge).padding(top = 22.dp),
                )
            }
            item(key = "home-updates-rail") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
                    contentPadding = PaddingValues(horizontal = edge),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(state.updates, key = { "update:${it.comic.sourceId}:${it.comic.id}" }) { update ->
                        UpdateCard(
                            update = update,
                            sourceName = sourceName,
                            onClick = {
                                val readHistory = update.history
                                if (readHistory != null) {
                                    onOpenReader(update.comic.sourceId, update.comic.id, readHistory.chapterId)
                                } else {
                                    onOpenComic(update.comic)
                                }
                            },
                        )
                    }
                }
            }
        }

        val catalogEmpty = state.catalog.isEmpty
        if (!catalogEmpty) {
            if (state.latestItems.isNotEmpty()) {
                item(key = "home-section-latest") {
                    LatestGridSection(
                        title = if (sourceId == DEMO_SOURCE_ID) {
                            HomeStrings.SECTION_LATEST_DEMO
                        } else {
                            HomeStrings.SECTION_LATEST
                        },
                        comics = state.latestItems,
                        sourceName = sourceName,
                        onOpenComic = onOpenComic,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }
            if (state.popularItems.isNotEmpty()) {
                item(key = "home-section-popular") {
                    PopularRailSection(
                        title = if (sourceId == DEMO_SOURCE_ID) {
                            HomeStrings.SECTION_POPULAR_DEMO
                        } else {
                            HomeStrings.SECTION_POPULAR
                        },
                        comics = state.popularItems,
                        sourceName = sourceName,
                        onOpenComic = onOpenComic,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }
        } else if (inlineError == null) {
            item(key = "home-empty-catalog") {
                EmptyState(
                    title = HomeStrings.EMPTY_TITLE,
                    message = HomeStrings.EMPTY_MESSAGE,
                    actionText = HomeStrings.GO_DISCOVER,
                    onAction = onGoDiscover,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun HomeHero(
    kicker: String,
    title: String,
    subtitle: String,
    coverTitle: String,
    coverUrl: String?,
    progress: Float?,
    detail: String?,
    trailingLabel: String?,
    onClickLabel: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(5.dp)
    val contentColor = HeroCream
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 158.dp)
            .clip(shape)
            .background(HeroIndigo)
            .border(2.dp, if (focused) HeroCream else Color.Transparent, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = onClickLabel,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = description },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.matchParentSize()) {
            // 半调小圆点（右侧）+ 大圆装饰，低透明度融入靛蓝面板。
            val dotRadius = 1.3.dp.toPx()
            val gap = 11.dp.toPx()
            var x = size.width * 0.72f
            while (x <= size.width + gap) {
                var y = size.height * 0.16f
                while (y <= size.height + gap) {
                    drawCircle(
                        color = HeroCream.copy(alpha = 0.07f),
                        radius = dotRadius,
                        center = Offset(x, y),
                    )
                    y += gap
                }
                x += gap
            }
            drawCircle(
                color = HeroCream.copy(alpha = 0.05f),
                radius = size.minDimension * 0.62f,
                center = Offset(size.width * 0.93f, -size.height * 0.12f),
            )
            drawCircle(
                color = HeroCream.copy(alpha = 0.04f),
                radius = size.minDimension * 0.34f,
                center = Offset(size.width * 0.06f, size.height * 1.08f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MangaCover(
                title = coverTitle,
                coverUrl = coverUrl,
                modifier = Modifier.width(84.dp).aspectRatio(2f / 3f),
                cornerRadius = 3.dp,
                contentDescription = null,
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = kicker,
                    style = BaimiaoType.labelSmall,
                    color = contentColor.copy(alpha = 0.78f),
                    maxLines = 1,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = title,
                    style = BaimiaoType.headlineSmall,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        style = BaimiaoType.bodySmall,
                        color = contentColor.copy(alpha = 0.80f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (progress != null) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(contentColor.copy(alpha = 0.24f)),
                    ) {
                        val fraction = progress.coerceIn(0f, 1f)
                        if (fraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .height(2.dp)
                                    .background(contentColor),
                            )
                        }
                    }
                }
                if (!detail.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = detail,
                        style = BaimiaoType.labelSmall,
                        color = contentColor.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (trailingLabel != null) {
                    Text(
                        text = trailingLabel,
                        style = BaimiaoType.labelLarge,
                        color = contentColor,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Box(
                    modifier = Modifier.size(38.dp).clip(CircleShape).background(contentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ArrowForward,
                        contentDescription = null,
                        tint = HeroIndigo,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateCard(
    update: BookshelfUpdate,
    sourceName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val comic = update.comic
    val title = comic.title.ifBlank { HomeStrings.UNTITLED_COMIC }
    val latest = comic.latestChapter?.trim().orEmpty()
    val subtitle = when {
        latest.isNotEmpty() -> HomeStrings.updatedTo(latest)
        comic.status != PublicationStatus.UNKNOWN -> comic.status.label
        else -> sourceName
    }
    val hasHistory = update.history != null
    Column(
        modifier = modifier
            .width(108.dp)
            .clip(shape)
            .border(2.dp, if (focused) colors.indigo else Color.Transparent, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = if (hasHistory) HomeStrings.continueAction(title) else HomeStrings.openComicAction(title),
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = HomeStrings.updateDescription(title, subtitle, hasHistory)
            }
            .padding(3.dp),
    ) {
        MangaCover(
            title = title,
            coverUrl = comic.coverUrl,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            cornerRadius = 2.dp,
            contentDescription = null,
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = title,
            style = BaimiaoType.titleSmall,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = BaimiaoType.labelSmall,
            color = colors.inkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .clip(RoundedCornerShape(0.75.dp))
                .background(colors.rule),
        ) {
            val fraction = update.progress
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(1.5.dp)
                        .background(colors.indigo),
                )
            }
        }
    }
}

@Composable
private fun LatestGridSection(
    title: String,
    comics: List<Comic>,
    sourceName: String,
    onOpenComic: (Comic) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionTitle(title = title, modifier = Modifier.padding(horizontal = 28.dp))
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            comics.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    rowItems.forEach { comic ->
                        MangaTile(
                            comic = comic,
                            sourceName = sourceName,
                            onClick = { onOpenComic(comic) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PopularRailSection(
    title: String,
    comics: List<Comic>,
    sourceName: String,
    onOpenComic: (Comic) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionTitle(title = title, modifier = Modifier.padding(horizontal = 28.dp))
        Spacer(Modifier.height(8.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(comics, key = { "rail:${it.sourceId}:${it.id}" }) { comic ->
                MangaTile(
                    comic = comic,
                    sourceName = sourceName,
                    onClick = { onOpenComic(comic) },
                    modifier = Modifier.width(132.dp),
                )
            }
        }
    }
}

@Composable
private fun MangaTile(
    comic: Comic,
    sourceName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val title = comic.title.ifBlank { HomeStrings.UNTITLED_COMIC }
    val meta = comicMeta(comic, sourceName)
    Column(
        modifier = modifier
            .clip(shape)
            .border(2.dp, if (focused) colors.indigo else Color.Transparent, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = HomeStrings.openComicAction(title),
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = HomeStrings.cardDescription(title, meta)
            }
            .padding(3.dp),
    ) {
        MangaCover(
            title = title,
            coverUrl = comic.coverUrl,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            cornerRadius = 3.dp,
            contentDescription = null,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = BaimiaoType.titleSmall,
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 40.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = meta,
            style = BaimiaoType.labelSmall,
            color = colors.inkFaint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun comicMeta(comic: Comic, sourceName: String): String = buildList {
    comic.author?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
    val latest = comic.latestChapter?.trim().orEmpty()
    if (latest.isNotEmpty()) {
        add(HomeStrings.updatedTo(latest))
    } else if (comic.status != PublicationStatus.UNKNOWN) {
        add(comic.status.label)
    }
}.ifEmpty { listOf(sourceName) }.joinToString(" · ")

@Composable
private fun HomeSkeleton(modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp)
            .padding(top = 14.dp, bottom = 40.dp)
            .semantics { contentDescription = HomeStrings.SKELETON_DESCRIPTION },
    ) {
        // Hero 骨架：靛蓝柔色块 + 封面与文字条
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 158.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(colors.indigoSoft),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(84.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.inkFaint.copy(alpha = 0.18f)),
                )
                Spacer(Modifier.width(16.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SkeletonBar(widthFraction = 0.16f, height = 10.dp)
                    SkeletonBar(widthFraction = 0.52f, height = 22.dp)
                    SkeletonBar(widthFraction = 0.34f, height = 12.dp)
                    SkeletonBar(widthFraction = 0.72f, height = 3.dp, color = colors.indigo.copy(alpha = 0.22f))
                }
            }
        }
        Spacer(Modifier.height(26.dp))
        SkeletonBar(widthFraction = 0.14f, height = 22.dp)
        Spacer(Modifier.height(16.dp))
        // 3 列封面块与文字条
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            repeat(3) {
                Column(Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(3.dp))
                            .background(colors.paperRaised)
                            .border(0.6.dp, colors.rule, RoundedCornerShape(3.dp)),
                    )
                    Spacer(Modifier.height(10.dp))
                    SkeletonBar(widthFraction = 0.86f, height = 14.dp)
                    Spacer(Modifier.height(7.dp))
                    SkeletonBar(widthFraction = 0.54f, height = 11.dp)
                }
            }
        }
    }
}

@Composable
private fun SkeletonBar(
    widthFraction: Float,
    height: Dp,
    modifier: Modifier = Modifier,
    color: Color = BaimiaoTheme.colors.rule.copy(alpha = 0.6f),
) {
    Box(
        modifier = modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .clip(RoundedCornerShape(2.dp))
            .background(color),
    )
}

/** 把空态/错误态放在剩余视口内垂直居中；高度不足时可滚动，避免小窗口裁切。 */
@Composable
private fun FullPageMessage(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        val viewportMin = maxHeight
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportMin),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.widthIn(max = 560.dp).padding(horizontal = 12.dp)) {
                content()
            }
        }
    }
}
