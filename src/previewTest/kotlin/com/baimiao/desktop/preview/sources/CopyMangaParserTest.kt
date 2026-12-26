package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class CopyMangaParserTest {
    private val parser = CopyMangaParser()

    @Test
    fun `list and detail payloads map comics covers tags and groups with default fallback`() {
        val (items, total) = parser.parseListItems(
            """
            {
              "code": 200,
              "message": "ok",
              "results": {
                "list": [
                  {
                    "name": "海贼王",
                    "path_word": "haizeiwang",
                    "alias": "航海王",
                    "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                    "author": [{"name": "尾田荣一郎"}],
                    "theme": [{"name": "冒险"}, {"name": "热血"}],
                    "brief": "一段海上冒险",
                    "status": {"value": 0, "display": "连载中"}
                  }
                ],
                "total": 1,
                "offset": 0
              }
            }
            """.trimIndent(),
        )

        assertEquals(1, total)
        val comic = items.single()
        assertEquals("copymanga", comic.sourceId)
        assertEquals("haizeiwang", comic.id)
        assertEquals("海贼王", comic.title)
        assertEquals("航海王", comic.altTitle)
        assertEquals("尾田荣一郎", comic.author)
        assertEquals(listOf("冒险", "热血"), comic.tags)
        assertEquals("一段海上冒险", comic.description)
        assertEquals("https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg", comic.coverUrl)
        assertEquals("zh", comic.originalLanguage)
        assertEquals(PublicationStatus.ONGOING, comic.status)

        val detail = parser.parseDetail(
            """
            {
              "code": 200,
              "results": {
                "comic": {
                  "name": "海贼王",
                  "path_word": "haizeiwang",
                  "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                  "alias": "航海王",
                  "author": [{"name": "尾田荣一郎"}],
                  "theme": [{"name": "冒险"}],
                  "brief": "一段海上冒险",
                  "status": {"value": 0, "display": "连载中"}
                },
                "groups": {
                  "default": {"path_word": "default", "name": "默认"},
                  "main": {"path_word": "main", "name": "主线"}
                }
              }
            }
            """.trimIndent(),
        )
        assertEquals("海贼王", detail.manga.title)
        assertEquals("航海王", detail.manga.altTitle)
        assertEquals("一段海上冒险", detail.manga.description)
        assertEquals(listOf("冒险"), detail.manga.tags)
        assertEquals(listOf("default", "main"), detail.groups.map { it.pathWord })

        val fallback = parser.parseDetail(
            """{"code":200,"results":{"comic":{"name":"无分组","path_word":"nogroup"}}}""",
        )
        assertEquals(listOf("default"), fallback.groups.map { it.pathWord })
        assertEquals("默认", fallback.groups.single().name)
    }

    @Test
    fun `chapter payload maps uuid titles numbers groups and shanghai dates`() {
        val body = """
            {
              "code": 200,
              "results": {
                "list": [
                  {
                    "uuid": "abc-123",
                    "name": "第12话 决战",
                    "comic_path_word": "haizeiwang",
                    "datetime_created": "2024-01-02"
                  },
                  {
                    "uuid": "",
                    "name": "无效章节"
                  },
                  {
                    "uuid": "def-456",
                    "name": "第13话 启程",
                    "comic_path_word": "haizeiwang",
                    "datetime_created": "2024-01-02T12:30:00"
                  },
                  {
                    "uuid": "ghi-789",
                    "name": "番外",
                    "comic_path_word": "haizeiwang",
                    "datetime_created": "not-a-date"
                  }
                ],
                "total": 3,
                "limit": 500,
                "offset": 0
              }
            }
        """.trimIndent()

        val (chapters, total) = parser.parseChapters(
            body,
            mangaId = "haizeiwang",
            group = CopyMangaGroup(pathWord = "default", name = "默认"),
        )
        assertEquals(3, total)
        assertEquals(3, chapters.size)
        val first = chapters.first()
        assertEquals("haizeiwang/abc-123", first.id)
        assertEquals("第12话 决战", first.title)
        assertEquals("12", first.number)
        assertEquals("第12话 决战", first.displayTitle)
        assertNull(first.scanlationGroup)
        assertEquals(1_704_124_800_000L, first.publishedAt)
        assertEquals(1_704_169_800_000L, chapters[1].publishedAt)
        assertNull(chapters[2].publishedAt)

        val (grouped, _) = parser.parseChapters(
            body,
            mangaId = "haizeiwang",
            group = CopyMangaGroup(pathWord = "main", name = "主线"),
        )
        assertEquals("主线：第12话 决战", grouped.first().title)
        assertEquals("主线", grouped.first().scanlationGroup)
    }

    @Test
    fun `web payload decrypts aes and api page payload maps contents`() {
        val key = "0123456789abcdef"
        val iv = "fedcba9876543210"
        val plain = """[{"url":"https://img.example/1.webp"},{"url":"https://img.example/2.webp"},{"url":""}]"""
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8)),
        )
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val contentKey = iv + encrypted.joinToString("") { "%02x".format(it.toInt() and 0xff) }

        val webPages = parser.parseWebPages(key, contentKey)
        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            webPages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1), webPages.map { it.index })

        val apiPages = parser.parsePages(
            """
            {
              "code": 200,
              "results": {
                "chapter": {
                  "contents": [
                    {"url": "https://img.example/1.jpg"},
                    {"url": "  "},
                    {"url": "https://img.example/2.jpg"}
                  ]
                }
              }
            }
            """.trimIndent(),
        )
        assertEquals(
            listOf("https://img.example/1.jpg", "https://img.example/2.jpg"),
            apiPages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1), apiPages.map { it.index })

        val encryptedPlain = encrypt(key, iv, "not-json")
        assertThrows(SourceException.Parse::class.java) {
            parser.parseWebPages(key, encryptedPlain)
        }
        assertTrue(parser.parseWebPages(key, encrypt(key, iv, "[]")).isEmpty())
    }

    @Test
    fun `web payload invalid keys and ciphertext map to parse errors`() {
        assertThrows(SourceException.Parse::class.java) {
            parser.parseWebPages("short", "fedcba987654321000")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseWebPages("0123456789abcdef", "short")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseWebPages("0123456789abcdef", "fedcba9876543210zz")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseWebPages("0123456789abcdef", "fedcba9876543210" + "00".repeat(16))
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseWebPages("0123456789abcdef", "fedcba987654321" + "00")
        }
    }

    @Test
    fun `business code results and malformed json map to source errors`() {
        assertThrows(SourceException.NotFound::class.java) {
            parser.parseList("""{"code":404,"message":"not found"}""")
        }
        assertThrows(SourceException.NotFound::class.java) {
            parser.parseList("""{"code":410,"message":"gone"}""")
        }
        assertThrows(SourceException.NotFound::class.java) {
            parser.parseList("""{"code":400,"message":"内容不存在"}""")
        }
        val limited = assertThrows(SourceException.RateLimited::class.java) {
            parser.parseList("""{"code":429,"message":"slow","retry_after":9}""")
        }
        assertEquals(9L, limited.retryAfterSeconds)
        val limitedSeconds = assertThrows(SourceException.RateLimited::class.java) {
            parser.parseDetail("""{"code":429,"message":"slow","retry_after_seconds":7}""")
        }
        assertEquals(7L, limitedSeconds.retryAfterSeconds)

        val serverError = assertThrows(SourceException.Http::class.java) {
            parser.parseDetail("""{"code":500,"message":"server error"}""")
        }
        assertEquals(500, serverError.code)
        assertTrue(serverError.isRetryable)

        val badRequest = assertThrows(SourceException.Http::class.java) {
            parser.parseChapters(
                """{"code":400,"message":"参数错误"}""",
                mangaId = "haizeiwang",
                group = CopyMangaGroup(pathWord = "default", name = "默认"),
            )
        }
        assertEquals(400, badRequest.code)

        assertThrows(SourceException.Parse::class.java) {
            parser.parseList("""{"code":1,"message":"unknown business error"}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseList("""{"results":{"list":[],"total":0}}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseList("""{"code":200,"results":null}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseDetail("""{"code":200,"results":null}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parsePages("""{"code":200,"results":{}}""")
        }
        assertThrows(SourceException.Parse::class.java) {
            parser.parseList("""{not-json""")
        }
        assertTrue(parser.parsePages("""{"code":200,"results":{"chapter":{"contents":[]}}}""").isEmpty())
    }

    private fun encrypt(key: String, iv: String, plain: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8)),
        )
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return iv + encrypted.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
