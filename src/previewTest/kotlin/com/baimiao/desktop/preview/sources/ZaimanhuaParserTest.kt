package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaimanhuaParserTest {
    private val parser = ZaimanhuaParser()

    @Test
    fun `list parsing merges sources dedupes and preserves total`() {
        val body = """
            {
              "errno": 0,
              "data": {
                "comicList": [
                  {
                    "id": 42,
                    "name": "星海",
                    "authors": "作者甲",
                    "types": "奇幻,冒险",
                    "status": "连载中",
                    "cover": "https://images.zaimanhua.com/42.png",
                    "last_updatetime": 1700000000,
                    "last_update_chapter_name": "第28话"
                  }
                ],
                "list": [
                  {
                    "id": 42,
                    "comic_id": 42,
                    "title": "重复",
                    "name": "重复"
                  },
                  {
                    "id": 43,
                    "comic_id": 0,
                    "title": "夜航",
                    "authors": "作者乙",
                    "types": "悬疑",
                    "status": "已完结",
                    "cover": "https://images.zaimanhua.com/43.png",
                    "last_updatetime": 1700000100,
                    "last_name": "第8话"
                  }
                ],
                "total": 57
              }
            }
        """.trimIndent()

        val page = parser.parseListPage(body)
        val items = parser.parseList(body)

        assertEquals(57, page.total)
        assertEquals(3, page.rawCount)
        assertEquals(listOf("42", "43"), page.items.map { it.id })
        assertEquals(items, page.items)
        val first = items.first()
        assertEquals("星海", first.title)
        assertEquals("作者甲", first.author)
        assertEquals(listOf("奇幻", "冒险"), first.tags)
        assertEquals(PublicationStatus.ONGOING, first.status)
        assertEquals("第28话", first.latestChapter)
        assertEquals("https://images.zaimanhua.com/42.png", first.coverUrl)
        assertEquals(1_700_000_000_000L, first.updatedAt)
        assertEquals(PublicationStatus.COMPLETED, items.last().status)
        assertEquals("第8话", items.last().latestChapter)
        assertEquals("悬疑", items.last().tags.single())

        assertThrows(SourceException.Parse::class.java) {
            parser.parseListPage("""{"errno":0}""")
        }
        val nullTail = parser.parseListPage(
            """{"errno":0,"errmsg":"","data":{"comicList":null,"totalNum":19}}""",
        )
        assertTrue(nullTail.items.isEmpty())
        assertEquals(19, nullTail.total)
        assertEquals(0, nullTail.rawCount)

        val emptyData = parser.parseListPage("""{"errno":0,"data":{}}""")
        assertTrue(emptyData.items.isEmpty())
        assertEquals(null, emptyData.total)
    }

    @Test
    fun `list errno nullable tails and url normalization map as expected`() {
        assertThrows(SourceException.NotFound::class.java) {
            parser.parseList("""{"errno":2,"errmsg":"gone"}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseList("""{"errno":500,"errmsg":"boom"}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseList("""{"errno":0,"data":null}""")
        }
        assertThrows(SourceException.RateLimited::class.java) {
            parser.parseList("""{"errno":429,"errmsg":"slow"}""")
        }

        val raw = parser.parseListPage(
            """
            {"errno":0,"data":{"list":[
              {"id":1,"title":"星海","cover":"//images.zaimanhua.com/1.png"},
              {"id":0,"title":"无效"},
              {"id":2,"title":"夜航","cover":"/covers/2.png"}
            ]}}
            """.trimIndent(),
        )
        assertEquals(2, raw.items.size)
        assertEquals(3, raw.rawCount)
        assertEquals("https://images.zaimanhua.com/1.png", raw.items[0].coverUrl)
        assertEquals("https://www.zaimanhua.com/covers/2.png", raw.items[1].coverUrl)
    }

    @Test
    fun `detail maps metadata chapter groups and display titles`() {
        val page = parser.parseDetail(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "id": 42,
                  "title": "星海",
                  "cover": "https://images.zaimanhua.com/42.png",
                  "description": "一段故事",
                  "types": [{"tag_name": "奇幻"}, {"tag_name": "冒险"}],
                  "status": [{"tag_name": "连载中"}],
                  "authors": [{"tag_name": "作者甲"}],
                  "last_update_chapter_name": "第2话",
                  "last_updatetime": 1700000000,
                  "chapters": [
                    {
                      "title": "连载",
                      "data": [
                        {"chapter_id": 101, "chapter_name": "第2话 夜航", "chapter_title": "2话"},
                        {"chapter_id": 100, "chapter_name": "第1话 启程", "chapter_title": "1话"},
                        {"chapter_id": 100, "chapter_name": "重复章节"}
                      ]
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
            mangaId = "42",
        )

        assertEquals("星海", page.manga.title)
        assertEquals("作者甲", page.manga.author)
        assertEquals("一段故事", page.manga.description)
        assertEquals(listOf("奇幻", "冒险"), page.manga.tags)
        assertEquals(PublicationStatus.ONGOING, page.manga.status)
        assertEquals("第2话", page.manga.latestChapter)
        assertEquals("https://images.zaimanhua.com/42.png", page.manga.coverUrl)
        assertEquals(1_700_000_000_000L, page.manga.updatedAt)
        assertEquals("42", page.manga.id)
        assertEquals(listOf("42:101", "42:100"), page.chapters.map { it.id })
        assertEquals(listOf("2", "1"), page.chapters.map { it.number })
        assertEquals("第2话 夜航", page.chapters.first().displayTitle)
        assertEquals("42", page.chapters.first().mangaId)
    }

    @Test
    fun `detail filters unreadable chapters and normalizes protocol relative cover`() {
        val page = parser.parseDetail(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "id": 42,
                  "title": "星海",
                  "cover": "//images.zaimanhua.com/42.png",
                  "chapters": [
                    {
                      "title": "连载",
                      "data": [
                        {"chapter_id": 101, "chapter_name": "第2话 夜航", "canRead": true},
                        {"chapter_id": 100, "chapter_name": "第1话 启程", "canRead": false},
                        {"chapter_id": 99, "chapter_name": "第3话 待定"}
                      ]
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
            mangaId = "42",
        )

        assertEquals("https://images.zaimanhua.com/42.png", page.manga.coverUrl)
        assertEquals(listOf("42:101", "42:99"), page.chapters.map { it.id })
    }

    @Test
    fun `detail null group data and missing optional fields map empty safely`() {
        val page = parser.parseDetail(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "id": 42,
                  "title": "星海",
                  "types": null,
                  "status": null,
                  "authors": null,
                  "chapters": [
                    {"title": "连载", "data": null}
                  ]
                }
              }
            }
            """.trimIndent(),
            mangaId = "42",
        )

        assertTrue(page.chapters.isEmpty())
        assertEquals("星海", page.manga.title)
        assertEquals(PublicationStatus.UNKNOWN, page.manga.status)
        assertTrue(page.manga.tags.isEmpty())
        assertEquals(null, page.manga.author)
        assertEquals(null, page.manga.description)
        assertEquals(null, page.manga.updatedAt)
    }

    @Test
    fun `detail pages and malformed payload errors map to source exceptions`() {
        assertThrows(SourceException.NotFound::class.java) {
            parser.parseDetail(
                """{"errno": 2, "errmsg": "漫画不存在或已被删除", "data": {}}""",
                mangaId = "42",
            )
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseDetail("""{"errno": 500, "errmsg": "boom"}""", mangaId = "42")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseDetail("""{"errno": 0, "data": {}}""", mangaId = "42")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseDetail("""{"errno": 0}""", mangaId = "42")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseDetail("""{not-json""", mangaId = "42")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseList("""{"errno": 1, "errmsg": "bad"}""")
        }

        val hdPages = parser.parsePages(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "page_url": ["https://images.zaimanhua.com/sd/1.jpg"],
                  "page_url_hd": ["https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"]
                }
              }
            }
            """.trimIndent(),
        )
        assertEquals(
            listOf("https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"),
            hdPages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1), hdPages.map { it.index })

        val sdFallback = parser.parsePages(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "page_url": ["https://images.zaimanhua.com/sd/1.jpg"],
                  "page_url_hd": ["", "  "]
                }
              }
            }
            """.trimIndent(),
        )
        assertEquals(listOf("https://images.zaimanhua.com/sd/1.jpg"), sdFallback.map { it.imageUrl })

        assertTrue(parser.parsePages("""{"errno":0,"data":{"data":{}}}""").isEmpty())
        assertThrows(SourceException.Parse::class.java) {
            parser.parsePages("""{"errno":0}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parsePages("""{"errno":0,"data":{}}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parsePages("""{"errno":0,"data":{"data":null}}""")
        }
        assertThrows(SourceException.NotFound::class.java) {
            parser.parsePages("""{"errno":2,"errmsg":"gone"}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parsePages("""{bad""")
        }
    }

    @Test
    fun `pages normalize protocol relative and relative urls preserving order and dedupe`() {
        val pages = parser.parsePages(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "page_url": [],
                  "page_url_hd": [
                    "//images.zaimanhua.com/hd/1.jpg",
                    "/hd/2.jpg",
                    "https://images.zaimanhua.com/hd/3.jpg",
                    "/hd/4.jpg",
                    "/hd/4.jpg"
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                "https://images.zaimanhua.com/hd/1.jpg",
                "https://www.zaimanhua.com/hd/2.jpg",
                "https://images.zaimanhua.com/hd/3.jpg",
                "https://www.zaimanhua.com/hd/4.jpg",
            ),
            pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1, 2, 3), pages.map { it.index })
    }
}
