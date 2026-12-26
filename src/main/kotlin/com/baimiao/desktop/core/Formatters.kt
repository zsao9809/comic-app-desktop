package com.baimiao.desktop.core

import com.baimiao.desktop.core.model.Chapter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Formatters {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)
    private val timeOnly = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val monthDay = DateTimeFormatter.ofPattern("M 月 d 日", Locale.CHINA)
    private val fullDate = DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日", Locale.CHINA)

    fun bytes(value: Long): String {
        val safe = value.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun dateTime(epochMillis: Long): String =
        runCatching { Instant.ofEpochMilli(epochMillis).atZone(zone).format(dateTime) }.getOrDefault("—")

    /**
     * Relative timestamp for status lines such as the last update check:
     * "今天 HH:mm" / "昨天 HH:mm" within the last two days, otherwise "yyyy 年 M 月 d 日 HH:mm".
     */
    fun dateTimeCn(epochMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val zoned = runCatching { Instant.ofEpochMilli(epochMillis).atZone(zone) }.getOrNull() ?: return "—"
        val today = runCatching { Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate() }.getOrNull() ?: return "—"
        val date = zoned.toLocalDate()
        val clock = zoned.format(timeOnly)
        return when (date) {
            today -> "今天 $clock"
            today.minusDays(1) -> "昨天 $clock"
            else -> "${date.format(fullDate)} $clock"
        }
    }

    fun time(epochMillis: Long): String =
        runCatching { Instant.ofEpochMilli(epochMillis).atZone(zone).format(timeOnly) }.getOrDefault("—")

    fun dayGroup(epochMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val date = runCatching { Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate() }.getOrNull() ?: return "更早"
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val yesterday = today.minusDays(1)
        return when (date) {
            today -> "今天"
            yesterday -> "昨天"
            else -> if (date.year == today.year) date.format(monthDay) else date.format(fullDate)
        }
    }

    fun historyTime(epochMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val group = dayGroup(epochMillis, nowMillis)
        return when (group) {
            "今天", "昨天" -> "$group ${time(epochMillis)}"
            else -> group
        }
    }

    /**
     * Clock-only label for history rows: the 今天/昨天/date group heading already carries the day,
     * so repeating "今天 HH:mm" or the date on every row is redundant.
     */
    fun historyClockTime(epochMillis: Long): String = time(epochMillis)

    fun pageLabel(pageIndex: Int, pageCount: Int): String {
        val total = pageCount.coerceAtLeast(1)
        val current = pageIndex.coerceIn(0, total - 1) + 1
        return "第 $current 页 / 共 ${pageCount.coerceAtLeast(0)} 页"
    }

    fun chapterLabel(title: String, number: String?): String =
        Chapter(
            sourceId = "",
            id = "",
            mangaId = "",
            title = title,
            number = number,
        ).displayTitle

    fun percent(completed: Int, total: Int): Float =
        if (total <= 0) 0f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

fun LocalDate.daysUntil(other: LocalDate): Long = java.time.temporal.ChronoUnit.DAYS.between(this, other)
