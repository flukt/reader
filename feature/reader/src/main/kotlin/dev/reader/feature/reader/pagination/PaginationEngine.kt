package dev.reader.feature.reader.pagination

import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.plainText
import kotlin.math.ceil
import kotlin.math.max

/** Строка текста: символьные границы [startChar, endChar) внутри текста блока. */
data class TextLine(val startChar: Int, val endChar: Int)

/**
 * Измерение текста для пагинации и хит-тестинга тапов.
 * Продакшен-реализация — [StaticLayoutTextMeasurer]; юнит-тесты используют фейки.
 */
interface TextMeasurer {
    /** Полный расклад текста по строкам: границы каждой строки в символах (перенос по словам, без переносов). */
    fun layoutLines(text: String, widthPx: Int, fontSizePx: Float): List<TextLine>

    /**
     * Символьное смещение в точке (xPx, yPx) относительно верхнего левого угла текстового блока.
     *
     * Строка определяется по [lineHeightPx] — высоте строки рендера (Compose кладёт строки
     * ровно по ней), а символьное смещение внутри строки — по горизонтальным метрикам расклада:
     * переносы у движков совпадают, различается лишь межстрочный интервал. Координаты за
     * пределами расклада зажимаются к ближайшей строке/символу; null — для пустого текста.
     */
    fun charOffsetAt(
        text: String,
        widthPx: Int,
        fontSizePx: Float,
        lineHeightPx: Float,
        xPx: Float,
        yPx: Float,
    ): Int?

    /** Сколько строк займёт текст (производно от [layoutLines]). */
    fun lineCount(text: String, widthPx: Int, fontSizePx: Float): Int = layoutLines(text, widthPx, fontSizePx).size

    /**
     * Точка (x, y) в локальных координатах блока для символа [charOffset] — обратное
     * отображение к [charOffsetAt]: позиции маркеров выделения текста. null — для пустого текста.
     * Реализациям, которым позиции маркеров не нужны (тестовые фейки), можно не переопределять.
     */
    fun pointAtChar(
        text: String,
        widthPx: Int,
        fontSizePx: Float,
        lineHeightPx: Float,
        charOffset: Int,
    ): BlockPoint? = null
}

/**
 * Реализация на android.text.StaticLayout (продакшен).
 *
 * [bodyTypeface] — шрифт основного текста книги: тот же, что у Compose-рендера
 * (`FontFamily.Serif` в теме designsystem). Расхождения метрик шрифтов между
 * измерением и рендером ломают и переносы строк, и хит-тестинг тапов.
 */
class StaticLayoutTextMeasurer(
    bodyTypeface: Typeface = Typeface.SERIF,
) : TextMeasurer {
    private val paint = TextPaint().apply { typeface = bodyTypeface }

    override fun layoutLines(text: String, widthPx: Int, fontSizePx: Float): List<TextLine> {
        if (text.isEmpty() || widthPx <= 0) return emptyList()
        val layout = buildLayout(text, widthPx, fontSizePx)
        return (0 until layout.lineCount).map { i ->
            TextLine(layout.getLineStart(i), layout.getLineEnd(i))
        }
    }

    override fun charOffsetAt(
        text: String,
        widthPx: Int,
        fontSizePx: Float,
        lineHeightPx: Float,
        xPx: Float,
        yPx: Float,
    ): Int? {
        if (text.isEmpty() || widthPx <= 0) return null
        val layout = buildLayout(text, widthPx, fontSizePx)
        // Строка — по высоте строки рендера (Compose кладёт строки ровно по ней);
        // символ внутри строки — по горизонтальным метрикам расклада.
        val line = if (lineHeightPx > 0f) {
            (yPx / lineHeightPx).toInt().coerceIn(0, layout.lineCount - 1)
        } else {
            layout.getLineForVertical(yPx.toInt())
        }
        return layout.getOffsetForHorizontal(line, xPx)
    }

    private fun buildLayout(text: String, widthPx: Int, fontSizePx: Float): StaticLayout {
        paint.textSize = fontSizePx
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx).build()
    }

    override fun pointAtChar(
        text: String,
        widthPx: Int,
        fontSizePx: Float,
        lineHeightPx: Float,
        charOffset: Int,
    ): BlockPoint? {
        if (text.isEmpty() || widthPx <= 0) return null
        val layout = buildLayout(text, widthPx, fontSizePx)
        val offset = charOffset.coerceIn(0, text.length - 1)
        val line = layout.getLineForOffset(offset)
        // x — горизонтальная метрика символа; y — середина строки расклада.
        val x = layout.getPrimaryHorizontal(offset)
        val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
        return BlockPoint(x.toInt(), y.toInt())
    }
}

