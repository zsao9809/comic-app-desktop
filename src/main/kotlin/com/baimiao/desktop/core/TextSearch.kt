package com.baimiao.desktop.core

import com.baimiao.desktop.core.model.Chapter
import java.util.Locale

/**
 * 把一段被鼠标选中的文字归一成搜索关键词：
 * - 去掉首尾空白；
 * - 把所有连续空白（空格、Tab、换行、全角空格等，按 [Char.isWhitespace] 判断）折叠成一个 ASCII 空格；
 * - 全空白返回空串；
 * - 按 UTF-16 单元截断到 [maxLength]（默认 60），且不拆开代理对；[maxLength] <= 0 返回空串；
 * - 不改动大小写与标点。
 */
fun normalizeSelectedSearchQuery(raw: String, maxLength: Int = 60): String {
    if (maxLength <= 0) return ""
    val builder = StringBuilder(raw.length)
    var pendingSpace = false
    for (ch in raw) {
        if (ch.isWhitespace()) {
            if (builder.isNotEmpty()) pendingSpace = true
        } else {
            if (pendingSpace) {
                builder.append(' ')
                pendingSpace = false
            }
            builder.append(ch)
        }
    }
    if (builder.isEmpty()) return ""
    if (builder.length <= maxLength) return builder.toString()
    var cutoff = maxLength
    if (Character.isHighSurrogate(builder[cutoff - 1])) {
        cutoff -= 1
    }
    return builder.substring(0, cutoff)
}

/**
 * 归一化作者署名作为搜索词：去首尾空白；空/空白返回 null。
 * 多作者署名（"A / B"、"A, B"、"A、B" 等）完整保留，不拆分。
 */
fun authorSearchQuery(raw: String?): String? =
    raw?.trim()?.takeIf { it.isNotEmpty() }

/**
 * 归一化标签搜索词：去首尾空白、去掉全部前导 '#' 后再去一次首尾空白；空/空白返回 null。
 * 例如 " #奇幻 " -> "奇幻"，"##奇幻" -> "奇幻"，"奇幻#冒险" -> "奇幻#冒险"。
 */
fun normalizeTagQuery(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    val stripped = trimmed.trimStart('#').trim()
    return stripped.takeIf { it.isNotEmpty() }
}

/** 兼容 Android 端命名的小包装，行为与 [authorSearchQuery] 完全一致。 */
object AuthorSearch {
    fun query(raw: String?): String? = authorSearchQuery(raw)
}

const val CHAPTER_PAGE_SIZE_MIN: Int = 5
const val CHAPTER_PAGE_SIZE_MAX: Int = 20

/** 章节分页总页数：每页条数夹取到 5..20，空列表也至少 1 页。 */
fun chapterPageCount(total: Int, pageSize: Int): Int {
    val size = pageSize.coerceIn(CHAPTER_PAGE_SIZE_MIN, CHAPTER_PAGE_SIZE_MAX)
    if (total <= 0) return 1
    return ((total + size - 1) / size).coerceAtLeast(1)
}

/** 章节搜索过滤：空查询匹配全部；否则不区分大小写匹配展示标题、原始标题或话数。 */
fun chapterMatchesQuery(chapter: Chapter, rawQuery: String): Boolean {
    val query = rawQuery.trim()
    if (query.isEmpty()) return true
    if (chapter.displayTitle.contains(query, ignoreCase = true)) return true
    if (chapter.title.contains(query, ignoreCase = true)) return true
    val number = chapter.number?.trim().orEmpty()
    return number.isNotEmpty() && number.contains(query, ignoreCase = true)
}

/** 与发现页一致的千分位计数格式（Locale.CHINA）。 */
fun formatSearchCount(value: Int): String = String.format(Locale.CHINA, "%,d", value)
