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
 * both in the same `baimiao-sync` v1 JSON text format as exported packages. New content, the old
 * latest and any previous snapshot are fully staged in temporary files before any move. If
 * installing the new `latest.json` fails after `previous.json` was rotated, the old
 * `previous.json` is restored before the error is rethrown. Any failure leaves `latest.json`
 * pointing at the previous snapshot and a [SyncException] is thrown. Callers write the snapshot
 * before clearing local tables, so a failure aborts the whole overwrite import.
 */
class SyncRecoveryStore(
    private val directory: Path,
    private val moveFile: (Path, Path) -> Unit = { source, target -> moveRecoveryFile(source, target) },
) {

    val latestFile: Path get() = directory.resolve(LATEST_NAME)
    val previousFile: Path get() = directory.resolve(PREVIOUS_NAME)

    fun saveSnapshot(jsonText: String) {
        val bytes = jsonText.toByteArray(StandardCharsets.UTF_8)
        var newTemp: Path? = null
        var oldLatestTemp: Path? = null
        var oldPreviousTemp: Path? = null
        try {
            Files.createDirectories(directory)
            val latest = latestFile
            val previous = previousFile

            val stagedNew = Files.createTempFile(directory, ".latest-", ".tmp")
            newTemp = stagedNew
            writeSynced(stagedNew, bytes)

            val latestExists = Files.exists(latest)
            val previousExists = Files.exists(previous)

            if (latestExists) {
                val stagedOldLatest = Files.createTempFile(directory, ".rotate-", ".tmp")
                oldLatestTemp = stagedOldLatest
                writeSynced(stagedOldLatest, Files.readAllBytes(latest))

                if (previousExists) {
                    val stagedOldPrevious = Files.createTempFile(directory, ".previous-backup-", ".tmp")
                    oldPreviousTemp = stagedOldPrevious
                    writeSynced(stagedOldPrevious, Files.readAllBytes(previous))
                }

                // Rotate old latest into previous.
                moveFile(stagedOldLatest, previous)
                oldLatestTemp = null

                try {
                    moveFile(stagedNew, latest)
                    newTemp = null
                } catch (e: Exception) {
                    // Roll back the previous.json rotation so the old snapshot set stays intact.
                    try {
                        if (previousExists && oldPreviousTemp != null) {
                            moveFile(oldPreviousTemp!!, previous)
                            oldPreviousTemp = null
                        } else if (!previousExists) {
                            Files.deleteIfExists(previous)
                        }
                    } catch (rollbackError: Exception) {
                        e.addSuppressed(rollbackError)
                    }
                    throw e
                }
            } else {
                moveFile(stagedNew, latest)
                newTemp = null
            }
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException(
                "写入本地恢复快照失败，已中止覆盖导入且未改动本地数据：${e.message ?: "文件访问失败"}",
                e,
            )
        } finally {
            runCatching { newTemp?.let { Files.deleteIfExists(it) } }
            runCatching { oldLatestTemp?.let { Files.deleteIfExists(it) } }
            runCatching { oldPreviousTemp?.let { Files.deleteIfExists(it) } }
        }
    }

    private fun writeSynced(path: Path, bytes: ByteArray) {
        FileOutputStream(path.toFile()).use { output ->
            output.write(bytes)
            output.flush()
            output.fd.sync()
        }
    }

    companion object {
        const val LATEST_NAME: String = "latest.json"
        const val PREVIOUS_NAME: String = "previous.json"
    }
}

private fun moveRecoveryFile(source: Path, target: Path) {
    try {
        Files.move(
            source,
            target,
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    }
}
