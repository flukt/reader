package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Span
import dev.reader.bookio.api.model.plainText

/**
 * Разрешение тапа по текстовому блоку в span (для всплывающих сносок) и хит-тестинг
 * выделения текста.
 *
 * Хит-тестинг — по метрикам [TextMeasurer] (продакшен — StaticLayout): координаты приходят
 * локальными блоку (pointerInput внутри блока), резолвер раскладывает символьный слайс
 * блока и находит символ под точкой. Не-текстовые блоки (таблицы, изображения, заголовки)
 * не резолвятся — null.
 */
class TapResolver(private val measurer: TextMeasurer) {

    /**
     * @param placed блок, размещённый на странице (с символьным слайсом [PlacedBlock.charStartInBlock],
     *   [PlacedBlock.charEndInBlock]).
     * @param config геометрия страницы (ширина контента и размер шрифта).
     * @param xPx координата тапа относительно левого края блока.
     * @param yPx координата тапа относительно верхнего края блока.
     * @return span под тапом или null, если блок не текстовый/без span'ов/пустого слайса.
     */
    fun resolveSpan(placed: PlacedBlock, config: PageConfig, xPx: Float, yPx: Float): Span? {
        val (slice, from) = sliceOf(placed, config) ?: return null
        val block = placed.block as Block.Text

        // Раскладываем слайс: он начинается с границы строки расклада, поэтому его переносы
        // совпадают с переносами полного текста блока. Высота строки — та же, что у рендера
        // (Compose кладёт строки ровно по config.lineHeightPx * fontScale).
        val offsetInSlice = charOffsetInSlice(slice, block, config, xPx, yPx) ?: return null
        val offsetInText = (from + offsetInSlice).coerceIn(0, block.plainText().length - 1)

        var accumulated = 0
        for (span in block.spans) {
            if (offsetInText < accumulated + span.text.length) return span
            accumulated += span.text.length
        }
        return block.spans.lastOrNull()
    }

    /**
     * Символьное смещение в тексте блока под точкой тапа (для выделения слова по долгому тапу).
     * null — блок не текстовый или слайс пуст.
     */
    fun charOffset(placed: PlacedBlock, config: PageConfig, xPx: Float, yPx: Float): Int? {
        val (slice, from) = sliceOf(placed, config) ?: return null
        val block = placed.block as Block.Text
        val offsetInSlice = charOffsetInSlice(slice, block, config, xPx, yPx) ?: return null
        return (from + offsetInSlice).coerceIn(0, block.plainText().length - 1)
    }

    /**
     * Точка в локальных координатах блока для символа текста блока — позиции маркеров
     * выделения. null — блок не текстовый или слайс пуст.
     */
    fun pointInBlock(placed: PlacedBlock, config: PageConfig, charOffsetInText: Int): BlockPoint? {
        val (slice, from) = sliceOf(placed, config) ?: return null
        val block = placed.block as Block.Text
        val offsetInSlice = (charOffsetInText - from).coerceIn(0, slice.length - 1)
        return measurer.pointAtChar(
            text = slice,
            widthPx = config.contentWidthPx,
            fontSizePx = config.fontSizePx * (block.fontScale ?: 1f),
            lineHeightPx = config.lineHeightPx * (block.fontScale ?: 1f),
            charOffset = offsetInSlice,
        )
    }

    /** Символьный слайс блока и его начало в полном тексте; null — не текст/пустой слайс. */
    private fun sliceOf(placed: PlacedBlock, config: PageConfig): Pair<String, Int>? {
        val block = placed.block as? Block.Text ?: return null
        if (block.spans.isEmpty()) return null
        val text = block.plainText()
        val from = placed.charStartInBlock.coerceIn(0, text.length)
        val until = placed.charEndInBlock.coerceIn(from, text.length)
        if (from == until) return null
        return text.substring(from, until) to from
    }

    private fun charOffsetInSlice(slice: String, block: Block.Text, config: PageConfig, xPx: Float, yPx: Float): Int? =
        measurer.charOffsetAt(
            text = slice,
            widthPx = config.contentWidthPx,
            fontSizePx = config.fontSizePx * (block.fontScale ?: 1f),
            lineHeightPx = config.lineHeightPx * (block.fontScale ?: 1f),
            xPx = xPx,
            yPx = yPx,
        )
}