package com.baimiao.desktop.data.sync

import com.baimiao.desktop.data.db.LibraryRepository
import com.baimiao.desktop.data.sync.webdav.WebDavClient
import com.baimiao.desktop.data.sync.webdav.WebDavConfig
import com.baimiao.desktop.data.sync.webdav.WebDavConfigStore
import com.baimiao.desktop.data.sync.webdav.WebDavException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Three-table sync orchestration over [LibraryRepository], WebDAV transport, local config store
 * and recovery snapshots (protocol §6 / §7).
 *
 * - Local export/import/clear only touch the three synchronized tables.
 * - Import/merge validates the whole package before touching local data.
 * - Overwrite import writes a recovery snapshot first; any failure aborts before clearing local rows.
 * - `synchronize` keeps successfully merged local data if the subsequent PUT fails and reports a
 *   retry hint.
 * - CancellationException is always rethrown unchanged; WebDAV errors are wrapped in readable
 *   Chinese [SyncException] messages without credentials.
 */
class SyncService(
    private val repository: LibraryRepository,
    private val webDavClient: WebDavClient,
    private val configStore: WebDavConfigStore,
    private val recoveryStore: SyncRecoveryStore,
    private val codec: SyncPackageCodec = SyncPackageCodec(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val source: String = "windows",
) {

    fun loadWebDavConfig(): WebDavConfig? {
        return try {
            configStore.load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebDavException) {
            throw SyncException(e.message ?: "WebDAV 操作失败。", e)
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("读取 WebDAV 配置失败，请重新填写并保存配置。", e)
        }
    }

    fun saveWebDavConfig(config: WebDavConfig) {
        try {
            configStore.save(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebDavException) {
            throw SyncException(e.message ?: "WebDAV 操作失败。", e)
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("保存 WebDAV 配置失败，请检查配置后重试。", e)
        }
    }

    suspend fun testConnection(config: WebDavConfig) {
        callWebDav { webDavClient.testConnection(config) }
    }

    suspend fun exportPackageJson(): String = buildLocalPackage().first

    suspend fun exportToFile(path: Path): SyncOperationResult {
        val (json, counts) = buildLocalPackage()
        try {
            withContext(Dispatchers.IO) {
                val target = path.toAbsolutePath()
                val parent = target.parent ?: throw SyncException("导出路径无效：缺少父目录。")
                var temp: Path? = null
                try {
                    Files.createDirectories(parent)
                    val staged = Files.createTempFile(parent, ".baimiao-sync-", ".tmp")
                    temp = staged
                    Files.write(staged, json.toByteArray(StandardCharsets.UTF_8))
                    try {
                        Files.move(
                            staged,
                            target,
                            StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING,
                        )
                    } catch (e: AtomicMoveNotSupportedException) {
                        Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                    temp = null
                } catch (e: SyncException) {
                    throw e
                } catch (e: IOException) {
                    throw SyncException("导出同步文件失败：${e.message ?: "文件写入失败"}", e)
                } finally {
                    temp?.let { leftover -> runCatching { Files.deleteIfExists(leftover) } }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("导出同步文件失败：${e.message ?: "文件写入失败"}", e)
        }
        return SyncOperationResult(counts, countsMessage("导出完成", counts))
    }

    suspend fun importMergeJson(text: String): SyncOperationResult {
        val pkg = codec.decode(text)
        val counts = mergeTables(pkg.tables)
        return SyncOperationResult(counts, countsMessage("导入完成", counts))
    }

    suspend fun importMergeFromFile(path: Path): SyncOperationResult {
        val text = readSyncFileText(path)
        return importMergeJson(text)
    }

    suspend fun overwriteImportJson(text: String): SyncOperationResult {
        val pkg = codec.decode(text)
        val snapshotJson = exportPackageJson()
        try {
            withContext(Dispatchers.IO) {
                recoveryStore.saveSnapshot(snapshotJson)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException(
                "写入本地恢复快照失败，已中止覆盖导入且未改动本地数据：${e.message ?: "文件访问失败"}",
                e,
            )
        }
        val counts = try {
            repository.replaceSyncTables(pkg.tables)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException(
                "覆盖导入失败，事务已回滚并保留原有本地数据：${e.message ?: "未知错误"}",
                e,
            )
        }
        return SyncOperationResult(counts, countsMessage("覆盖导入完成", counts))
    }

    suspend fun overwriteImportFromFile(path: Path): SyncOperationResult {
        val text = readSyncFileText(path)
        return overwriteImportJson(text)
    }

    suspend fun clearLocalSyncData(): SyncOperationResult {
        val counts = try {
            repository.clearSyncTables()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("清空本地同步数据失败，本地数据未改动：${e.message ?: "未知错误"}", e)
        }
        return SyncOperationResult(counts, "本机同步数据已清空")
    }

    suspend fun synchronize(): SyncOperationResult {
        val config = requireSavedConfig()
        val cloudText = callWebDav { webDavClient.download(config) }
        val created = cloudText == null
        val tables = if (cloudText == null) SyncTables() else codec.decode(cloudText).tables
        val counts = mergeTables(tables)

        val localText = try {
            exportPackageJson()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw SyncException(partialUploadFailureMessage(e.message ?: "生成同步包失败。"), e)
        } catch (e: Exception) {
            throw SyncException(partialUploadFailureMessage(e.message ?: "生成同步包失败。"), e)
        }

        try {
            webDavClient.upload(config, localText)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = when (e) {
                is WebDavException -> e.message ?: "WebDAV 操作失败。"
                is SyncException -> e.message ?: "WebDAV 操作失败。"
                else -> e.message ?: "上传云端失败。"
            }
            throw SyncException(partialUploadFailureMessage(detail), e)
        }

        val prefix = if (created) "同步完成，已创建云端文件" else "同步完成"
        return SyncOperationResult(counts, countsMessage(prefix, counts))
    }

    suspend fun upload(): SyncOperationResult {
        val config = requireSavedConfig()
        val (text, counts) = buildLocalPackage()
        callWebDav { webDavClient.upload(config, text) }
        return SyncOperationResult(counts, countsMessage("上传完成", counts))
    }

    suspend fun downloadMerge(): SyncOperationResult {
        val config = requireSavedConfig()
        val cloudText = (callWebDav { webDavClient.download(config) })
            ?: throw SyncException("云端尚无同步文件，未改动本地。")
        val pkg = codec.decode(cloudText)
        val counts = mergeTables(pkg.tables)
        return SyncOperationResult(counts, countsMessage("下载合并完成", counts))
    }

    // ---------------------------------------------------------------------------------------------
    // Internal helpers
    // ---------------------------------------------------------------------------------------------

    private fun requireSavedConfig(): WebDavConfig =
        loadWebDavConfig() ?: throw SyncException("请先保存 WebDAV 配置。")

    private suspend fun buildLocalPackage(): Pair<String, SyncTableCounts> {
        val tables = try {
            repository.exportSyncTables()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("读取本地同步数据失败：${e.message ?: "未知错误"}", e)
        }
        val counts = SyncTableCounts(
            bookshelf = tables.bookshelf.size,
            history = tables.history.size,
            chapterProgress = tables.chapterProgress.size,
        )
        val pkg = SyncPackage(
            format = SYNC_FORMAT,
            formatVersion = SYNC_FORMAT_VERSION,
            source = source,
            exportedAt = clock(),
            tables = tables,
            summary = SyncSummary(
                bookshelf = counts.bookshelf,
                history = counts.history,
                chapterProgress = counts.chapterProgress,
            ),
        )
        val text = try {
            codec.encode(pkg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("生成同步包失败：${e.message ?: "未知错误"}", e)
        }
        return text to counts
    }

    private suspend fun mergeTables(tables: SyncTables): SyncTableCounts {
        return try {
            repository.mergeSyncTables(tables)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("合并同步数据失败，本地数据未改动：${e.message ?: "未知错误"}", e)
        }
    }

    private suspend fun <T> callWebDav(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebDavException) {
            throw SyncException(e.message ?: "WebDAV 操作失败。", e)
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("WebDAV 操作失败：${e.message ?: "未知错误"}", e)
        }
    }

    private suspend fun readSyncFileText(path: Path): String {
        val bytes = try {
            withContext(Dispatchers.IO) {
                if (!Files.isRegularFile(path)) {
                    throw SyncException("导入文件不存在或不是有效文件：${path.fileName ?: path}")
                }
                val size = try {
                    Files.size(path)
                } catch (e: IOException) {
                    throw SyncException("无法读取导入文件：${e.message ?: "文件访问失败"}", e)
                }
                if (size > MAX_SYNC_BYTES) throw tooLargeException()
                val output = ByteArrayOutputStream()
                try {
                    Files.newInputStream(path).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (output.size().toLong() + read > MAX_SYNC_BYTES) throw tooLargeException()
                            output.write(buffer, 0, read)
                        }
                    }
                } catch (e: SyncException) {
                    throw e
                } catch (e: IOException) {
                    throw SyncException("读取导入文件失败：${e.message ?: "文件访问失败"}", e)
                }
                output.toByteArray()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("读取导入文件失败：${e.message ?: "文件访问失败"}", e)
        }
        return decodeUtf8Strict(bytes)
    }

    private fun partialUploadFailureMessage(detail: String): String =
        "本地已合并，但上传云端失败，可重试“上传云端”或再次同步：$detail"
}

private fun countsMessage(prefix: String, counts: SyncTableCounts): String =
    "$prefix：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}"

private fun tooLargeException(): SyncException =
    SyncException("同步文件过大，超过 32 MiB 上限，已拒绝处理。")

private fun decodeUtf8Strict(bytes: ByteArray): String {
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    return try {
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        throw SyncException("同步文件格式错误：文件不是有效的 UTF-8 文本", e)
    }
}
