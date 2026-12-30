package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Span
import dev.reader.bookio.api.model.plainText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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

    // Сетка 5 символов в строке: режет текст на фиксированные куски (как StaticLayout без переносов).
    private val engine = PaginationEngine(GridTextMeasurer(charsPerLine = 5))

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
        // Слайс первой строки блока: символы [0, 5).
        assertEquals(0, thirdOnFirstPage.charStartInBlock)
        assertEquals(5, thirdOnFirstPage.charEndInBlock)

        assertEquals(1, pages[1].blocks.size)
        val remainder = pages[1].blocks[0]
        assertEquals(1, remainder.lineCount)
        assertEquals(1, remainder.lineOffsetInBlock) // вторая строка того же блока
        // Слайс второй строки: символы [5, 10).
        assertEquals(5, remainder.charStartInBlock)
        assertEquals(10, remainder.charEndInBlock)
    }

    @Test
    fun `block longer than page is split across pages`() {
        // Блок на 12 строк при 5 строках на страницу => 3 страницы.
        val longText = "x".repeat(60)
        val chapter = Chapter("ch", null, listOf(textBlock(longText)))
        val pages = engine.paginate(chapter, config)
        assertEquals(3, pages.size)
        assertEquals(listOf(5, 5, 2), pages.map { it.blocks.sumOf { b -> b.lineCount } })

        // Слайсы тайлятся по тексту: [0,25), [25,50), [50,60).
        val slices = pages.map { page ->
            val placed = page.blocks.single()
            longText.substring(placed.charStartInBlock, placed.charEndInBlock)
        }
        assertEquals(listOf(25, 25, 10), slices.map { it.length })
        assertEquals(longText, slices.joinToString(""))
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

    // ---------- разрыв по словам и тайлинг слайсов ----------

    @Test
    fun `page break falls on word boundary`() {
        // Перенос по словам (макс. 10 символов в строке):
        // строки [0,9)="aaaa bbbb", [10,19)="cccc dddd", [20,29)="eeee ffff".
        val wrapEngine = PaginationEngine(WordWrapMeasurer(maxChars = 10))
        val twoLinesPerPage = PageConfig(
            widthPx = 1000, heightPx = 20, marginPx = 0, fontSizePx = 10f, lineHeightMultiplier = 1f,
        )
        val text = "aaaa bbbb cccc dddd eeee ffff"
        val pages = wrapEngine.paginate(Chapter("ch", null, listOf(textBlock(text))), twoLinesPerPage)
        assertEquals(2, pages.size)

        // Первая страница: 2 строки; конец слайса — начало третьей строки (слово «eeee» целое).
        val first = pages[0].blocks.single()
        assertEquals(2, first.lineCount)
        assertEquals(0, first.charStartInBlock)
        assertEquals(20, first.charEndInBlock)
        assertEquals("aaaa bbbb cccc dddd ", text.substring(first.charStartInBlock, first.charEndInBlock))

        // Вторая страница: остаток блока, слайс начинается с границы слова.
        val second = pages[1].blocks.single()
        assertEquals(1, second.lineCount)
        assertEquals(20, second.charStartInBlock)
        assertEquals(text.length, second.charEndInBlock)
        assertEquals("eeee ffff", text.substring(second.charStartInBlock, second.charEndInBlock))
    }

    @Test
    fun `slices tile word-wrapped text exactly once`() {
        // Длинный текст с переносами по словам: слайсы страниц склеиваются в исходный текст.
        val wrapEngine = PaginationEngine(WordWrapMeasurer(maxChars = 12))
        val text = (1..40).joinToString(" ") { "слово$it" }
        val pages = wrapEngine.paginate(Chapter("ch", null, listOf(textBlock(text))), config)

        assertTrue("страниц должно быть больше одной", pages.size > 1)
        val slices = StringBuilder()
        for (page in pages) {
            for (placed in page.blocks) {
                val blockText = placed.block.plainText()
                assertTrue(
                    "границы слайса внутри текста блока",
                    placed.charStartInBlock in 0..blockText.length &&
                        placed.charEndInBlock in placed.charStartInBlock..blockText.length,
                )
                slices.append(blockText.substring(placed.charStartInBlock, placed.charEndInBlock))
            }
        }
        assertEquals(text, slices.toString())
    }

    @Test
    fun `heading is sliced by characters`() {
        // Заголовок на 12 символов при 5 символах в строке => 3 строки; по 2 строки на страницу.
        val headingEngine = PaginationEngine(GridTextMeasurer(charsPerLine = 5))
        val twoLinesPerPage = PageConfig(
            widthPx = 1000, heightPx = 20, marginPx = 0, fontSizePx = 10f, lineHeightMultiplier = 1f,
        )
        val chapter = Chapter("ch", null, listOf(Block.Heading(1, "x".repeat(12))))
        val pages = headingEngine.paginate(chapter, twoLinesPerPage)
        assertEquals(2, pages.size)

        val first = pages[0].blocks.single()
        assertEquals(2, first.lineCount)
        assertEquals(0, first.charStartInBlock)
        assertEquals(10, first.charEndInBlock)

        val second = pages[1].blocks.single()
        assertEquals(1, second.lineCount) // остаток: одна строка [10, 12)
        assertEquals(10, second.charStartInBlock)
        assertEquals(12, second.charEndInBlock)
    }

    // ---------- изображения ----------

    @Test
    fun `image with dimensions occupies proportional lines`() {
        // Контентная ширина 1000px, строка 10px: картинка 500x200 => высота 400px => 40 строк.
        val chapter = Chapter(
            "ch", null,
            listOf(Block.Image(resourceRef = "img.png", widthPx = 500, heightPx = 200)),
        )
        val pages = engine.paginate(chapter, config)
        // Выше страницы — переполнение на одной странице (прокрутка), а не разрез.
        assertEquals(1, pages.size)
        val placed = pages[0].blocks.single()
        assertEquals(40, placed.lineCount)
        assertEquals(0, placed.lineOffsetInBlock)
    }

    @Test
    fun `image that does not fit moves to next page whole`() {
        // 2+2 строки текста + картинка на 2 строки (1000x20 при ширине 1000): не влезает в остаток 1.
        val chapter = Chapter(
            "ch", null,
            listOf(
                textBlock("0123456789"), // 2 строки
                textBlock("abcdefghij"), // 2 строки
                Block.Image(resourceRef = "i.png", widthPx = 1000, heightPx = 20), // 2 строки
            ),
        )
        val pages = engine.paginate(chapter, config)
        assertEquals(2, pages.size)
        assertEquals(2, pages[0].blocks.size) // только текст
        val image = pages[1].blocks.single()
        assertEquals(2, image.lineCount)
        assertEquals(0, image.lineOffsetInBlock) // изображение не режется
    }

    @Test
    fun `image without dimensions takes at least one line`() {
        val chapter = Chapter("ch", null, listOf(Block.Image(resourceRef = "i.png")))
        val pages = engine.paginate(chapter, config)
        assertEquals(1, pages[0].blocks.single().lineCount)
    }

    @Test
    fun `image without dimensions measures alt text`() {
        // charsPerLine=5: alt из 12 символов => 3 строки.
        val chapter = Chapter(
            "ch", null,
            listOf(Block.Image(resourceRef = "i.png", altText = "x".repeat(12))),
        )
        val pages = engine.paginate(chapter, config)
        assertEquals(3, pages[0].blocks.single().lineCount)
    }

    // ---------- таблицы ----------

    @Test
    fun `table rows split across pages`() {
        // Каждая строка — 1 строка высоты (ячейка «rN» = 2 символа < 5); 7 строк => 5+2.
        val table = Block.Table(
            (1..7).map { i -> Block.Table.Row(listOf(Block.Table.Cell(listOf(Span("r$i"))))) },
        )
        val pages = engine.paginate(Chapter("ch", null, listOf(table)), config)
        assertEquals(2, pages.size)

        val first = pages[0].blocks.single()
        assertEquals(5, first.lineCount)
        assertEquals(0, first.rowOffsetInBlock)

        val second = pages[1].blocks.single()
        assertEquals(2, second.lineCount)
        assertEquals(5, second.rowOffsetInBlock) // продолжение той же таблицы
    }

    @Test
    fun `table row taller than page overflows instead of being dropped`() {
        // Ячейка на 12 строк при 5 строках на страницу: строка не режется — переполнение.
        val tallCell = Block.Table.Cell(listOf(Span("x".repeat(60))))
        val table = Block.Table(listOf(Block.Table.Row(listOf(tallCell))))
        val pages = engine.paginate(Chapter("ch", null, listOf(table)), config)
        assertEquals(1, pages.size)
        val placed = pages[0].blocks.single()
        assertEquals(1, placed.lineCount) // одна строка таблицы целиком
        assertEquals(0, placed.startLineOnPage)
        assertEquals(0, placed.rowOffsetInBlock)
    }

    @Test
    fun `table after text continues on next page`() {
        // Текст на 4 строки + таблица из 3 строк: в остаток (1 строка) влезает только первая.
        val table = Block.Table(
            (1..3).map { i -> Block.Table.Row(listOf(Block.Table.Cell(listOf(Span("c$i"))))) },
        )
        val chapter = Chapter(
            "ch", null,
            listOf(textBlock("0123456789"), textBlock("abcdefghij"), table),
        )
        val pages = engine.paginate(chapter, config)
        assertEquals(2, pages.size)
        // На первой странице: 2 текстовых блока + начало таблицы (1 строка).
        assertEquals(3, pages[0].blocks.size)
        val tablePart = pages[0].blocks[2]
        assertEquals(1, tablePart.lineCount)
        assertEquals(0, tablePart.rowOffsetInBlock)
        // На второй — остальные 2 строки таблицы.
        val rest = pages[1].blocks.single()
        assertEquals(2, rest.lineCount)
        assertEquals(1, rest.rowOffsetInBlock)
    }

    // ---------- CSS font-size (сабсет) ----------

    @Test
    fun `font scale is applied to measurement`() {
        val recording = RecordingMeasurer()
        val scaledEngine = PaginationEngine(recording)
        val chapter = Chapter(
            "ch", null,
            listOf(Block.Text(listOf(Span("abcde")), fontScale = 2f)),
        )
        scaledEngine.paginate(chapter, config)
        assertEquals(config.fontSizePx * 2f, recording.lastFontSizePx!!)
    }

    @Test
    fun `missing font scale uses page font size`() {
        val recording = RecordingMeasurer()
        val scaledEngine = PaginationEngine(recording)
        val chapter = Chapter("ch", null, listOf(textBlock("abcde")))
        scaledEngine.paginate(chapter, config)
        assertEquals(config.fontSizePx, recording.lastFontSizePx!!)
    }

    /** Измеритель, запоминающий размер шрифта последнего вызова. */
    private class RecordingMeasurer : TextMeasurer {
        var lastFontSizePx: Float? = null
        private val grid = GridTextMeasurer(charsPerLine = 5)

        override fun layoutLines(text: String, widthPx: Int, fontSizePx: Float): List<TextLine> {
            lastFontSizePx = fontSizePx
            return grid.layoutLines(text, widthPx, fontSizePx)
        }

        override fun charOffsetAt(
            text: String,
            widthPx: Int,
            fontSizePx: Float,
            lineHeightPx: Float,
            xPx: Float,
            yPx: Float,
        ): Int? = grid.charOffsetAt(text, widthPx, fontSizePx, lineHeightPx, xPx, yPx)
    }

    /**
     * Измеритель с переносом по словам: строка не длиннее [maxChars] символов, слова не рвутся;
     * границы строк — концы слов (завершающие пробелы в строку не входят).
     */
    private class WordWrapMeasurer(private val maxChars: Int) : TextMeasurer {
        // Хит-тестинг в тестах пагинации не используется — делегируем сетке.
        private val grid = GridTextMeasurer(charsPerLine = 10)

        override fun charOffsetAt(
            text: String,
            widthPx: Int,
            fontSizePx: Float,
            lineHeightPx: Float,
            xPx: Float,
            yPx: Float,
        ): Int? = grid.charOffsetAt(text, widthPx, fontSizePx, lineHeightPx, xPx, yPx)

        override fun layoutLines(text: String, widthPx: Int, fontSizePx: Float): List<TextLine> {
            if (text.isEmpty()) return emptyList()
            val lines = mutableListOf<TextLine>()
            var lineStart = 0
            var wordEnd = 0 // конец последнего слова текущей строки
            var cursor = 0
            while (cursor < text.length) {
                val spaceIdx = text.indexOf(' ', cursor)
                val nextWordEnd = if (spaceIdx == -1) text.length else spaceIdx
                val exceeds = nextWordEnd - lineStart > maxChars && wordEnd > lineStart
                if (exceeds) {
                    lines += TextLine(lineStart, wordEnd)
                    // Новая строка начинается после пробелов.
                    var start = wordEnd
                    while (start < text.length && text[start] == ' ') start++
                    lineStart = start
                    cursor = start
                    wordEnd = 0
                } else {
                    wordEnd = nextWordEnd
                    cursor = if (spaceIdx == -1) text.length else spaceIdx + 1
                }
            }
            if (wordEnd > lineStart) lines += TextLine(lineStart, wordEnd)
            return lines
        }
    }
}