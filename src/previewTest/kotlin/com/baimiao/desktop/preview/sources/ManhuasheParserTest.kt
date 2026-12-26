package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.PublicationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManhuasheParserTest {
    @Test
    fun `list cards map fields dedupe and resolve relative covers against origin`() {
        val parser = ManhuasheParser(origin = "http://127.0.0.1:4567")
        val comics = parser.parseCards(
            """
            <div class="comic-item">
              <a href="/comic_42.html" class="comic-cover">
                <img src="https://comic.5um.net/comic/cover/42.webp" alt="星海">
                <span class="update-badge">连载中</span>
              </a>
              <h3><a href="/comic_42.html" title="星海">星海</a></h3>
              <p class="comic-author">作者甲</p>
            </div>
            <div class="comic-item">
              <a href="/comic_42.html" class="comic-cover"><img src="/duplicate.webp"></a>
              <h3><a href="/comic_42.html" title="重复">重复</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_43.html" class="comic-cover">
                <img src="/comic/cover/43.webp">
                <span class="update-badge">已完结</span>
              </a>
              <h3><a href="/comic_43.html">夜航</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_44.html" class="comic-cover"><img src="//comic.5um.net/cover/44.webp"></a>
              <h3><a href="/comic_44.html" title="纸城">纸城</a></h3>
            </div>
            """.trimIndent(),
        )

        assertEquals(listOf("42", "43", "44"), comics.map { it.id })
        val first = comics.first()
        assertEquals("星海", first.title)
        assertEquals("作者甲", first.author)
        assertEquals("https://comic.5um.net/comic/cover/42.webp", first.coverUrl)
        assertEquals(PublicationStatus.ONGOING, first.status)
        assertEquals("manhuashe", first.sourceId)
        assertEquals("http://127.0.0.1:4567/comic/cover/43.webp", comics[1].coverUrl)
        assertEquals("夜航", comics[1].title)
        assertEquals(PublicationStatus.COMPLETED, comics[1].status)
        assertEquals("http://comic.5um.net/cover/44.webp", comics[2].coverUrl)
    }

    @Test
    fun `detail collects all tags splits distinct and cleans chapter titles`() {
        val parser = ManhuasheParser()
        val page = parser.parseMangaPage(
            """
            <div class="comic-cover-large"><img src="/cover/42.webp"></div>
            <div class="comic-main-info">
              <h1>星海</h1>
              <div class="comic-stats">
                <div class="stat-item"><span>作者：作者甲</span></div>
              </div>
              <div class="comic-tags">
                <span class="tag">奇幻 冒险</span>
                <span class="tag">科幻</span>
                <span class="tag">冒险</span>
                <span class="tag">连载中</span>
              </div>
              <div class="comic-description"><p>第一段</p><p>第二段</p></div>
              <div class="chapter-list">
                <div class="chapter-item"><a href="/chapter_42_100.html" title="1 启程">1 启程</a></div>
                <div class="chapter-item"><a href="/chapter_42_101.html" title="第2话 夜航">第2话 夜航</a></div>
                <div class="chapter-item"><a href="/chapter_42_101.html" title="第2话 夜航">重复</a></div>
              </div>
            </div>
            """.trimIndent(),
            mangaId = "42",
            baseUrl = "https://mirror.example/some/path",
        )

        assertEquals("星海", page.manga.title)
        assertEquals("作者甲", page.manga.author)
        assertEquals(listOf("奇幻", "冒险", "科幻"), page.manga.tags)
        assertEquals(PublicationStatus.ONGOING, page.manga.status)
        assertEquals("第一段\n第二段", page.manga.description)
        assertEquals("https://mirror.example/cover/42.webp", page.manga.coverUrl)
        assertEquals("第 2 话", page.manga.latestChapter)
        assertEquals(listOf("42_100", "42_101"), page.chapters.map { it.id })
        assertEquals("启程", page.chapters.first().title)
        assertEquals("1", page.chapters.first().number)
        assertEquals("第 1 话 · 启程", page.chapters.first().displayTitle)
        assertEquals("第2话 夜航", page.chapters.last().title)
    }

    @Test
    fun `card covers prefer lazy attrs and srcset and reject placeholder schemes`() {
        val parser = ManhuasheParser(origin = "https://www.311s.com")
        val html = """
            <div class="comic-item">
              <a href="/comic_1.html" class="comic-cover"><img src="data:image/gif;base64,R0lGODlhAQABAAAAACw=" data-src="/lazy/1.webp"></a>
              <h3><a href="/comic_1.html" title="一">一</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_2.html" class="comic-cover"><img src="/static/loading.gif" data-original="//cdn.example/2.webp"></a>
              <h3><a href="/comic_2.html" title="二">二</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_3.html" class="comic-cover"><img src="/placeholder.png" data-lazy-src="/lazy/3.webp"></a>
              <h3><a href="/comic_3.html" title="三">三</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_4.html" class="comic-cover"><img src="/placeholder.png" srcset="/real/4.webp 1x, /real/4@2x.webp 2x"></a>
              <h3><a href="/comic_4.html" title="四">四</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_5.html" class="comic-cover"><img data-src="javascript:void(0)" src="/cover/5.jpg"></a>
              <h3><a href="/comic_5.html" title="五">五</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_6.html" class="comic-cover"><img src="blob:https://www.311s.com/x" data-original="ok"></a>
              <h3><a href="/comic_6.html" title="六">六</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_7.html" class="comic-cover"><img srcset="data:image/gif;base64,R0lGOD 1x, /real/7.webp 2x"></a>
              <h3><a href="/comic_7.html" title="七">七</a></h3>
            </div>
        """.trimIndent()

        val covers = parser.parseCards(html).associate { it.id to it.coverUrl }

        assertEquals("https://www.311s.com/lazy/1.webp", covers["1"])
        assertEquals("https://cdn.example/2.webp", covers["2"])
        assertEquals("https://www.311s.com/lazy/3.webp", covers["3"])
        assertEquals("https://www.311s.com/real/4.webp", covers["4"])
        assertEquals("https://www.311s.com/cover/5.jpg", covers["5"])
        assertEquals("https://www.311s.com/ok", covers["6"])
        assertEquals("https://www.311s.com/real/7.webp", covers["7"])

        val detail = parser.parseMangaPage(
            """<div class="comic-cover-large"><img src="data:image/gif;base64,AAAA" data-src="/cover/42.webp"></div><h1>星海</h1>""",
            mangaId = "42",
        )
        assertEquals("https://www.311s.com/cover/42.webp", detail.manga.coverUrl)
    }

    @Test
    fun `reader images preserve order and duplicates and resolve relative urls with lazy attrs`() {
        val parser = ManhuasheParser(origin = "http://127.0.0.1:9999")
        val pages = parser.parsePages(
            """
            <div class="comic-content">
              <img src="/a/1.webp" class="comic-image">
              <img data-src="https://manhua.5um.net/a/2.webp" class="comic-image">
              <img src="//manhua.5um.net/a/3.webp" class="comic-image">
              <img src="/a/1.webp" class="comic-image">
              <img src="https://comic.5um.net/cover.webp">
            </div>
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                "http://127.0.0.1:9999/a/1.webp",
                "https://manhua.5um.net/a/2.webp",
                "http://manhua.5um.net/a/3.webp",
                "http://127.0.0.1:9999/a/1.webp",
            ),
            pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1, 2, 3), pages.map { it.index })

        val defaultPages = ManhuasheParser().parsePages(
            """<div class="comic-content"><img class="comic-image" src="/a.webp"></div>""",
        )
        assertEquals("https://www.311s.com/a.webp", defaultPages.single().imageUrl)

        val lazyPages = ManhuasheParser(origin = "http://127.0.0.1:8888")
        val resolved = lazyPages.parsePages(
            """
            <div class="comic-content">
              <img class="comic-image" src="data:image/gif;base64,R0lGODlhAQABAAAAACw=" data-src="/p/1.webp">
              <img class="comic-image" src="/static/placeholder.png" data-original="https://manhua.5um.net/p/2.webp">
              <img class="comic-image" src="blob:https://example.com/x" srcset="/p/3.webp 1x, /p/3@2x.webp 2x">
              <img class="comic-image" src="javascript:void(0)" data-lazy-src="//manhua.5um.net/p/4.webp">
              <img class="comic-image" src="/p/1.webp">
              <img class="comic-image" src="/static/loading.gif">
              <img class="comic-image" src="http://cdn.example/p/5.webp">
              <img class="comic-image" src="http://127.0.0.1:8888/p/6.webp">
            </div>
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                "http://127.0.0.1:8888/p/1.webp",
                "https://manhua.5um.net/p/2.webp",
                "http://127.0.0.1:8888/p/3.webp",
                "http://manhua.5um.net/p/4.webp",
                "http://127.0.0.1:8888/p/1.webp",
                "https://cdn.example/p/5.webp",
                "http://127.0.0.1:8888/p/6.webp",
            ),
            resolved.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), resolved.map { it.index })

        val tags = parser.parseTags(
            """
            <a href="/category/tags/4">冒险</a>
            <a href="/category/tags/8">爱情</a>
            <a href="/category/tags/4">重复</a>
            """.trimIndent(),
        )
        assertEquals(listOf("4" to "冒险", "8" to "爱情"), tags.map { it.id to it.name })
        assertTrue(tags.all { it.group == "题材" })
    }
}
