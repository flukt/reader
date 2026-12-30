package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TapResolverTest {

    // Сетка: 10 символов в строке, 10px на символ; высота строки — из PageConfig (13.5px).
    private val measurer = GridTextMeasurer(charsPerLine = 10, charWidthPx = 10f)
    private val resolver = TapResolver(measurer)

    private val config = PageConfig(widthPx = 1000, heightPx = 500, marginPx = 0, fontSizePx = 10f)

    // «Текст [1] продолжение» => 21 символ; строки расклада: [0,10), [10,20), [20,21).
    private val paragraph = Block.Text(
        listOf(
            Span("Текст "),                   // [0, 6)
            Span("[1]", footnoteId = "fn1"),  // [6, 9)
            Span(" продолжение"),             // [9, 21)
        ),
    )

    private fun paginate(vararg blocks: Block): List<Page> =
        PaginationEngine(measurer).paginate(Chapter("ch", null, blocks.toList()), config)

    @Test
    fun `tap on plain span returns it`() {
        val placed = paginate(paragraph)[0].blocks.single()
        // x=20 => символ 2 строки 0 => span «Текст ».
        val span = resolver.resolveSpan(placed, config, xPx = 20f, yPx = 5f)
        assertEquals("Текст ", span?.text)
        assertNull(span?.footnoteId)
    }

    @Test
    fun `tap on footnote reference returns span with footnoteId`() {
        val placed = paginate(paragraph)[0].blocks.single()
        // «[1]» покрывает символы 6..8: строка 0, x=65 => символ 6.
        val span = resolver.resolveSpan(placed, config, xPx = 65f, yPx = 5f)
        assertEquals("[1]", span?.text)
        assertEquals("fn1", span?.footnoteId)
    }

    @Test
    fun `tap on second line resolves by line metrics`() {
        val placed = paginate(paragraph)[0].blocks.single()
        // y=25 => строка 1 ([10,20)); x=15 => символ внутри строки 1 => абсолютный оффсет 11.
        val span = resolver.resolveSpan(placed, config, xPx = 15f, yPx = 25f)
        assertEquals(" продолжение", span?.text)
    }

    @Test
    fun `footnote link on second line resolves`() {
        // «0123456789 [2]» => 14 символов; «[2]» попадает на вторую строку расклада.
        val block = Block.Text(listOf(Span("0123456789 "), Span("[2]", footnoteId = "fn2")))
        val placed = paginate(block)[0].blocks.single()
        // Строка 1 (y=25), x=15 => символ внутри строки 1 => абсолютный оффсет 11 => span «[2]» [11,14).
        val span = resolver.resolveSpan(placed, config, xPx = 15f, yPx = 25f)
        assertEquals("fn2", span?.footnoteId)
    }

    @Test
    fun `tap in sliced block accounts for char offset`() {
        // Блок на 32 символа => 4 строки; по 2 строки на страницу => слайс второй страницы [20, 32).
        val block = Block.Text(
            listOf(
                Span("a".repeat(20)),
                Span("[3]", footnoteId = "fn3"), // абсолютные символы [20, 23)
                Span("z".repeat(9)),
            ),
        )
        val twoLinesPerPage = PageConfig(
            widthPx = 1000, heightPx = 20, marginPx = 0, fontSizePx = 10f, lineHeightMultiplier = 1f,
        )
        val pages = PaginationEngine(measurer).paginate(Chapter("ch", null, listOf(block)), twoLinesPerPage)
        assertEquals(2, pages.size)
        val secondSlice = pages[1].blocks.single()
        assertEquals(20, secondSlice.charStartInBlock)

        // «[3]» начинается с 20-го символа => первый символ слайса; тап по первой строке слайса.
        val span = resolver.resolveSpan(secondSlice, twoLinesPerPage, xPx = 5f, yPx = 5f)
        assertEquals("fn3", span?.footnoteId)
    }

    @Test
    fun `tap beyond line end clamps to nearest character`() {
        val placed = paginate(paragraph)[0].blocks.single()
        // Строка 0 — 10 символов; x=200 => символ 9 строки (зажат) => span « продолжение» [9,21).
        val span = resolver.resolveSpan(placed, config, xPx = 200f, yPx = 5f)
        assertEquals(" продолжение", span?.text)
    }

    @Test
    fun `non-text blocks do not resolve`() {
        // Изображение.
        val imagePage = paginate(Block.Image(resourceRef = "i.png"))[0]
        assertNull(resolver.resolveSpan(imagePage.blocks.single(), config, 10f, 10f))

        // Таблица (даже со span'ом-сноской — хит-тестинг таблиц вне скоупа).
        val table = Block.Table(
            listOf(Block.Table.Row(listOf(Block.Table.Cell(listOf(Span("x", footnoteId = "fn")))))),
        )
        val tablePage = paginate(table)[0]
        assertNull(resolver.resolveSpan(tablePage.blocks.single(), config, 10f, 10f))

        // Заголовок (span'ов нет).
        val headingPage = paginate(Block.Heading(1, "Заголовок"))[0]
        assertNull(resolver.resolveSpan(headingPage.blocks.single(), config, 10f, 5f))
    }

    @Test
    fun `text block without spans does not resolve`() {
        val placed = PlacedBlock(
            block = Block.Text(emptyList()),
            startLineOnPage = 0,
            lineOffsetInBlock = 0,
            lineCount = 1,
        )
        assertNull(resolver.resolveSpan(placed, config, 10f, 5f))
    }

    @Test
    fun `empty slice does not resolve`() {
        val placed = PlacedBlock(
            block = paragraph,
            startLineOnPage = 0,
            lineOffsetInBlock = 0,
            lineCount = 1,
            charStartInBlock = 5,
            charEndInBlock = 5, // пустой слайс
        )
        assertNull(resolver.resolveSpan(placed, config, 10f, 5f))
    }

    @Test
    fun `font scale is applied to hit-testing`() {
        // Блок с fontScale=2: измеритель должен получить удвоенный размер шрифта.
        val recording = RecordingMeasurer()
        val resolver2 = TapResolver(recording)
        val block = Block.Text(listOf(Span("abcde")), fontScale = 2f)
        val placed = PaginationEngine(recording)
            .paginate(Chapter("ch", null, listOf(block)), config)[0].blocks.single()

        resolver2.resolveSpan(placed, config, xPx = 5f, yPx = 5f)
        assertEquals(config.fontSizePx * 2f, recording.lastFontSizePx!!)
    }

    // ---------- хит-тестинг выделения (charOffset / pointInBlock) ----------

    @Test
    fun `charOffset resolves symbol under tap`() {
        val placed = paginate(paragraph)[0].blocks.single()
        // x=20, y=5 => строка 0, символ 2.
        assertEquals(2, resolver.charOffset(placed, config, xPx = 20f, yPx = 5f))
        // x=15, y=25 => строка 1 ([10,20)), символ внутри строки 1 => абсолютный 11.
        assertEquals(11, resolver.charOffset(placed, config, xPx = 15f, yPx = 25f))
    }

    @Test
    fun `charOffset on non-text block is null`() {
        val imagePage = paginate(Block.Image(resourceRef = "i.png"))[0]
        assertNull(resolver.charOffset(imagePage.blocks.single(), config, 10f, 10f))
    }

    @Test
    fun `pointInBlock maps char to grid point`() {
        val placed = paginate(paragraph)[0].blocks.single()
        // Сетка: 10px на символ; высота строки config.lineHeightPx = 10 * 1.35 = 13.5.
        // Символ 0: строка 0, колонка 0 => (0, середина строки 0) = (0, 6).
        assertEquals(BlockPoint(0, 6), resolver.pointInBlock(placed, config, 0))
        // Символ 12: строка 1, колонка 2 => (20, 13.5 + 6.75 => 20).
        assertEquals(BlockPoint(20, 20), resolver.pointInBlock(placed, config, 12))
    }

    @Test
    fun `pointInBlock accounts for slice offset`() {
        // Слайс второй страницы [20, 32): символ 22 => смещение 2 внутри слайса.
        val block = Block.Text(
            listOf(
                Span("a".repeat(20)),
                Span("[3]", footnoteId = "fn3"),
                Span("z".repeat(9)),
            ),
        )
        val twoLinesPerPage = PageConfig(
            widthPx = 1000, heightPx = 20, marginPx = 0, fontSizePx = 10f, lineHeightMultiplier = 1f,
        )
        val pages = PaginationEngine(measurer).paginate(Chapter("ch", null, listOf(block)), twoLinesPerPage)
        val secondSlice = pages[1].blocks.single()

        // Строка 0 слайса, колонка 2 => (20, середина строки 0 при lineHeight=10 => 5).
        assertEquals(BlockPoint(20, 5), resolver.pointInBlock(secondSlice, twoLinesPerPage, 22))
    }

    @Test
    fun `pointInBlock on empty slice is null`() {
        val placed = PlacedBlock(
            block = paragraph,
            startLineOnPage = 0,
            lineOffsetInBlock = 0,
            lineCount = 1,
            charStartInBlock = 5,
            charEndInBlock = 5, // пустой слайс
        )
        assertNull(resolver.pointInBlock(placed, config, 5))
    }

    /** Измеритель, запоминающий размер шрифта последнего вызова charOffsetAt. */
    private class RecordingMeasurer : TextMeasurer {
        var lastFontSizePx: Float? = null
        override fun layoutLines(text: String, widthPx: Int, fontSizePx: Float): List<TextLine> {
            return GridTextMeasurer(charsPerLine = 10).layoutLines(text, widthPx, fontSizePx)
        }

        override fun charOffsetAt(
            text: String,
            widthPx: Int,
            fontSizePx: Float,
            lineHeightPx: Float,
            xPx: Float,
            yPx: Float,
        ): Int? {
            lastFontSizePx = fontSizePx
            return GridTextMeasurer(charsPerLine = 10).charOffsetAt(text, widthPx, fontSizePx, lineHeightPx, xPx, yPx)
        }
    }
}