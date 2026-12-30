package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Span
import org.junit.Assert.assertEquals
import org.junit.Test

class TextSlicingTest {

    // «АБВГДЕЖ» (7 символов) => span'ы [0,3), [3,5), [5,7).
    private val block = Block.Text(
        listOf(
            Span("АБВ"),
            Span("ГД", bold = true),
            Span("ЕЖ", italic = true, footnoteId = "fn1"),
        ),
    )

    @Test
    fun `full range returns all spans`() {
        val sliced = block.slicedSpans(0, Int.MAX_VALUE)
        assertEquals(block.spans, sliced)
    }

    @Test
    fun `span crossing boundary appears in both slices`() {
        // Слайс [2, 6): «АБВ» режется на «В», «ГД» целиком, «ЕЖ» — на «Е».
        val sliced = block.slicedSpans(2, 6)
        assertEquals(listOf("В", "ГД", "Е"), sliced.map { it.text })
    }

    @Test
    fun `sliced spans preserve styles and footnoteId`() {
        val sliced = block.slicedSpans(4, 7) // «ДЕЖ»
        assertEquals(listOf("Д", "ЕЖ"), sliced.map { it.text })
        assertEquals(true, sliced[0].bold) // часть «ГД» сохраняет стиль bold
        assertEquals(true, sliced[1].italic)
        assertEquals("fn1", sliced[1].footnoteId)
    }

    @Test
    fun `spans outside range are skipped`() {
        val sliced = block.slicedSpans(3, 5) // ровно «ГД»
        assertEquals(listOf("ГД"), sliced.map { it.text })
        assertEquals(true, sliced.single().bold)
    }

    @Test
    fun `empty or inverted range returns empty list`() {
        assertEquals(emptyList<Span>(), block.slicedSpans(5, 5))
        assertEquals(emptyList<Span>(), block.slicedSpans(6, 2))
    }

    @Test
    fun `slices of consecutive ranges tile the text`() {
        // Два подряд идущих слайса склеиваются в исходный текст.
        val first = block.slicedSpans(0, 4).joinToString("") { it.text }
        val second = block.slicedSpans(4, Int.MAX_VALUE).joinToString("") { it.text }
        assertEquals("АБВГ", first)
        assertEquals("ДЕЖ", second)
        assertEquals("АБВГДЕЖ", first + second)
    }

    @Test
    fun `block without spans slices to empty`() {
        assertEquals(emptyList<Span>(), Block.Text(emptyList()).slicedSpans(0, 10))
    }
}