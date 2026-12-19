package com.baimiao.desktop.preview.jm

import org.junit.Assert.assertEquals
import org.junit.Test

class JmCoreStripRulesTest {

    @Test
    fun `old photos need no descrambling and early photos always use ten strips`() {
        assertEquals(0, JmStripRules.stripCount(220_980L, 200_000L, "00002"))
        assertEquals(0, JmStripRules.stripCount(220_980L, JmConstants.SCRAMBLE_220980 - 1, "00001"))
        assertEquals(10, JmStripRules.stripCount(220_980L, 268_849L, "00001"))
        assertEquals(10, JmStripRules.stripCount(220_980L, 220_980L, "00001"))
    }

    @Test
    fun `newer photos derive the strip count from the file name`() {
        assertEquals(2, JmStripRules.stripCount(220_980L, 350_234L, "00001"))
        assertEquals(4, JmStripRules.stripCount(220_980L, 421_926L, "00004"))
        assertEquals(14, JmStripRules.stripCount(220_980L, 500_000L, "00003"))
    }

    @Test
    fun `layout covers every row exactly once`() {
        listOf(12 to 3, 10 to 3, 100 to 10).forEach { (height, count) ->
            val segments = JmStripRules.layout(height, count)
            assertEquals(count, segments.size)
            assertEquals(height, segments.sumOf { it.height })
            assertEquals(
                (0 until height).toList(),
                segments.sortedBy { it.targetTop }
                    .flatMap { (it.targetTop until it.targetTop + it.height).toList() },
            )
            assertEquals(
                (0 until height).toList(),
                segments.sortedBy { it.sourceTop }
                    .flatMap { (it.sourceTop until it.sourceTop + it.height).toList() },
            )
        }
        // Three strips move the bottom slice to the top.
        assertEquals(
            listOf(
                JmStripSegment(sourceTop = 8, targetTop = 0, height = 4),
                JmStripSegment(sourceTop = 4, targetTop = 4, height = 4),
                JmStripSegment(sourceTop = 0, targetTop = 8, height = 4),
            ),
            JmStripRules.layout(12, 3),
        )
    }
}
