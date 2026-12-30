package dev.reader.ai.llama

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Декодер UTF-8 для piece'ов токенов: буферизация разорванных BPE-последовательностей
 * и строгая валидация (RFC 3629). Табличные тесты — конвенция проекта.
 */
class Utf8PieceDecoderTest {

    /** Декодирует последовательность piece'ов с flush в конце. */
    private fun decodeAll(vararg pieces: ByteArray): String {
        val decoder = Utf8PieceDecoder()
        val sb = StringBuilder()
        for (piece in pieces) sb.append(decoder.decode(piece))
        sb.append(decoder.flush())
        return sb.toString()
    }

    @Test
    fun `ascii passes through unchanged`() {
        assertEquals("hello world", decodeAll("hello world".toByteArray()))
    }

    @Test
    fun `complete multibyte characters in one piece`() {
        val text = "Привет, мир! 🙂 中文 𝔘"
        assertEquals(text, decodeAll(text.toByteArray()))
    }

    @Test
    fun `sequence split at every boundary is reassembled`() {
        // Регрессия с устройства: «ð» от ведущего байта разрезанного эмодзи.
        // Проверяем ВСЕ точки разреза для символов разной длины (2/3/4 байта).
        val samples = listOf("а", "я", "ё", "中", "文", "🙂", "🙃", "😀", "𝔘")
        for (text in samples) {
            val bytes = text.toByteArray()
            for (cut in 1 until bytes.size) {
                val decoded = decodeAll(
                    bytes.copyOfRange(0, cut),
                    bytes.copyOfRange(cut, bytes.size),
                )
                assertEquals("разрез '$text' на $cut", text, decoded)
            }
        }
    }

    @Test
    fun `sequence split across three pieces`() {
        val bytes = "🙂".toByteArray() // F0 9F 99 82
        assertEquals(
            "🙂",
            decodeAll(
                bytes.copyOfRange(0, 1),
                bytes.copyOfRange(1, 2),
                bytes.copyOfRange(2, bytes.size),
            ),
        )
    }

    @Test
    fun `empty piece yields empty string and keeps pending buffer`() {
        val d = Utf8PieceDecoder()
        assertEquals("", d.decode(ByteArray(0))) // пустой piece (подавленный special-токен)
        // Хвост, начатый до пустого piece, не теряется.
        val bytes = "🙂".toByteArray()
        assertEquals("", d.decode(bytes.copyOfRange(0, 1))) // [F0] — в буфер
        assertEquals("", d.decode(ByteArray(0))) // пустой piece между частями
        assertEquals("🙂", d.decode(bytes.copyOfRange(1, bytes.size))) // склеилось
    }

    @Test
    fun `mixed text with every two-piece cut reconstructs exactly`() {
        val text = "Тихий Дон: «раз... два... три!» 🙂"
        val bytes = text.toByteArray()
        for (cut in 1 until bytes.size) {
            assertEquals(
                "разрез на $cut",
                text,
                decodeAll(bytes.copyOfRange(0, cut), bytes.copyOfRange(cut, bytes.size)),
            )
        }
    }

    @Test
    fun `stray continuation byte becomes replacement`() {
        assertEquals("\uFFFDa", decodeAll(byteArrayOf(0x80.toByte()), "a".toByteArray()))
    }

    @Test
    fun `invalid lead bytes become replacement`() {
        // C0/C1 — overlong-ведущие; F5..FF — вне диапазона RFC 3629.
        for (bad in listOf(0xC0, 0xC1, 0xF5, 0xFE, 0xFF)) {
            assertEquals("байт ${bad.toString(16)}", "\uFFFD", decodeAll(byteArrayOf(bad.toByte())))
        }
    }

    @Test
    fun `overlong encoding is rejected`() {
        // C0 80 — overlong-кодировка U+0000.
        assertEquals("\uFFFD\uFFFD", decodeAll(byteArrayOf(0xC0.toByte(), 0x80.toByte())))
    }

    @Test
    fun `surrogate encoding is rejected`() {
        // ED A0 80 — суррогат U+D800 в UTF-8 недопустим.
        val decoded = decodeAll(byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte()))
        assertEquals("\uFFFD\uFFFD\uFFFD", decoded)
    }

    @Test
    fun `code point beyond U+10FFFF is rejected`() {
        // F4 90 80 80 — U+110000, за пределами Unicode.
        val decoded = decodeAll(byteArrayOf(0xF4.toByte(), 0x90.toByte(), 0x80.toByte(), 0x80.toByte()))
        assertEquals("\uFFFD\uFFFD\uFFFD\uFFFD", decoded)
    }

    @Test
    fun `flush emits single replacement for truncated tail`() {
        val d = Utf8PieceDecoder()
        assertEquals("a", d.decode("a".toByteArray()))
        d.decode(byteArrayOf(0xE4.toByte(), 0xB8.toByte())) // неполная 3-байтовая последовательность
        assertEquals("\uFFFD", d.flush())
        assertEquals("", d.flush()) // повторный flush при пустом буфере
    }

    @Test
    fun `flush after complete stream is empty`() {
        val d = Utf8PieceDecoder()
        d.decode("готово 🙂".toByteArray())
        assertEquals("", d.flush())
    }
}
