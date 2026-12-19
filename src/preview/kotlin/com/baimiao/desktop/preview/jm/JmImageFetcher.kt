package com.baimiao.desktop.preview.jm

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.buffer

/**
 * Coil 3 Desktop fetcher for `jmimg://` page and cover URLs produced by [JmImageUrl].
 *
 * Downloading and host failover live in [JmImageDownloader]. This class adapts Coil: it reads and
 * writes the shared disk cache under the host-independent [JmImageUrl.cacheKey], offloads decoding
 * off the main thread, and always returns a [SourceFetchResult]:
 * - GIF pages and unscrambled images (`stripCount <= 1`, including covers) are returned as raw
 *   bytes so Coil's own decoder/animation support handles them;
 * - scrambled pages (`stripCount > 1`) are descrambled by [JmImageCodec] and re-encoded as JPEG.
 *
 * Raw bytes are written to the disk cache only after they are known to be usable: immediately for
 * raw passthrough pages, and after a successful decode for scrambled pages, so corrupt responses
 * cannot poison the cache. Non-`jmimg://` models return a null fetcher so other factories apply.
 */
internal class JmImageFetcher(
    private val downloader: JmImageDownloader?,
) : Fetcher.Factory<Uri> {

    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val target = JmImageUrl.parse(data.toString()) ?: return null
        val activeDownloader = downloader ?: return null
        return object : Fetcher {
            override suspend fun fetch(): FetchResult? {
                val cache = imageLoader.diskCache
                val key = JmImageUrl.cacheKey(target)
                val cachedBytes = withContext(Dispatchers.IO) { readCache(cache, key) }
                    ?.takeIf { JmImageCodec.looksLikeImage(it) }
                val fromCache = cachedBytes != null
                val bytes = cachedBytes ?: activeDownloader.download(target) ?: return null
                val dataSource = if (fromCache) DataSource.DISK else DataSource.NETWORK

                if (target.isGif) {
                    if (!fromCache) {
                        withContext(Dispatchers.IO) { writeCache(cache, key, bytes) }
                    }
                    return SourceFetchResult(
                        source = ImageSource(Buffer().write(bytes), options.fileSystem),
                        mimeType = "image/gif",
                        dataSource = dataSource,
                    )
                }

                if (target.stripCount <= 1) {
                    if (!fromCache) {
                        withContext(Dispatchers.IO) { writeCache(cache, key, bytes) }
                    }
                    return SourceFetchResult(
                        source = ImageSource(Buffer().write(bytes), options.fileSystem),
                        mimeType = JmImageCodec.mimeType(bytes),
                        dataSource = dataSource,
                    )
                }

                val processed = withContext(Dispatchers.Default) {
                    runCatching {
                        val decoded = JmImageCodec.decode(bytes, target.stripCount) ?: return@runCatching null
                        JmImageCodec.encodeJpeg(decoded)
                    }.getOrNull()
                } ?: return null
                if (!fromCache) {
                    withContext(Dispatchers.IO) { writeCache(cache, key, bytes) }
                }
                return SourceFetchResult(
                    source = ImageSource(Buffer().write(processed), options.fileSystem),
                    mimeType = "image/jpeg",
                    dataSource = dataSource,
                )
            }
        }
    }

    private fun readCache(cache: DiskCache?, key: String): ByteArray? {
        if (cache == null) return null
        return runCatching {
            cache.openSnapshot(key)?.use { snapshot ->
                cache.fileSystem.source(snapshot.data).buffer().use { it.readByteArray() }
            }
        }.getOrNull()
    }

    private fun writeCache(cache: DiskCache?, key: String, bytes: ByteArray) {
        if (cache == null) return
        runCatching {
            val editor = cache.openEditor(key) ?: return
            try {
                cache.fileSystem.sink(editor.data).buffer().use { sink -> sink.write(bytes) }
                cache.fileSystem.sink(editor.metadata).buffer().use { }
                editor.commit()
            } catch (error: Throwable) {
                runCatching { editor.abort() }
                throw error
            }
        }
    }
}
