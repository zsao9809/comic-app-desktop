package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.PublicationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DongmanParserTest {

    @Test
    fun `search response maps catalog metadata`() {
        val json = """
            {"total":2,"titleList":[
              {"titleNo":42,"title":"星海","writingAuthorName":"作者甲","thumbnailMobile":"/cover-a.jpg",
               "synopsis":"简介","serviceStatus":"SERVICE","totalServiceEpisodeCount":12,
               "lastEpisodeRegisterYmdt":1700000000000,"genreNew":{"gnName":"奇幻"}},
              {"titleNo":43,"title":"纸城","pictureAuthorName":"作者乙","thumbnailMobile":"//cdn.example/b.jpg",
               "shortSynopsis":"短简介","serviceStatus":"COMPLETE","totalServiceEpisodeCount":0}
            ]}
        """.trimIndent()
        val page = DongmanParser.parseSearch(json)
        assertEquals(2, page.total)
        assertEquals(listOf("42", "43"), page.items.map { it.id })
        val first = page.items.first()
        assertEquals("星海", first.title)
        assertEquals("作者甲", first.author)
        assertEquals("https://cdn.dongmanmanhua.cn/cover-a.jpg", first.coverUrl)
        assertEquals(listOf("奇幻"), first.tags)
        assertEquals(PublicationStatus.ONGOING, first.status)
        assertEquals("第 12 话", first.latestChapter)
        assertNull(page.items.last().latestChapter)
        assertEquals(PublicationStatus.COMPLETED, page.items.last().status)
        assertEquals("作者乙", page.items.last().author)
        assertEquals("https://cdn.example/b.jpg", page.items.last().coverUrl)
    }

    @Test
    fun `ranking cards map title cover genre status and dedupe`() {
        val html = """
            <ul>
              <li data-title-no="42"><a>
                <div class="subj"><span class="ellipsis">星海</span></div>
                <img src="//cdn.example/cover-a.jpg">
                <span class="genre">奇幻 搞笑/冒险、日常</span>
                <span class="ico_complete_cn"></span>
              </a></li>
              <li data-title-no="42"><a><div class="subj">重复条目</div></a></li>
              <li data-title-no="43"><a>
                <div class="subj"><span class="ellipsis">纸城</span></div>
                <img src="/b.jpg">
                <span class="genre">剧情</span>
                <span class="ico_hiatus_cn"></span>
              </a></li>
              <li data-title-no=""><a><div class="subj">无效</div></a></li>
            </ul>
        """.trimIndent()
        val items = DongmanParser.parseCards(html)
        assertEquals(listOf("42", "43"), items.map { it.id })
        assertEquals("星海", items.first().title)
        assertEquals("https://cdn.example/cover-a.jpg", items.first().coverUrl)
        assertEquals(listOf("奇幻", "搞笑", "冒险", "日常"), items.first().tags)
        assertEquals(PublicationStatus.COMPLETED, items.first().status)
        assertEquals("https://cdn.dongmanmanhua.cn/b.jpg", items.last().coverUrl)
        assertEquals(PublicationStatus.HIATUS, items.last().status)
    }

    @Test
    fun `manga page maps details and complete chapter list`() {
        val html = """
            <html><head>
              <meta property="og:title" content="忽略标题_咚漫">
              <meta property="og:image" content="http://cdn-sns.dongmanmanhua.cn/cover.jpg">
              <meta property="og:description" content="一个关于星海的故事。">
              <meta property="com-dongman:webtoon:author" content="作者乙">
            </head><body>
              <h1 class="subj">星海</h1>
              <h2 class="genre">奇幻 / 冒险</h2>
              <div class="detail_info"><img src="/fallback.jpg"></div>
              <a class="workEpisodeListItem" data-episodeNo="1"><span class="sub_title"><span class="ellipsis">第一话 启程</span></span></a>
              <a class="workEpisodeListItem" data-episodeNo="2"><span class="sub_title"><span class="ellipsis">第二话 夜航</span></span></a>
              <a class="workEpisodeListItem" data-episodeNo="2"><span class="sub_title">重复</span></a>
            </body></html>
        """.trimIndent()
        val detail = DongmanParser.parseMangaPage(html, "42")
        assertEquals("星海", detail.comic.title)
        assertEquals("作者乙", detail.comic.author)
        assertEquals("一个关于星海的故事。", detail.comic.description)
        assertEquals("https://cdn-sns.dongmanmanhua.cn/cover.jpg", detail.comic.coverUrl)
        assertEquals(listOf("奇幻", "冒险"), detail.comic.tags)
        assertEquals("第 2 话", detail.comic.latestChapter)
        assertEquals(listOf("42:1", "42:2"), detail.chapters.map { it.id })
        assertEquals(listOf("第一话 启程", "第二话 夜航"), detail.chapters.map { it.title })
        assertEquals(listOf("1", "2"), detail.chapters.map { it.number })
    }

    @Test
    fun `manga page falls back to meta title and summary`() {
        val html = """
            <html><head>
              <meta property="og:title" content="备用标题_咚漫">
              <meta property="og:image" content="/cover.jpg">
              <meta property="og:description" content="来自 meta 的简介">
            </head><body>
              <div class="author">作者丙 作家信息</div>
              <div class="summary">来自 summary 的简介</div>
            </body></html>
        """.trimIndent()
        val detail = DongmanParser.parseMangaPage(html, "7")
        assertEquals("备用标题", detail.comic.title)
        assertEquals("https://cdn.dongmanmanhua.cn/cover.jpg", detail.comic.coverUrl)
        assertEquals("来自 meta 的简介", detail.comic.description)
        assertEquals("作者丙", detail.comic.author)
        assertTrue(detail.chapters.isEmpty())
    }

    @Test
    fun `viewer page extracts ordered unique image list`() {
        val html = """
            <script>
            var imageList = [
              {"url":"https://cdn.dongmanmanhua.cn/1.jpg"},
              {"url":"https://cdn.dongmanmanhua.cn/2.jpg"},
              {"url":"https://cdn.dongmanmanhua.cn/1.jpg"}
            ];
            </script>
        """.trimIndent()
        val pages = DongmanParser.parseViewerPages(html)
        assertEquals(listOf("https://cdn.dongmanmanhua.cn/1.jpg", "https://cdn.dongmanmanhua.cn/2.jpg"), pages.map { it.imageUrl })
        assertEquals(listOf(0, 1), pages.map { it.index })
        assertTrue(DongmanParser.parseViewerPages("<html>no images</html>").isEmpty())
    }

    @Test
    fun `absolute cover normalizes protocol relative local and http urls`() {
        assertEquals("https://cdn.example/a.jpg", DongmanParser.absoluteCover("//cdn.example/a.jpg"))
        assertEquals("https://cdn.dongmanmanhua.cn/a.jpg", DongmanParser.absoluteCover("/a.jpg"))
        assertEquals("https://cdn-sns.dongmanmanhua.cn/a.jpg", DongmanParser.absoluteCover("http://cdn-sns.dongmanmanhua.cn/a.jpg"))
        assertEquals("https://cdn.example/a.jpg", DongmanParser.absoluteCover("https://cdn.example/a.jpg"))
        assertNull(DongmanParser.absoluteCover("  "))
        assertFalse(DongmanParser.absoluteCover("https://x/y.jpg")!!.startsWith("//"))
    }
}
