package com.baimiao.desktop.data.settings

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

@Serializable
enum class ReaderMode(val label: String) {
    VERTICAL("纵向连续"),
    PAGED("左右翻页"),
}

@Serializable
enum class ReadingDirection(val label: String) {
    LTR("从左到右"),
    RTL("从右到左"),
}

@Serializable
enum class ReaderBackground(val label: String) {
    PAPER("纸色"),
    NIGHT("夜色"),
    BLACK("纯黑"),
}

@Serializable
enum class ImageFit(val label: String) {
    WIDTH("适配宽度"),
    HEIGHT("适配高度"),
    ORIGINAL("原始尺寸"),
}

@Serializable
data class ReaderSettings(
    val mode: ReaderMode = ReaderMode.VERTICAL,
    val direction: ReadingDirection = ReadingDirection.LTR,
    val background: ReaderBackground = ReaderBackground.NIGHT,
    val imageFit: ImageFit = ImageFit.WIDTH,
    val pageGapDp: Int = 0,
    val keepAwake: Boolean = true,
    val dataSaver: Boolean = false,
    val showPageNumber: Boolean = true,
    val preloadPages: Int = 2,
) {
    fun normalized(): ReaderSettings = copy(
        pageGapDp = pageGapDp.coerceIn(0, 24),
        preloadPages = preloadPages.coerceIn(0, 4),
    )
}

@Serializable
data class WindowSettings(
    val widthDp: Int = 1240,
    val heightDp: Int = 840,
    val x: Int? = null,
    val y: Int? = null,
    val maximized: Boolean = false,
)

@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val defaultSource: String = "dongman",
    val reader: ReaderSettings = ReaderSettings(),
    val downloadConcurrency: Int = 2,
    val window: WindowSettings = WindowSettings(),
    val compactCovers: Boolean = false,
) {
    fun normalized(): AppSettings = copy(
        reader = reader.normalized(),
        downloadConcurrency = downloadConcurrency.coerceIn(1, 4),
        defaultSource = defaultSource.takeIf { it == "dongman" || it == "mangadex" } ?: "dongman",
        window = window.copy(
            widthDp = window.widthDp.coerceIn(MIN_WINDOW_WIDTH, 6000),
            heightDp = window.heightDp.coerceIn(MIN_WINDOW_HEIGHT, 4000),
        ),
    )

    companion object {
        const val MIN_WINDOW_WIDTH = 960
        const val MIN_WINDOW_HEIGHT = 640
    }
}

/**
 * Local JSON settings store. Writes are atomic (temp file + atomic replace) and serialized.
 */
class SettingsStore(
    private val file: Path,
    private val json: Json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    },
) {
    private val lock = Any()
    private val _state: MutableStateFlow<AppSettings>
    val state: StateFlow<AppSettings>

    init {
        file.parent?.let { Files.createDirectories(it) }
        _state = MutableStateFlow(loadFromDisk())
        state = _state.asStateFlow()
    }

    val current: AppSettings get() = _state.value

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        synchronized(lock) {
            val next = transform(_state.value).normalized()
            if (next != _state.value) {
                persist(next)
                _state.value = next
            }
            return next
        }
    }

    fun replace(settings: AppSettings): AppSettings = update { settings.normalized() }

    /** Synchronous load used before the first composition so dark mode never flashes light. */
    private fun loadFromDisk(): AppSettings {
        if (!Files.exists(file)) return AppSettings().normalized()
        return runCatching {
            val text = Files.readString(file, StandardCharsets.UTF_8)
            json.decodeFromString(AppSettings.serializer(), text).normalized()
        }.getOrElse { AppSettings().normalized() }
    }

    private fun persist(settings: AppSettings) {
        file.parent?.let { Files.createDirectories(it) }
        val temp = file.resolveSibling(file.fileName.toString() + ".tmp")
        val bytes = json.encodeToString(AppSettings.serializer(), settings).toByteArray(StandardCharsets.UTF_8)
        Files.write(temp, bytes)
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
