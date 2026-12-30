package dev.reader.bookio.api.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageSizeTest {

    private fun be16(value: Int): ByteArray = byteArrayOf((value shr 8).toByte(), value.toByte())
    private fun le16(value: Int): ByteArray = byteArrayOf(value.toByte(), (value shr 8).toByte())
    private fun be32(value: Int): ByteArray = be16(value shr 16) + be16(value and 0xFFFF)

    private fun pngFixture(width: Int, height: Int): ByteArray {
        val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        // Сигнатура + длина чанка (4) + "IHDR" (4) + ширина (4) + высота (4).
        return signature + be32(13) + "IHDR".toByteArray() + be32(width) + be32(height) + ByteArray(4)
    }

    private fun jpegFixture(width: Int, height: Int): ByteArray {
        // SOI + маркер SOF0 + длина сегмента + точность + высота + ширина.
        val sof = byteArrayOf(-1, -64) + be16(17) + byteArrayOf(8) + be16(height) + be16(width)
        return byteArrayOf(-1, -40) + sof + ByteArray(20)
    }

    private fun gifFixture(width: Int, height: Int): ByteArray =
        "GIF89a".toByteArray() + le16(width) + le16(height) + ByteArray(4)

    @Test
    fun `parses png dimensions`() {
        assertEquals(ImageSize.Size(600, 800), ImageSize.parse(pngFixture(600, 800)))
    }

    @Test
    fun `parses jpeg dimensions`() {
        assertEquals(ImageSize.Size(1024, 768), ImageSize.parse(jpegFixture(1024, 768)))
    }

    @Test
    fun `parses gif dimensions`() {
        assertEquals(ImageSize.Size(320, 240), ImageSize.parse(gifFixture(320, 240)))
    }

    @Test
    fun `jpeg with preceding segments is found`() {
        // SOI + APP1-сегмент (длина 4 = 2 байта длины + 2 байта тела) + SOF2 (прогрессивный).
        val app1 = byteArrayOf(-1, -31 /* 0xE1 */) + be16(4) + ByteArray(2)
        val sof2 = byteArrayOf(-1, -62 /* 0xC2 */) + be16(17) + byteArrayOf(8) + be16(200) + be16(300)
        val bytes = byteArrayOf(-1, -40) + app1 + sof2 + ByteArray(10)
        assertEquals(ImageSize.Size(300, 200), ImageSize.parse(bytes))
    }

    @Test
    fun `unknown or broken data returns null`() {
        assertNull(ImageSize.parse(null))
        assertNull(ImageSize.parse(ByteArray(4))) // слишком короткие
        assertNull(ImageSize.parse("не изображение".toByteArray()))
        assertNull(ImageSize.parse(pngFixture(0, 100))) // нулевая ширина
        // JPEG без сегмента SOF (только DHT-сегмент).
        assertNull(ImageSize.parse(byteArrayOf(-1, -40) + byteArrayOf(-1, -60 /* 0xC4 DHT */) + be16(4) + ByteArray(10)))
    }
}
