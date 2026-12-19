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
    fun `reader images and category tags parse relative urls with dedupe`() {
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
            ),
            pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1, 2), pages.map { it.index })

        val defaultPages = ManhuasheParser().parsePages(
            """<div class="comic-content"><img class="comic-image" src="/a.webp"></div>""",
        )
        assertEquals("https://www.311s.com/a.webp", defaultPages.single().imageUrl)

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
