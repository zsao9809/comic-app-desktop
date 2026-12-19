package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.SourceException
import java.net.URLEncoder

internal const val PREVIEW_SOURCE_NOTE = "预览源 · 非官方公开页面/API · 仅个人使用，正式版不包含"
internal const val PREVIEW_ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9"

internal val NUMERIC_ID = Regex("""^\d+$""")

internal fun encodeQueryComponent(value: String): String =
    URLEncoder.encode(value, "UTF-8").replace("+", "%20")

/**
 * Validates a URL path segment against traversal/invalid characters and percent-encodes it.
 * Returns null when the value must not be placed in a path segment.
 */
internal fun encodePathSegment(raw: String): String? {
    if (raw.isEmpty() || raw == "." || raw == "..") return null
    val invalid = raw.any { ch ->
        ch == '/' || ch == '\\' || ch == '?' || ch == '#' || ch == '%' ||
            ch.isWhitespace() || ch.isISOControl()
    }
    if (invalid) return null
    return encodeQueryComponent(raw)
}

internal fun requireNumericId(raw: String): String {
    if (!NUMERIC_ID.matches(raw)) throw SourceException.NotFound()
    return raw
}
