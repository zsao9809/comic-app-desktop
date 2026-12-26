package com.baimiao.desktop.data.source

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Shared URL normalization for upstream sources; rejects non-HTTP(S) image schemes. */
internal object SourceUrl {
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    fun resolveImage(raw: String?, baseUrl: String, upgradeHttp: Boolean = true): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.startsWith("?") || value.startsWith("#")) return null

        val schemeMatch = SCHEME.find(value)
        if (schemeMatch != null) {
            val scheme = schemeMatch.value.dropLast(1).lowercase()
            if (scheme != "http" && scheme != "https") return null
            val normalized = if (upgradeHttp && scheme == "http") {
                "https:" + value.substring(schemeMatch.value.length)
            } else {
                value
            }
            return normalized.toHttpUrlOrNull()?.toString()
        }

        if (value.startsWith("//")) {
            return "https:$value".toHttpUrlOrNull()?.toString()
        }

        val base = baseUrl.trim().let { if (it.endsWith("/")) it else "$it/" }
        val baseHttp = base.toHttpUrlOrNull() ?: return null
        return baseHttp.resolve(value)?.toString()
    }
}
