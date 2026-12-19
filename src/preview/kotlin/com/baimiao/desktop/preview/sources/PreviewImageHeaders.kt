package com.baimiao.desktop.preview.sources

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Image request headers required by preview-only CDNs.
 * Manhuashe image hosts under `5um.net` require the site Referer; all other URLs get no extra headers.
 */
object PreviewImageHeaders {
    const val DEFAULT_MANHUASHE_BASE_URL = "https://www.311s.com"
    private const val MANHUASHE_CDN_SUFFIX = "5um.net"

    @Volatile
    var manhuasheBaseUrl: String = "$DEFAULT_MANHUASHE_BASE_URL/"
        set(value) {
            val trimmed = value.trim().trimEnd('/')
            field = if (trimmed.isEmpty()) "$DEFAULT_MANHUASHE_BASE_URL/" else "$trimmed/"
        }

    fun forUrl(url: String): Map<String, String> {
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return emptyMap()
        val isManhuasheCdn = host == MANHUASHE_CDN_SUFFIX || host.endsWith(".$MANHUASHE_CDN_SUFFIX")
        if (!isManhuasheCdn) return emptyMap()
        return mapOf("Referer" to manhuasheBaseUrl)
    }
}
