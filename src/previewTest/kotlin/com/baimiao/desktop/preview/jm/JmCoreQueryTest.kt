package com.baimiao.desktop.preview.jm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JmCoreQueryTest {

    @Test
    fun `extracts ids from pasted album and photo links only`() {
        assertEquals("350234", JmQuery.parseLinkedAlbumId("https://18comic.vip/album/350234/"))
        assertEquals("412038", JmQuery.parseLinkedAlbumId("https://18comic.vip/photo/412038?foo=bar"))
        assertEquals("412038", JmQuery.parseLinkedAlbumId("https://example.com/album/?id=412038"))
        assertEquals("350234", JmQuery.parseLinkedAlbumId("  HTTPS://18COMIC.VIP/ALBUM/350234/  "))

        assertNull(JmQuery.parseLinkedAlbumId("350234"))
        assertNull(JmQuery.parseLinkedAlbumId("JM350234"))
        assertNull(JmQuery.parseLinkedAlbumId("中文"))
        assertNull(JmQuery.parseLinkedAlbumId(""))
        assertNull(JmQuery.parseLinkedAlbumId("https://example.com/album/not-a-number"))
    }

    @Test
    fun `reads redirect aid from search responses`() {
        val json = Json.parseToJsonElement(
            """{"total":1,"redirect_aid":"350234","content":[]}""",
        ).jsonObject
        assertEquals("350234", JmQuery.redirectAlbumId(json))

        val blank = Json.parseToJsonElement(
            """{"total":0,"redirect_aid":"","content":[]}""",
        ).jsonObject
        assertNull(JmQuery.redirectAlbumId(blank))

        val zero = Json.parseToJsonElement(
            """{"total":0,"redirect_aid":"0","content":[]}""",
        ).jsonObject
        assertNull(JmQuery.redirectAlbumId(zero))
    }
}
