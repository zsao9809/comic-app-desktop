package com.baimiao.desktop.data.sync

import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Local recovery snapshots for overwrite import (protocol §7.3 / B8).
 *
 * Layout: `latest.json` (most recent snapshot) and `previous.json` (previously rotated snapshot),
 * both in the same `baimiao-sync` v1 JSON text format as exported packages. New content and the
 * rotated copy are fully staged in temporary files before any atomic move. If directory creation,
 * staging, rotating `previous.json` or replacing `latest.json` fails, the previous `latest.json`
 * (and any existing `previous.json`) is left untouched and a [SyncException] is thrown. Callers
 * write the snapshot before clearing local tables, so a failure aborts the whole overwrite import.
 */
class SyncRecoveryStore(private val directory: Path) {

    val latestFile: Path get() = directory.resolve(LATEST_NAME)
    val previousFile: Path get() = directory.resolve(PREVIOUS_NAME)

    fun saveSnapshot(jsonText: String) {
        val bytes = jsonText.toByteArray(StandardCharsets.UTF_8)
        var newTemp: Path? = null
        var previousTemp: Path? = null
        try {
            Files.createDirectories(directory)
            val latest = latestFile
            val previous = previousFile

            val stagedNew = Files.createTempFile(directory, ".latest-", ".tmp")
            newTemp = stagedNew
            writeSynced(stagedNew, bytes)

            if (Files.exists(latest)) {
                val oldBytes = Files.readAllBytes(latest)
                val stagedPrevious = Files.createTempFile(directory, ".previous-", ".tmp")
                previousTemp = stagedPrevious
                writeSynced(stagedPrevious, oldBytes)
                atomicMove(stagedPrevious, previous)
                previousTemp = null
            }

            atomicMove(stagedNew, latest)
            newTemp = null
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException(
                "写入本地恢复快照失败，已中止覆盖导入且未改动本地数据：${e.message ?: "文件访问失败"}",
                e,
            )
        } finally {
            runCatching { newTemp?.let { Files.deleteIfExists(it) } }
            runCatching { previousTemp?.let { Files.deleteIfExists(it) } }
        }
    }

    private fun writeSynced(path: Path, bytes: ByteArray) {
        FileOutputStream(path.toFile()).use { output ->
            output.write(bytes)
            output.flush()
            output.fd.sync()
        }
    }

    private fun atomicMove(source: Path, target: Path) {
        try {
            Files.move(
                source,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val LATEST_NAME: String = "latest.json"
        const val PREVIOUS_NAME: String = "previous.json"
    }
}
