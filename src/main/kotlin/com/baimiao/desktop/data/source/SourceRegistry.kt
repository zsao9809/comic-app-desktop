package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.SourceId
import okhttp3.OkHttpClient

/**
 * Release builds expose only the two official sources: Dongman (default) and MangaDex.
 * No experimental Android sources, debug SDKs, cookies or custom image fetchers are packaged here.
 */
class SourceRegistry(
    http: OkHttpClient = defaultSourceHttpClient(),
) {
    private val sources: Map<String, ComicSource> = linkedMapOf(
        SourceId.DONGMAN.wire to DongmanSource(http = http),
        SourceId.MANGADEX.wire to MangaDexSource(http = http),
    )

    val official: List<ComicSource> get() = SourceId.official.mapNotNull { sources[it.wire] }

    fun get(sourceId: String): ComicSource? = sources[sourceId]

    fun require(sourceId: String): ComicSource =
        sources[sourceId] ?: throw IllegalArgumentException("不支持的内容源：$sourceId")

    fun defaultSource(): ComicSource = require(SourceId.DEFAULT_WIRE)

    fun clearCaches() = sources.values.forEach { it.clearTransientCache() }
}
