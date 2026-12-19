package com.baimiao.desktop.data.sync

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncRecoveryStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val codec = SyncPackageCodec()

    private fun packageJson(title: String, exportedAt: Long): String = codec.encode(
        SyncPackage(
            source = "windows",
            exportedAt = exportedAt,
            tables = SyncTables(
                bookshelf = listOf(
                    SyncBookshelfRow(
                        comic = SyncComic(
                            sourceId = "dongman",
                            id = "m-$exportedAt",
                            title = title,
                            status = "ongoing",
                            contentRating = "safe",
                        ),
                        addedAt = exportedAt,
                        updatedAt = exportedAt,
                    ),
                ),
            ),
        ),
    )

    private fun fileNames(dir: Path): List<String> =
        Files.newDirectoryStream(dir).use { stream ->
            stream.map { it.fileName.toString() }.sorted()
        }

    @Test
    fun firstSaveCreatesDirectoryAndLatestWithoutPrevious() {
        val recoveryDir = tempFolder.root.toPath().resolve("recovery")
        assertFalse(Files.exists(recoveryDir))
        val store = SyncRecoveryStore(recoveryDir)
        val json1 = packageJson("第一份", 100L)

        store.saveSnapshot(json1)

        assertTrue(Files.isDirectory(recoveryDir))
        assertTrue(Files.isRegularFile(store.latestFile))
        assertEquals(recoveryDir.resolve("latest.json"), store.latestFile)
        assertEquals(recoveryDir.resolve("previous.json"), store.previousFile)
        assertFalse(Files.exists(store.previousFile))
        assertEquals(json1, Files.readString(store.latestFile, StandardCharsets.UTF_8))
        assertEquals(listOf("latest.json"), fileNames(recoveryDir))
        assertEquals(codec.decode(json1), codec.decode(Files.readString(store.latestFile, StandardCharsets.UTF_8)))
    }

    @Test
    fun subsequentSavesRotatePreviousAndKeepOnlyTwoSnapshots() {
        val recoveryDir = tempFolder.root.toPath().resolve("recovery")
        val store = SyncRecoveryStore(recoveryDir)
        val json1 = packageJson("第一份", 100L)
        val json2 = packageJson("第二份", 200L)
        val json3 = packageJson("第三份", 300L)

        store.saveSnapshot(json1)
        store.saveSnapshot(json2)
        assertEquals(json2, Files.readString(store.latestFile, StandardCharsets.UTF_8))
        assertEquals(json1, Files.readString(store.previousFile, StandardCharsets.UTF_8))
        assertEquals(listOf("latest.json", "previous.json"), fileNames(recoveryDir))

        store.saveSnapshot(json3)
        assertEquals(json3, Files.readString(store.latestFile, StandardCharsets.UTF_8))
        assertEquals(json2, Files.readString(store.previousFile, StandardCharsets.UTF_8))
        assertEquals(listOf("latest.json", "previous.json"), fileNames(recoveryDir))
        assertEquals(codec.decode(json3), codec.decode(Files.readString(store.latestFile, StandardCharsets.UTF_8)))
        assertEquals(codec.decode(json2), codec.decode(Files.readString(store.previousFile, StandardCharsets.UTF_8)))

        // 覆盖旧的 previous 后仍只保留最近两份
        val json4 = packageJson("第四份", 400L)
        store.saveSnapshot(json4)
        assertEquals(json4, Files.readString(store.latestFile, StandardCharsets.UTF_8))
        assertEquals(json3, Files.readString(store.previousFile, StandardCharsets.UTF_8))
        assertEquals(listOf("latest.json", "previous.json"), fileNames(recoveryDir))
    }

    @Test
    fun rotationFailureWhenPreviousIsDirectoryThrowsAndKeepsLatestIntact() {
        val recoveryDir = tempFolder.root.toPath().resolve("recovery")
        val store = SyncRecoveryStore(recoveryDir)
        val json1 = packageJson("保留快照", 100L)
        val json2 = packageJson("新快照", 200L)
        store.saveSnapshot(json1)

        Files.createDirectory(store.previousFile)
        try {
            store.saveSnapshot(json2)
            fail("previous.json 为目录时轮换应失败")
        } catch (e: SyncException) {
            assertFalse(e.message.isNullOrBlank())
            assertTrue(e.message.orEmpty().contains("恢复快照"))
        }

        assertEquals(json1, Files.readString(store.latestFile, StandardCharsets.UTF_8))
        assertTrue(Files.isDirectory(store.previousFile))
        assertEquals(listOf("latest.json", "previous.json"), fileNames(recoveryDir))
        assertEquals(codec.decode(json1), codec.decode(Files.readString(store.latestFile, StandardCharsets.UTF_8)))
    }

    @Test
    fun failureInstallingNewLatestRestoresPreviousSnapshot() {
        val recoveryDir = tempFolder.root.toPath().resolve("recovery")
        val normal = SyncRecoveryStore(recoveryDir)
        val json1 = packageJson("旧 previous", 100L)
        val json2 = packageJson("旧 latest", 200L)
        val json3 = packageJson("待安装新 latest", 300L)
        normal.saveSnapshot(json1)
        normal.saveSnapshot(json2)
        assertEquals(json2, Files.readString(normal.latestFile, StandardCharsets.UTF_8))
        assertEquals(json1, Files.readString(normal.previousFile, StandardCharsets.UTF_8))

        var failedOnce = false
        val failing = SyncRecoveryStore(recoveryDir) { source, target ->
            if (target.fileName.toString() == "latest.json" && !failedOnce) {
                failedOnce = true
                throw java.io.IOException("模拟 latest 替换失败")
            }
            Files.move(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        try {
            failing.saveSnapshot(json3)
            fail("安装新 latest 失败应抛出 SyncException")
        } catch (e: SyncException) {
            assertFalse(e.message.isNullOrBlank())
            assertTrue(e.message.orEmpty().contains("恢复快照"))
        }

        assertEquals(json2, Files.readString(normal.latestFile, StandardCharsets.UTF_8))
        assertEquals(json1, Files.readString(normal.previousFile, StandardCharsets.UTF_8))
        assertEquals(listOf("latest.json", "previous.json"), fileNames(recoveryDir))
    }

    @Test
    fun directoryCreationFailureThrowsSyncException() {
        val recoveryPathAsFile = tempFolder.root.toPath().resolve("recovery-blocked")
        Files.writeString(recoveryPathAsFile, "not a directory", StandardCharsets.UTF_8)
        val store = SyncRecoveryStore(recoveryPathAsFile)
        try {
            store.saveSnapshot(packageJson("失败", 100L))
            fail("目录创建失败应抛出 SyncException")
        } catch (e: SyncException) {
            assertFalse(e.message.isNullOrBlank())
        }
        assertEquals("not a directory", Files.readString(recoveryPathAsFile, StandardCharsets.UTF_8))
    }
}
