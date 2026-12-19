package com.baimiao.desktop.core

import java.awt.Desktop
import java.net.URI

/** Opens external links in the system browser; failures are reported as false so callers can show a message. */
object ExternalLinks {
    fun open(url: String): Boolean {
        val cleaned = url.trim()
        if (cleaned.isEmpty()) return false
        return try {
            if (!Desktop.isDesktopSupported()) return false
            val desktop = Desktop.getDesktop()
            if (!desktop.isSupported(Desktop.Action.BROWSE)) return false
            desktop.browse(URI(cleaned))
            true
        } catch (_: Throwable) {
            false
        }
    }
}