/** Геометрия страницы читалки. */
data class PageConfig(
    val widthPx: Int,
    val heightPx: Int,
    val marginPx: Int = 24,
    val fontSizePx: Float = 24f,
    val lineHeightMultiplier: Float = 1.35f,
) {
    init {
        require(widthPx > 0 && heightPx > 0) { "page size must be positive" }
        require(fontSizePx > 0f) { "fontSizePx must be positive" }
    }

    val contentWidthPx: Int get() = widthPx - 2 * marginPx
    val lineHeightPx: Float get() = fontSizePx * lineHeightMultiplier

    /** Сколько строк текста помещается на странице. */
    val linesPerPage: Int
        get() = max(1, ((heightPx - 2f * marginPx) / lineHeightPx).toInt())
}

/**
 * Размещённый на странице блок с учётом разрыва длинных блоков между страницами.
 *
 * Для текстовых блоков [lineCount]/[lineOffsetInBlock] — строки; символьный слайс блока —
 * [charStartInBlock, charEndInBlock) (границы совпадают с границами строк расклада,
 * поэтому слова не рвутся между страницами). Для таблиц ([Block.Table]) — строки таблицы
 * со смещением в [rowOffsetInBlock]; для изображений блок размещается целиком.
 */
data class PlacedBlock(
    val block: Block,
    /** Строка на странице, с которой начинается блок. */
    val startLineOnPage: Int,
    /** Смещение первой строки блока внутри всего блока (для блоков, разорванных на страницы). */
    val lineOffsetInBlock: Int,
    /** Число строк (текст) или строк таблицы (таблица), размещённых на странице. */
    val lineCount: Int,
    /** Смещение первой строки таблицы внутри [Block.Table.rows]; 0 — для остальных блоков. */
    val rowOffsetInBlock: Int = 0,
    /** Начало символьного слайса блока; осмысленно для [Block.Text]/[Block.Heading]. */
    val charStartInBlock: Int = 0,
    /** Конец символьного слайса блока (исключая); осмысленно для [Block.Text]/[Block.Heading]. */
    val charEndInBlock: Int = 0,
)

data class Page(
    val chapterId: String,
    val index: Int,
    val blocks: List<PlacedBlock>,
)

/**
 * Движок пагинации: жадно раскладывает блоки главы по страницам.
 *
 *  - текст/заголовки режутся по строкам между страницами; граница слайса — начало строки
 *    расклада (слово не рвётся), слайсы тайлятся по тексту блока ровно один раз;
 *  - изображения ([Block.Image]) не режутся: если не помещаются в остаток страницы —
 *    переносятся на следующую целиком (выше страницы — переполнение с прокруткой);
 *  - таблицы ([Block.Table]) режутся по строкам ячеек.
 */
class PaginationEngine(private val measurer: TextMeasurer) {

