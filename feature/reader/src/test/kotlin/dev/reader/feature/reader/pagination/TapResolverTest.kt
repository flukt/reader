package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TapResolverTest {

    private val resolver = TapResolver()

    // Одна строка: "Текст [1] продолжение" => 21 символ.
    private val paragraph = Block.Text(
        listOf(
            Span("Текст "),            // [0, 6)
            Span("[1]", footnoteId = "fn1"), // [6, 9)
            Span(" продолжение"),      // [9, 21)
        ),
    )

    private val chapter = Chapter("ch", null, listOf(paragraph))

    private val config = PageConfig(widthPx = 1000, heightPx = 500, marginPx = 0, fontSizePx = 10f)

    /** Измеритель с большим числом символов на строку — текст гарантированно в одну строку. */
    private val oneLineMeasurer = TextMeasurer { _, _, _ -> 1 }

    private val page = PaginationEngine(oneLineMeasurer).paginate(chapter, config)[0]

    @Test
    fun `tap on plain span returns it`() {
        val span = resolver.resolveSpan(page, lineIndex = 0, charOffsetInLine = 2)
        assertEquals("Текст ", span?.text)
        assertNull(span?.footnoteId)
    }

    @Test
    fun `tap on footnote reference returns span with footnoteId`() {
        // "[1]" начинается с 6-го символа.
        val span = resolver.resolveSpan(page, lineIndex = 0, charOffsetInLine = 7)
        assertEquals("[1]", span?.text)
        assertEquals("fn1", span?.footnoteId)
    }

    @Test
    fun `tap beyond text clamps to last span`() {
        val span = resolver.resolveSpan(page, lineIndex = 0, charOffsetInLine = 500)
        assertEquals(" продолжение", span?.text)
    }

    @Test
    fun `negative coordinates return null`() {
        assertNull(resolver.resolveSpan(page, lineIndex = -1, charOffsetInLine = 0))
        assertNull(resolver.resolveSpan(page, lineIndex = 0, charOffsetInLine = -5))
    }

    @Test
    fun `tap outside page lines returns null`() {
        assertNull(resolver.resolveSpan(page, lineIndex = 42, charOffsetInLine = 0))
    }

    @Test
    fun `multi-line block resolves by line offset`() {
        // Блок из двух строк по 10 символов; сноска на второй строке.
        val twoLineChapter = Chapter(
            "ch", null,
            listOf(
                Block.Text(
                    listOf(
                        Span("0123456789"),
                        Span("[2]", footnoteId = "fn2"),
                    ),
                ),
            ),
        )
        val twoLinePage = PaginationEngine(TextMeasurer { _, _, _ -> 2 })
            .paginate(twoLineChapter, config)[0]

        // Строка 0, символ 5 — первый span.
        assertEquals("0123456789", resolver.resolveSpan(twoLinePage, 0, 5)?.text)
        // charsPerLine = ceil(13/2) = 7: строка 1 покрывает смещения [7, 13).
        // Символ 3 второй строки => offset 7+3=10 => span "[2]" [10, 13).
        assertEquals("fn2", resolver.resolveSpan(twoLinePage, 1, 3)?.footnoteId)
    }
}