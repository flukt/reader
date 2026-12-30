package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Span
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.ceil

/** Детерминированный измеритель: фиксированное число символов на строку. */
private class FakeMeasurer(private val charsPerLine: Int) : TextMeasurer {
    override fun lineCount(text: String, widthPx: Int, fontSizePx: Float): Int =
        if (text.isEmpty()) 0 else ceil(text.length.toDouble() / charsPerLine).toInt()
}

private fun textBlock(vararg texts: String) = Block.Text(texts.map { Span(it) })

class PaginationEngineTest {

    // Строка = 10px, отступов нет => 5 строк на страницу при высоте 50.
    private val config = PageConfig(
        widthPx = 1000,
        heightPx = 50,
        marginPx = 0,
        fontSizePx = 10f,
        lineHeightMultiplier = 1f,
    )

    private val engine = PaginationEngine(FakeMeasurer(charsPerLine = 5))

    @Test
    fun `empty chapter produces single empty page`() {
        val pages = engine.paginate(Chapter("ch", null, emptyList()), config)
        assertEquals(1, pages.size)
        assertEquals(emptyList<PlacedBlock>(), pages[0].blocks)
    }

    @Test
    fun `short chapter fits one page`() {
        val chapter = Chapter("ch", null, listOf(textBlock("abcde"))) // ровно 1 строка
        val pages = engine.paginate(chapter, config)
        assertEquals(1, pages.size)
        assertEquals(1, pages[0].blocks.size)
    }

    @Test
    fun `blocks overflow to next page`() {
        // 3 блока по 2 строки (10 символов каждый) = 6 строк => 2 страницы (5+1).
        val chapter = Chapter(
            "ch", null,
            listOf(textBlock("0123456789"), textBlock("abcdefghij"), textBlock("ABCDEFGHIJ")),
        )
        val pages = engine.paginate(chapter, config)
        assertEquals(2, pages.size)

        assertEquals(3, pages[0].blocks.size) // 2 целых блока + начало третьего
        val thirdOnFirstPage = pages[0].blocks[2]
        assertEquals(1, thirdOnFirstPage.lineCount)
        assertEquals(0, thirdOnFirstPage.lineOffsetInBlock)
        assertEquals(4, thirdOnFirstPage.startLineOnPage)

        assertEquals(1, pages[1].blocks.size)
        val remainder = pages[1].blocks[0]
        assertEquals(1, remainder.lineCount)
        assertEquals(1, remainder.lineOffsetInBlock) // вторая строка того же блока
    }

    @Test
    fun `block longer than page is split across pages`() {
        // Блок на 12 строк при 5 строках на страницу => 3 страницы.
        val longText = "x".repeat(60)
        val chapter = Chapter("ch", null, listOf(textBlock(longText)))
        val pages = engine.paginate(chapter, config)
        assertEquals(3, pages.size)
        assertEquals(listOf(5, 5, 2), pages.map { it.blocks.sumOf { b -> b.lineCount } })
    }

    @Test
    fun `blank blocks are skipped`() {
        val chapter = Chapter("ch", null, listOf(textBlock(""), textBlock("abcde"), textBlock("   ")))
        val pages = engine.paginate(chapter, config)
        assertEquals(1, pages.size)
        assertEquals(1, pages[0].blocks.size)
    }

    @Test
    fun `page indices are sequential`() {
        val chapter = Chapter(
            "ch", null,
            List(4) { textBlock("x".repeat(10)) }, // 8 строк => 2 страницы
        )
        val pages = engine.paginate(chapter, config)
        assertEquals(listOf(0, 1), pages.map { it.index })
    }
}