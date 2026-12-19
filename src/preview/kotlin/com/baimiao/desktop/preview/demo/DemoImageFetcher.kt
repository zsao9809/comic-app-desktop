package com.baimiao.desktop.preview.demo

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer

/**
 * Coil 3 Desktop fetcher for `demoimg://` URLs. Reads the bundled classpath asset through
 * [DemoAssets] and never performs network I/O. Non-demo models return null so other factories run.
 */
internal class DemoImageFetcher(
    private val assets: DemoAssets = DemoAssets.Default,
) : Fetcher.Factory<Uri> {

    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val asset = DemoImageUrl.parse(data.toString()) ?: return null
        return object : Fetcher {
            override suspend fun fetch(): FetchResult? {
                val bytes = withContext(Dispatchers.IO) { assets.read(asset.fileName) } ?: return null
                return SourceFetchResult(
                    source = ImageSource(Buffer().write(bytes), options.fileSystem),
                    mimeType = "image/webp",
                    dataSource = DataSource.DISK,
                )
            }
        }
    }
}
