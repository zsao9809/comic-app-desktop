package com.baimiao.desktop.data.settings

import com.baimiao.desktop.core.AppInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class SettingsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `defaults match parity settings`() {
        val settings = AppSettings().normalized()
        assertEquals("dongman", settings.defaultSource)
        assertEquals(7, settings.chapterPageSize)
        assertTrue(settings.wifiOnlyDownloads)
        assertFalse(settings.onboardingComplete)
        assertEquals(-1f, settings.reader.brightness, 0f)
    }

    @Test
    fun `brightness normalization follows android contract`() {
        assertEquals(-1f, normalizeReaderBrightness(-1f), 0f)
        assertEquals(-1f, normalizeReaderBrightness(-0.5f), 0f)
        assertEquals(-1f, normalizeReaderBrightness(Float.NaN), 0f)
        assertEquals(-1f, normalizeReaderBrightness(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0f, normalizeReaderBrightness(0f), 0f)
        assertEquals(0.42f, normalizeReaderBrightness(0.42f), 0.0001f)
        assertEquals(1f, normalizeReaderBrightness(3f), 0f)
        assertEquals(0.5f, ReaderSettings(brightness = 0.5f).normalized().brightness, 0.0001f)
    }

    @Test
    fun `page size and concurrency are clamped`() {
        assertEquals(5, AppSettings(chapterPageSize = 1).normalized().chapterPageSize)
        assertEquals(20, AppSettings(chapterPageSize = 99).normalized().chapterPageSize)
        assertEquals(12, AppSettings(chapterPageSize = 12).normalized().chapterPageSize)
        assertEquals(1, AppSettings(downloadConcurrency = 0).normalized().downloadConcurrency)
        assertEquals(4, AppSettings(downloadConcurrency = 9).normalized().downloadConcurrency)
        assertEquals(24, ReaderSettings(pageGapDp = 200).normalized().pageGapDp)
        assertEquals(4, ReaderSettings(preloadPages = 9).normalized().preloadPages)
    }

    @Test
    fun `default source whitelist depends on edition and adult confirmation`() {
        if (AppInfo.isPreview) {
            assertEquals("manhuashe", AppSettings(defaultSource = "manhuashe").normalized().defaultSource)
            assertEquals("zaimanhua", AppSettings(defaultSource = "zaimanhua").normalized().defaultSource)
            assertEquals("copymanga", AppSettings(defaultSource = "copymanga").normalized().defaultSource)
            assertEquals("demo", AppSettings(defaultSource = "demo").normalized().defaultSource)
            // Adult source requires explicit confirmation.
            assertEquals("dongman", AppSettings(defaultSource = "jmcomic").normalized().defaultSource)
            val confirmed = AppSettings(
                defaultSource = "jmcomic",
                confirmedAdultSourceIds = setOf("jmcomic"),
            ).normalized()
            assertEquals("jmcomic", confirmed.defaultSource)
            assertTrue("jmcomic" in confirmed.confirmedAdultSourceIds)
        } else {
            assertEquals("dongman", AppSettings(defaultSource = "manhuashe").normalized().defaultSource)
            assertEquals("dongman", AppSettings(defaultSource = "jmcomic").normalized().defaultSource)
            assertEquals("dongman", AppSettings(defaultSource = "demo").normalized().defaultSource)
            val confirmed = AppSettings(
                defaultSource = "jmcomic",
                confirmedAdultSourceIds = setOf("jmcomic"),
            ).normalized()
            assertEquals("dongman", confirmed.defaultSource)
            assertTrue(confirmed.confirmedAdultSourceIds.isEmpty())
        }
        assertEquals("mangadex", AppSettings(defaultSource = "mangadex").normalized().defaultSource)
        assertEquals("dongman", AppSettings(defaultSource = "unknown").normalized().defaultSource)
        assertEquals("dongman", AppSettings(defaultSource = "  ").normalized().defaultSource)
    }

    @Test
    fun `settings store persists new fields and falls back on corrupt json`() {
        val file = tempFolder.newFolder("settings").toPath().resolve("settings.json")
        val store = SettingsStore(file)
        store.update {
            it.copy(
                theme = ThemeMode.DARK,
                onboardingComplete = true,
                wifiOnlyDownloads = false,
                chapterPageSize = 13,
                reader = it.reader.copy(mode = ReaderMode.PAGED, brightness = 0.3f),
            )
        }
        val reloaded = SettingsStore(file).current
        assertEquals(ThemeMode.DARK, reloaded.theme)
        assertTrue(reloaded.onboardingComplete)
        assertFalse(reloaded.wifiOnlyDownloads)
        assertEquals(13, reloaded.chapterPageSize)
        assertEquals(ReaderMode.PAGED, reloaded.reader.mode)
        assertEquals(0.3f, reloaded.reader.brightness, 0.0001f)

        Files.writeString(file, "{corrupt")
        val fallback = SettingsStore(file).current
        assertEquals(AppSettings().normalized(), fallback)
    }

    @Test
    fun `window settings keep defaults and normalize to lowered minimum`() {
        val defaults = WindowSettings()
        assertEquals(1240, defaults.widthDp)
        assertEquals(840, defaults.heightDp)
        assertNull(defaults.x)
        assertNull(defaults.y)
        assertFalse(defaults.maximized)
        assertEquals(860, AppSettings.MIN_WINDOW_WIDTH)
        assertEquals(560, AppSettings.MIN_WINDOW_HEIGHT)

        val tiny = AppSettings(
            window = WindowSettings(widthDp = 100, heightDp = 100, x = 30, y = 40, maximized = true),
        ).normalized().window
        assertEquals(860, tiny.widthDp)
        assertEquals(560, tiny.heightDp)
        assertEquals(30, tiny.x)
        assertEquals(40, tiny.y)
        assertTrue(tiny.maximized)

        val large = AppSettings(window = WindowSettings(widthDp = 9000, heightDp = 5000)).normalized().window
        assertEquals(6000, large.widthDp)
        assertEquals(4000, large.heightDp)
    }

    @Test
    fun `window settings persist floating bounds and maximized flag`() {
        val file = tempFolder.newFolder("window-settings").toPath().resolve("settings.json")
        val store = SettingsStore(file)
        store.update {
            it.copy(window = WindowSettings(widthDp = 1100, heightDp = 720, x = -1500, y = 120, maximized = true))
        }
        val reloaded = SettingsStore(file).current.window
        assertEquals(WindowSettings(widthDp = 1100, heightDp = 720, x = -1500, y = 120, maximized = true), reloaded)
    }

    @Test
    fun `old settings json without new fields loads with defaults`() {
        val file = tempFolder.newFolder("old-settings").toPath().resolve("settings.json")
        Files.writeString(
            file,
            """{"theme":"LIGHT","defaultSource":"mangadex","reader":{"mode":"PAGED","direction":"LTR","background":"PAPER","imageFit":"WIDTH","pageGapDp":8,"keepAwake":true,"dataSaver":false,"showPageNumber":true,"preloadPages":3},"downloadConcurrency":3}""",
        )
        val loaded = SettingsStore(file).current
        assertEquals(ThemeMode.LIGHT, loaded.theme)
        assertEquals("mangadex", loaded.defaultSource)
        assertEquals(-1f, loaded.reader.brightness, 0f)
        assertEquals(7, loaded.chapterPageSize)
        assertTrue(loaded.wifiOnlyDownloads)
        assertFalse(loaded.onboardingComplete)
        assertEquals(3, loaded.downloadConcurrency)
    }
}
