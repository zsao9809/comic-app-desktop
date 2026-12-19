package com.baimiao.desktop.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowLifecycleTest {
    @Test
    fun `hides to tray only with active downloads and a working tray`() {
        assertTrue(shouldHideToTrayOnClose(trayAvailable = true, hasActiveDownloads = true, quitting = false))
        assertFalse(shouldHideToTrayOnClose(trayAvailable = false, hasActiveDownloads = true, quitting = false))
        assertFalse(shouldHideToTrayOnClose(trayAvailable = true, hasActiveDownloads = false, quitting = false))
        assertFalse(shouldHideToTrayOnClose(trayAvailable = true, hasActiveDownloads = true, quitting = true))
    }
}
