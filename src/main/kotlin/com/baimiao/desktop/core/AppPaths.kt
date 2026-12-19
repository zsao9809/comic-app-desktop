package com.baimiao.desktop.core

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Every persistent file lives below [root].
 * Windows: %APPDATA%\Baimiao — macOS: ~/Library/Application Support/Baimiao — Linux: $XDG_DATA_HOME/Baimiao.
 */
data class AppPaths(val root: Path) {
    val databaseFile: Path get() = root.resolve("baimiao.db")
    val downloadsDatabaseFile: Path get() = root.resolve("downloads.db")
    val settingsFile: Path get() = root.resolve("settings.json")
    val downloadsDir: Path get() = root.resolve("downloads")
    val imageCacheDir: Path get() = root.resolve("image-cache")
    val backupsDir: Path get() = root.resolve("backups")
    val logsDir: Path get() = root.resolve("logs")

    fun ensureDirectories() {
        listOf(root, downloadsDir, imageCacheDir, backupsDir, logsDir).forEach { Files.createDirectories(it) }
    }

    companion object {
        fun resolve(): AppPaths {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            val env = System.getenv()
            val base: Path = when {
                os.contains("win") -> {
                    val appData = env["APPDATA"]?.takeIf { it.isNotBlank() }
                    if (appData != null) Paths.get(appData) else Paths.get(System.getProperty("user.home"), "AppData", "Roaming")
                }
                os.contains("mac") || os.contains("darwin") ->
                    Paths.get(System.getProperty("user.home"), "Library", "Application Support")
                else -> {
                    val xdg = env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }
                    if (xdg != null) Paths.get(xdg) else Paths.get(System.getProperty("user.home"), ".local", "share")
                }
            }
            return AppPaths(base.resolve("Baimiao"))
        }
    }
}
