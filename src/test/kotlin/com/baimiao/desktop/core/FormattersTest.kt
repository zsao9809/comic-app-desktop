package com.baimiao.desktop.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Date/time helpers are asserted using values built in the JVM default zone so the tests
 * stay deterministic regardless of the machine timezone.
 */
class FormattersTest {
    private val zone: ZoneId = ZoneId.systemDefault()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun dateTimeCnUsesRelativeLabelsForTodayAndYesterday() {
        val now = at(2026, 6, 15, 20, 0)
        assertEquals("今天 09:05", Formatters.dateTimeCn(at(2026, 6, 15, 9, 5), now))
        assertEquals("昨天 23:59", Formatters.dateTimeCn(at(2026, 6, 14, 23, 59), now))
        assertEquals("2026 年 6 月 13 日 08:07", Formatters.dateTimeCn(at(2026, 6, 13, 8, 7), now))
        assertEquals("2025 年 12 月 31 日 23:59", Formatters.dateTimeCn(at(2025, 12, 31, 23, 59), now))
    }

    @Test
    fun dateTimeCnFormatsFutureDatesAbsolutely() {
        val now = at(2026, 6, 15, 20, 0)
        assertEquals("2026 年 6 月 16 日 12:01", Formatters.dateTimeCn(at(2026, 6, 16, 12, 1), now))
    }

    @Test
    fun historyClockTimeOmitsDayLabelAlreadyShownByGroupHeading() {
        val now = at(2026, 6, 15, 20, 0)
        val today = at(2026, 6, 15, 9, 5)
        val yesterday = at(2026, 6, 14, 23, 59)
        val older = at(2026, 6, 13, 8, 7)
        assertEquals("今天", Formatters.dayGroup(today, now))
        assertEquals("昨天", Formatters.dayGroup(yesterday, now))
        assertEquals("6 月 13 日", Formatters.dayGroup(older, now))
        assertEquals("09:05", Formatters.historyClockTime(today))
        assertEquals("23:59", Formatters.historyClockTime(yesterday))
        assertEquals("08:07", Formatters.historyClockTime(older))
    }

    @Test
    fun existingHistoryAndDateTimeHelpersStayCompatible() {
        val now = at(2026, 6, 15, 20, 0)
        val today = at(2026, 6, 15, 9, 5)
        val yesterday = at(2026, 6, 14, 23, 59)
        val older = at(2026, 6, 13, 8, 7)
        val previousYear = at(2025, 12, 31, 23, 59)
        assertEquals("今天 09:05", Formatters.historyTime(today, now))
        assertEquals("昨天 23:59", Formatters.historyTime(yesterday, now))
        assertEquals("6 月 13 日", Formatters.historyTime(older, now))
        assertEquals("2025 年 12 月 31 日", Formatters.historyTime(previousYear, now))
        assertEquals("2026-06-15 09:05", Formatters.dateTime(today))
        assertEquals("09:05", Formatters.time(today))
    }
}
