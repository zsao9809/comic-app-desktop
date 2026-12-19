package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.SourceId
import okhttp3.OkHttpClient

/**
 * Release builds expose only the two official sources: Dongman (default) and MangaDex.
 * Preview builds additionally discover a [PreviewSourceProvider] from the preview-only source set.
 * Preview classes, endpoints and assets are never on the release compile/runtime classpath.
 */
class SourceRegistry(
    http: OkHttpClient = defaultSourceHttpClient(),
    previewProvider: PreviewSourceProvider? = null,
    previewDependencies: PreviewSourceDependencies? = null,
) {
    private val officialSources: List<ComicSource> = listOf(
        DongmanSource(http = http),
        MangaDexSource(http = http),
    )

    val previewSources: List<ComicSource> = if (AppInfo.isPreview && previewProvider != null && previewDependencies != null) {
        runCatching { previewProvider.createSources(previewDependencies) }
            .onFailure { System.err.println("预览内容源初始化失败：${it.message ?: it::class.simpleName}") }
            .getOrDefault(emptyList())
    } else {
        emptyList()
    }

    private val sources: Map<String, ComicSource> = (officialSources + previewSources)
        .sortedBy(::sourceRank)
        .associateBy { it.id }

    /** Official sources only (dongman, mangadex). */
    val official: List<ComicSource> = SourceId.official.mapNotNull { sources[it.wire] }

    /** Every registered source in display order: official first, then preview sources. */
    val all: List<ComicSource> = sources.values.toList()

    /** Sources selectable in the current edition. Equal to [all]; official-only in release builds. */
    val selectable: List<ComicSource> get() = all

    fun get(sourceId: String): ComicSource? = sources[sourceId]

    fun contains(sourceId: String): Boolean = sources.containsKey(sourceId)

    fun require(sourceId: String): ComicSource =
        sources[sourceId] ?: throw IllegalArgumentException("不支持的内容源：$sourceId")

    fun defaultSource(): ComicSource = require(SourceId.DEFAULT_WIRE)

    fun clearCaches() = sources.values.forEach { it.clearTransientCache() }

    private companion object {
        fun sourceRank(source: ComicSource): Int = when {
            source.id == SourceId.DEFAULT_WIRE -> 0
            source.isOfficial -> 1
            source.id == ComicSource.SOURCE_ID_JMCOMIC -> 3
            source.id == ComicSource.SOURCE_ID_DEMO -> 4
            else -> 2
        }
    }
}
