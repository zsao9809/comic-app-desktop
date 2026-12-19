package com.baimiao.desktop.preview.jm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class PreviewJmImageCodecTest {

    @Test
    fun `magic numbers are recognized and non image payloads are rejected`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(12)
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        ) + ByteArray(8)
        val gif87 = "GIF87a".toByteArray() + ByteArray(10)
        val gif89 = "GIF89a".toByteArray() + ByteArray(10)
        val webp = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray() + ByteArray(4)
        val heif = byteArrayOf(0, 0, 0, 0x18) + "ftypheic".toByteArray() + ByteArray(4)
        val avif = byteArrayOf(0, 0, 0, 0x18) + "ftypavif".toByteArray() + ByteArray(4)

        assertFormat(jpeg, "image/jpeg")
        assertFormat(png, "image/png")
        assertFormat(gif87, "image/gif")
        assertFormat(gif89, "image/gif")
        assertFormat(webp, "image/webp")
        assertFormat(heif, "image/heif")
        assertFormat(avif, "image/avif")

        val html = "<html><body>portal login page</body></html>".toByteArray()
        assertFalse(JmImageCodec.looksLikeImage(html))
        assertNull(JmImageCodec.mimeType(html))
        assertFalse(JmImageCodec.looksLikeImage(ByteArray(0)))
        assertFalse(JmImageCodec.looksLikeImage(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }

    @Test
    fun `decode keeps unscrambled images unchanged for zero or one strip`() {
        val original = BufferedImage(10, 8, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 8) {
            for (x in 0 until 10) {
                original.setRGB(x, y, Color(20 * x, 30 * y, 100).rgb)
            }
        }
        val png = encode(original, "png")

        for (stripCount in listOf(0, 1, -1)) {
            val image = JmImageCodec.decode(png, stripCount) ?: error("decode returned null for stripCount=$stripCount")
            assertEquals(10, image.width)
            assertEquals(8, image.height)
            assertSamePixels(original, image)
        }
    }

    @Test
    fun `decode restores strips according to JmStripRules layout`() {
        val stripCount = 4
        val width = 9
        val height = 17 // deliberately not divisible by stripCount to cover the remainder strip
        val original = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val bandColors = intArrayOf(
            Color(220, 40, 40).rgb,
            Color(40, 200, 60).rgb,
            Color(40, 80, 230).rgb,
            Color(230, 200, 30).rgb,
        )
        val segments = JmStripRules.layout(height, stripCount)
        assertEquals(stripCount, segments.size)
        segments.forEachIndexed { index, segment ->
            for (y in segment.targetTop until segment.targetTop + segment.height) {
                for (x in 0 until width) {
                    original.setRGB(x, y, bandColors[index])
                }
            }
        }

        // Build the scrambled CDN form: place each target strip at its source offset.
        val scrambled = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        segments.forEachIndexed { index, segment ->
            for (y in 0 until segment.height) {
                for (x in 0 until width) {
                    scrambled.setRGB(x, segment.sourceTop + y, original.getRGB(x, segment.targetTop + y))
                }
            }
        }
        // Sanity check: the scrambled image is genuinely reordered.
        assertTrue(scrambled.getRGB(0, 0) != original.getRGB(0, 0))

        val decoded = JmImageCodec.decode(encode(scrambled, "png"), stripCount)
            ?: error("decode returned null for scrambled PNG")
        assertEquals(width, decoded.width)
        assertEquals(height, decoded.height)
        assertSamePixels(original, decoded)

        // The in-memory reassembly helper must agree with decode().
        val reassembled = JmImageCodec.reassemble(scrambled, stripCount)
            ?: error("reassemble returned null")
        assertSamePixels(original, reassembled)
    }

    @Test
    fun `decode rejects empty corrupt data and impossible strip counts`() {
        assertNull(JmImageCodec.decode(ByteArray(0), 0))
        assertNull(JmImageCodec.decode("not an image at all".toByteArray(), 0))

        val small = BufferedImage(6, 4, BufferedImage.TYPE_INT_RGB)
        val png = encode(small, "png")
        assertNull(JmImageCodec.decode(png, 5))
        assertNull(JmImageCodec.reassemble(small, 5))
    }

    @Test
    fun `encodeJpeg produces a decodable jpeg`() {
        val image = BufferedImage(16, 12, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 12) {
            for (x in 0 until 16) {
                image.setRGB(x, y, Color(10 * x, 20 * y, 128).rgb)
            }
        }

        val jpeg = JmImageCodec.encodeJpeg(image, quality = 90)

        assertTrue(JmImageCodec.looksLikeImage(jpeg))
        assertEquals("image/jpeg", JmImageCodec.mimeType(jpeg))
        val decodedViaIo = ImageIO.read(ByteArrayInputStream(jpeg)) ?: error("ImageIO could not decode JPEG")
        assertEquals(16, decodedViaIo.width)
        assertEquals(12, decodedViaIo.height)
        val decodedViaCodec = JmImageCodec.decode(jpeg, 0) ?: error("codec could not decode JPEG")
        assertEquals(16, decodedViaCodec.width)
        assertEquals(12, decodedViaCodec.height)
    }

    @Test
    fun `bundled webp cover decodes through the Skia fallback`() {
        val bytes = javaClass.getResourceAsStream("/demo/demo_cover_1.webp")
            ?.use { it.readBytes() }
            ?: error("missing /demo/demo_cover_1.webp on classpath")
        assertTrue(JmImageCodec.looksLikeImage(bytes))
        assertEquals("image/webp", JmImageCodec.mimeType(bytes))

        val decoded = JmImageCodec.decode(bytes, 0)
            ?: error("WebP decoding requires the Skiko fallback")
        assertTrue(decoded.width > 0)
        assertTrue(decoded.height > 0)
    }

    private fun assertFormat(bytes: ByteArray, expectedMime: String) {
        assertTrue("expected image magic for $expectedMime", JmImageCodec.looksLikeImage(bytes))
        assertEquals(expectedMime, JmImageCodec.mimeType(bytes))
    }

    private fun encode(image: BufferedImage, format: String): ByteArray {
        val output = ByteArrayOutputStream()
        assertTrue(ImageIO.write(image, format, output))
        return output.toByteArray()
    }

    private fun assertSamePixels(expected: BufferedImage, actual: BufferedImage) {
        for (y in 0 until expected.height) {
            for (x in 0 until expected.width) {
                assertEquals("pixel ($x,$y)", expected.getRGB(x, y), actual.getRGB(x, y))
            }
        }
    }
}
