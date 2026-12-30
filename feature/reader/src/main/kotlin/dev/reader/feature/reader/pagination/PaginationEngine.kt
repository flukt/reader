package dev.reader.feature.reader.pagination

import android.text.StaticLayout
import android.text.TextPaint
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.plainText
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

/** Размещённый на странице блок с учётом разрыва длинных блоков между страницами. */
data class PlacedBlock(
    val block: Block,
    /** Строка на странице, с которой начинается блок. */
    val startLineOnPage: Int,
    /** Смещение первой строки блока внутри всего блока (для блоков, разорванных на страницы). */
    val lineOffsetInBlock: Int,
    val lineCount: Int,
)

data class Page(
    val chapterId: String,
    val index: Int,
    val blocks: List<PlacedBlock>,
)

/**
 * Движок пагинации: жадно раскладывает блоки главы по страницам.
 * Блоки длиннее страницы разрезаются по строкам (символьная точность разрыва —
 * TODO этапа реализации: сейчас граница определяется только числом строк).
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
            val text = block.plainText()
            if (text.isBlank()) continue // пустые блоки строк не занимают (отступы — TODO)

            var lines = measurer.lineCount(text, config.contentWidthPx, config.fontSizePx)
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
        flush()

        return pages.ifEmpty { listOf(Page(chapter.id, index = 0, blocks = emptyList())) }
    }
}