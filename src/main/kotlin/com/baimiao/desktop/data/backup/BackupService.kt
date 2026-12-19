package com.baimiao.desktop.data.backup

import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.data.db.LibraryRepository
import com.baimiao.desktop.data.db.LibrarySnapshot
import com.baimiao.desktop.data.db.normalizeSearchEntries
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** 备份导入导出失败（JSON 损坏、版本不支持、字段无效或文件读写失败）。消息可直接展示给用户。 */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 备份文件信封。下载任务文件（downloads.db / downloads 目录）不纳入备份。
 *
 * 不提供默认值的字段在 JSON 中缺失时会触发反序列化失败，从而被 [BackupService.importJson] 拒绝。
 */
@Serializable
data class BackupEnvelope(
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAt: Long,
    val settings: AppSettings,
    val library: LibrarySnapshot,
)

/** 导入结果摘要（供 UI 提示恢复了多少数据）。 */
data class BackupImportResult(
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAt: Long,
    val bookshelfCount: Int,
    val historyCount: Int,
    val progressCount: Int,
    val comicCacheCount: Int,
    val searchHistoryCount: Int,
    val settings: AppSettings,
)

/**
 * 本地 JSON 备份/恢复：书架、阅读历史、章节进度、作品/章节缓存、搜索历史与设置。
 *
 * 导入前完整校验 JSON 与字段；数据库部分在单事务内整体替换，校验失败或解析失败不会改动现有数据。
 * 是否覆盖旧数据由 UI 层先确认。
 */
