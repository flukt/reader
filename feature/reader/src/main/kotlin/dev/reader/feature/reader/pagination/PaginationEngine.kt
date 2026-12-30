package dev.reader.feature.reader.pagination

import android.text.StaticLayout
import android.text.TextPaint
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.plainText
import kotlin.math.ceil
import kotlin.math.max

/** Измерение текста: сколько строк займёт текст при данной ширине и размере шрифта (px). */
fun interface TextMeasurer {
    fun lineCount(text: String, widthPx: Int, fontSizePx: Float): Int
}

/** Реализация на android.text.StaticLayout (продакшен). */
class StaticLayoutTextMeasurer : TextMeasurer {
    private val paint = TextPaint()

    override fun lineCount(text: String, widthPx: Int, fontSizePx: Float): Int {
        if (text.isBlank() || widthPx <= 0) return 0
        paint.textSize = fontSizePx
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx).build()
        return layout.lineCount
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
 * Для текстовых блоков [lineCount]/[lineOffsetInBlock] — строки; для таблиц
 * ([Block.Table]) — строки таблицы со смещением в [rowOffsetInBlock];
 * для изображений блок размещается целиком (lineOffsetInBlock = 0).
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
)

data class Page(
    val chapterId: String,
    val index: Int,
    val blocks: List<PlacedBlock>,
)

/**
 * Движок пагинации: жадно раскладывает блоки главы по страницам.
 *
 *  - текст/заголовки режутся по строкам между страницами;
 *  - изображения ([Block.Image]) не режутся: если не помещаются в остаток страницы —
 *    переносятся на следующую целиком (выше страницы — переполнение с прокруткой);
 *  - таблицы ([Block.Table]) режутся по строкам ячеек.
 *
 * Символьная точность разрыва текста — TODO этапа реализации: сейчас граница
 * определяется только числом строк.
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
                    var lines = measurer.lineCount(text, config.contentWidthPx, fontSizePx)
                    if (lines <= 0) lines = 1

                    var offsetInBlock = 0
                    while (offsetInBlock < lines) {
                        val free = config.linesPerPage - usedLines
                        if (free <= 0) {
                            flush()
                            continue
                        }
                        val take = minOf(lines - offsetInBlock, free)
                        current += PlacedBlock(
                            block = block,
                            startLineOnPage = usedLines,
                            lineOffsetInBlock = offsetInBlock,
                            lineCount = take,
                        )
                        usedLines += take
                        offsetInBlock += take
                        if (offsetInBlock < lines) flush()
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