    fun paginate(chapter: Chapter, config: PageConfig): List<Page> {
        if (chapter.blocks.isEmpty()) {
            return listOf(Page(chapter.id, index = 0, blocks = emptyList()))
        }

        val pages = mutableListOf<Page>()
        var current = mutableListOf<PlacedBlock>()
        var usedLines = 0

        fun flush() {
            if (current.isNotEmpty()) {
                pages += Page(chapter.id, index = pages.size, blocks = current.toList())
                current = mutableListOf()
                usedLines = 0
            }
        }

        for (block in chapter.blocks) {
            when (block) {
                is Block.Image -> {
                    val lines = imageLineCount(block, config)
                    // Изображение не режется: не влезает в остаток — переносим на следующую страницу.
                    if (lines > config.linesPerPage - usedLines) flush()
                    current += PlacedBlock(
                        block = block,
                        startLineOnPage = usedLines,
                        lineOffsetInBlock = 0,
                        lineCount = lines,
                    )
                    usedLines += lines
                }

                is Block.Table -> {
                    val rowLines = block.rows.map { row -> rowLineCount(row, config) }
                    var rowIndex = 0
                    while (rowIndex < rowLines.size) {
                        val free = config.linesPerPage - usedLines
                        if (free <= 0) {
                            flush()
                            continue
                        }
                        // Жадно упаковываем строки таблицы в остаток страницы.
                        var take = 0
                        var linesTaken = 0
                        while (rowIndex + take < rowLines.size &&
                            linesTaken + rowLines[rowIndex + take] <= free
                        ) {
                            linesTaken += rowLines[rowIndex + take]
                            take++
                        }
                        if (take == 0) {
                            // Одна строка не влезает в остаток: переносим; если и на пустой
                            // странице не влезает — размещаем с переполнением (прокрутка).
                            if (usedLines > 0) {
                                flush()
                                continue
                            }
                            take = 1
                            linesTaken = rowLines[rowIndex]
                        }
                        current += PlacedBlock(
                            block = block,
                            startLineOnPage = usedLines,
                            lineOffsetInBlock = rowIndex,
                            lineCount = take,
                            rowOffsetInBlock = rowIndex,
                        )
                        usedLines += linesTaken
                        rowIndex += take
                    }
                }

                else -> {
                    val text = block.plainText()
                    if (text.isBlank()) continue // пустые блоки строк не занимают (отступы — TODO)

                    // CSS-сабсет font-size: множитель блока применяется к размеру шрифта страницы.
                    val fontSizePx = config.fontSizePx * ((block as? Block.Text)?.fontScale ?: 1f)
                    val lines = measurer.layoutLines(text, config.contentWidthPx, fontSizePx)
                    if (lines.isEmpty()) continue

                    var lineOffset = 0
                    while (lineOffset < lines.size) {
                        val free = config.linesPerPage - usedLines
                        if (free <= 0) {
                            flush()
                            continue
                        }
                        val take = minOf(lines.size - lineOffset, free)
                        // Границы слайса — границы строк расклада: слово не рвётся между страницами.
                        // Конец слайса = начало следующей строки (или конец текста): гарантируем,
                        // что на границе страниц не теряется ни один символ (включая завершающие пробелы).
                        val charStart = lines[lineOffset].startChar
                        val charEnd =
                            if (lineOffset + take < lines.size) lines[lineOffset + take].startChar
                            else text.length
                        current += PlacedBlock(
                            block = block,
                            startLineOnPage = usedLines,
                            lineOffsetInBlock = lineOffset,
                            lineCount = take,
                            charStartInBlock = charStart,
                            charEndInBlock = charEnd,
                        )
                        usedLines += take
                        lineOffset += take
                        if (lineOffset < lines.size) flush()
                    }
                }
            }
        }
        flush()

        return pages.ifEmpty { listOf(Page(chapter.id, index = 0, blocks = emptyList())) }
    }

    /** Высота изображения в строках: из пропорций widthPx/heightPx; без размеров — по alt-тексту. */
    private fun imageLineCount(image: Block.Image, config: PageConfig): Int {
        val width = image.widthPx
        val height = image.heightPx
        if (width != null && height != null && width > 0 && height > 0) {
            val imageHeightPx = config.contentWidthPx.toFloat() * height / width
            return max(1, ceil(imageHeightPx / config.lineHeightPx).toInt())
        }
        // Размеры неизвестны: меряем alt-текст; заглушка всё равно занимает место (минимум 1 строка).
        val alt = image.altText.orEmpty()
        if (alt.isBlank()) return 1
        return max(1, measurer.lineCount(alt, config.contentWidthPx, config.fontSizePx))
    }

    /** Высота строки таблицы в строках: максимум по ячейкам (каждая ячейка — своя колонка ширины). */
    private fun rowLineCount(row: Block.Table.Row, config: PageConfig): Int {
        val cellWidth = max(1, config.contentWidthPx / max(1, row.cells.size))
        val maxLines = row.cells.maxOfOrNull { cell ->
            val text = cell.spans.joinToString("") { it.text }
            if (text.isBlank()) 0 else measurer.lineCount(text, cellWidth, config.fontSizePx)
        } ?: 0
        return max(1, maxLines)
    }
}