class BackupService(
    private val repository: LibraryRepository,
    private val settingsStore: SettingsStore,
    private val json: Json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    },
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun exportJson(): String {
        val envelope = BackupEnvelope(
            schemaVersion = SCHEMA_VERSION,
            appVersion = AppInfo.version,
            exportedAt = clock(),
            settings = settingsStore.current,
            library = repository.exportSnapshot(),
        )
        return json.encodeToString(BackupEnvelope.serializer(), envelope)
    }

    suspend fun importJson(text: String): BackupImportResult {
        if (text.isBlank()) throw BackupException("备份文件为空。")
        val envelope = try {
            json.decodeFromString(BackupEnvelope.serializer(), text)
        } catch (e: IllegalArgumentException) {
            val detail = e.message?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
            val suffix = if (detail != null) "：$detail" else "。"
            throw BackupException("备份文件已损坏或格式不正确$suffix", e)
        }
        validateEnvelope(envelope)

        repository.importSnapshot(envelope.library)
        val appliedSettings = settingsStore.replace(envelope.settings)
        val normalizedSearch = normalizeSearchEntries(envelope.library.searchHistory)
        return BackupImportResult(
            schemaVersion = envelope.schemaVersion,
            appVersion = envelope.appVersion,
            exportedAt = envelope.exportedAt,
            bookshelfCount = envelope.library.bookshelf.size,
            historyCount = envelope.library.history.size,
            progressCount = envelope.library.progress.size,
            comicCacheCount = envelope.library.comicCache.size,
            searchHistoryCount = normalizedSearch.size,
            settings = appliedSettings,
        )
    }

    /** 导出到文件：先写同目录临时文件，再原子替换目标文件。 */
    suspend fun exportToFile(path: Path) {
        val text = exportJson()
        withContext(Dispatchers.IO) {
            val target = path.toAbsolutePath()
            val displayName = target.fileName?.toString() ?: target.toString()
            var temp: Path? = null
            try {
                val parent = target.parent
                if (parent != null) Files.createDirectories(parent)
                val created = Files.createTempFile(parent, "baimiao-backup-", ".tmp")
                temp = created
                Files.writeString(created, text, StandardCharsets.UTF_8)
                try {
                    Files.move(created, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(created, target, StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (e: IOException) {
                throw BackupException("无法写入备份文件：${e.message ?: displayName}", e)
            } finally {
                temp?.let { leftover -> runCatching { Files.deleteIfExists(leftover) } }
            }
        }
    }

    suspend fun importFromFile(path: Path): BackupImportResult {
        val text = withContext(Dispatchers.IO) {
            if (!Files.isRegularFile(path)) {
                throw BackupException("备份文件不存在或不是有效文件：${path.fileName}")
            }
            try {
                Files.readString(path, StandardCharsets.UTF_8)
            } catch (e: IOException) {
                throw BackupException("无法读取备份文件：${e.message ?: path.fileName.toString()}", e)
            }
        }
        return importJson(text)
    }

    private fun validateEnvelope(envelope: BackupEnvelope) {
        if (envelope.schemaVersion != SCHEMA_VERSION) {
            val message = if (envelope.schemaVersion > SCHEMA_VERSION) {
                "备份文件来自更新版本的应用（备份格式 v${envelope.schemaVersion}，" +
                    "当前仅支持 v$SCHEMA_VERSION），请升级应用后再导入。"
            } else {
                "不支持的备份格式版本：v${envelope.schemaVersion}。"
            }
            throw BackupException(message)
        }
        requireBackup(envelope.appVersion.isNotBlank()) { "备份文件缺少应用版本信息。" }
        requireBackup(envelope.exportedAt >= 0L) { "备份文件的导出时间无效。" }
        validateLibrary(envelope.library)
    }

    private fun validateLibrary(snapshot: LibrarySnapshot) {
        snapshot.bookshelf.forEachIndexed { index, record ->
            val label = "书架第 ${index + 1} 项"
            requireBackup(record.comic.sourceId.isNotBlank() && record.comic.id.isNotBlank()) {
                "${label}缺少作品标识。"
            }
            requireBackup(record.addedAt >= 0L && record.updatedAt >= 0L) { "${label}包含无效时间戳。" }
        }

        snapshot.history.forEachIndexed { index, record ->
            val label = "历史记录第 ${index + 1} 项"
            requireBackup(
                record.sourceId.isNotBlank() && record.mangaId.isNotBlank() && record.chapterId.isNotBlank(),
            ) { "${label}缺少必要标识。" }
            requireBackup(
                record.pageCount >= 0 && record.pageIndex >= 0 && record.verticalOffset >= 0 && record.chapterIndex >= 0,
            ) { "${label}包含无效的阅读位置。" }
            requireBackup(record.pageCount == 0 || record.pageIndex < record.pageCount) { "${label}页码超出范围。" }
            requireBackup(record.updatedAt >= 0L) { "${label}包含无效时间戳。" }
        }

        snapshot.progress.forEachIndexed { index, record ->
            val label = "阅读进度第 ${index + 1} 项"
            requireBackup(
                record.sourceId.isNotBlank() && record.chapterId.isNotBlank() && record.mangaId.isNotBlank(),
            ) { "${label}缺少必要标识。" }
            requireBackup(record.pageCount >= 0 && record.pageIndex >= 0 && record.verticalOffset >= 0) {
                "${label}包含无效的阅读位置。"
            }
            requireBackup(record.pageCount == 0 || record.pageIndex < record.pageCount) { "${label}页码超出范围。" }
            requireBackup(record.updatedAt >= 0L) { "${label}包含无效时间戳。" }
        }

        snapshot.comicCache.forEachIndexed { index, record ->
            val label = "作品缓存第 ${index + 1} 项"
            requireBackup(record.comic.sourceId.isNotBlank() && record.comic.id.isNotBlank()) {
                "${label}缺少作品标识。"
            }
            requireBackup(record.updatedAt >= 0L) { "${label}包含无效时间戳。" }
            record.chapters.forEachIndexed { chapterIndex, chapter ->
                val chapterLabel = "${label}的章节第 ${chapterIndex + 1} 项"
                requireBackup(
                    chapter.sourceId.isNotBlank() && chapter.id.isNotBlank() && chapter.mangaId.isNotBlank(),
                ) { "${chapterLabel}缺少必要标识。" }
                requireBackup(chapter.pageCount >= 0) { "${chapterLabel}页数无效。" }
            }
        }

        snapshot.searchHistory.forEachIndexed { index, entry ->
            val label = "搜索历史第 ${index + 1} 项"
            requireBackup(entry.query.isNotBlank()) { "${label}关键词为空。" }
            requireBackup(entry.searchedAt >= 0L) { "${label}包含无效时间戳。" }
        }
    }

    companion object {
        const val SCHEMA_VERSION: Int = 1
    }
}

private inline fun requireBackup(condition: Boolean, message: () -> String) {
    if (!condition) throw BackupException(message())
}
