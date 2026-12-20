package com.baimiao.desktop.data.settings

import com.baimiao.desktop.core.AppInfo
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

/** Matches Android: -1 = follow system, otherwise 0..1 custom brightness. */
fun normalizeReaderBrightness(value: Float): Float =
    if (value.isNaN() || value < 0f) -1f else value.coerceIn(0f, 1f)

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
    val brightness: Float = -1f,
) {
    fun normalized(): ReaderSettings = copy(
        pageGapDp = pageGapDp.coerceIn(0, 24),
        preloadPages = preloadPages.coerceIn(0, 4),
        brightness = normalizeReaderBrightness(brightness),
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
    val onboardingComplete: Boolean = false,
    val wifiOnlyDownloads: Boolean = true,
    val chapterPageSize: Int = 7,
    val confirmedAdultSourceIds: Set<String> = emptySet(),
    val lastUpdateCheck: Long = 0L,
) {
    fun normalized(): AppSettings {
        val confirmed = confirmedAdultSourceIds.filterTo(linkedSetOf()) { AppInfo.isPreview && it in PREVIEW_SOURCE_IDS }
        val normalizedSource = normalizeDefaultSource(defaultSource).let { source ->
            // The adult preview source may only stay selected after explicit age confirmation.
            if (source == "jmcomic" && source !in confirmed) "dongman" else source
        }
        return copy(
            reader = reader.normalized(),
            downloadConcurrency = downloadConcurrency.coerceIn(1, 4),
            defaultSource = normalizedSource,
            window = window.copy(
                widthDp = window.widthDp.coerceIn(MIN_WINDOW_WIDTH, 6000),
                heightDp = window.heightDp.coerceIn(MIN_WINDOW_HEIGHT, 4000),
            ),
            chapterPageSize = chapterPageSize.coerceIn(MIN_CHAPTER_PAGE_SIZE, MAX_CHAPTER_PAGE_SIZE),
            confirmedAdultSourceIds = confirmed,
            lastUpdateCheck = lastUpdateCheck.coerceAtLeast(0L),
        )
    }

    companion object {
        const val MIN_WINDOW_WIDTH = 860
        const val MIN_WINDOW_HEIGHT = 560
        const val MIN_CHAPTER_PAGE_SIZE = 5
        const val MAX_CHAPTER_PAGE_SIZE = 20
        const val RELEASE_SOURCE_IDS = "dongman"
        val OFFICIAL_SOURCE_IDS: Set<String> = linkedSetOf("dongman", "mangadex")
        val PREVIEW_SOURCE_IDS: Set<String> = linkedSetOf("manhuashe", "zaimanhua", "copymanga", "jmcomic", "demo")

        fun allowedSourceIds(previewEdition: Boolean = AppInfo.isPreview): Set<String> = buildSet {
            addAll(OFFICIAL_SOURCE_IDS)
            if (previewEdition) addAll(PREVIEW_SOURCE_IDS)
        }

        fun normalizeDefaultSource(value: String, previewEdition: Boolean = AppInfo.isPreview): String =
            value.trim().takeIf { it in allowedSourceIds(previewEdition) } ?: "dongman"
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
