package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Span
import dev.reader.bookio.api.model.plainText

/**
 * Разрешение тапа по текстовому блоку в span (для всплывающих сносок).
 *
 * Хит-тестинг — по метрикам [TextMeasurer] (продакшен — StaticLayout): тап приходит
 * в локальных координатах блока (pointerInput внутри блока), резолвер раскладывает
 * символьный слайс блока и находит символ под точкой. Не-текстовые блоки (таблицы,
 * изображения, заголовки) не резолвятся — null.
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
        val block = placed.block as? Block.Text ?: return null
        if (block.spans.isEmpty()) return null

        val text = block.plainText()
        val from = placed.charStartInBlock.coerceIn(0, text.length)
        val until = placed.charEndInBlock.coerceIn(from, text.length)
        if (from == until) return null

        // Раскладываем слайс: он начинается с границы строки расклада, поэтому его переносы
        // совпадают с переносами полного текста блока. Высота строки — та же, что у рендера
        // (Compose кладёт строки ровно по config.lineHeightPx * fontScale).
        val slice = text.substring(from, until)
        val fontScale = block.fontScale ?: 1f
        val fontSizePx = config.fontSizePx * fontScale
        val lineHeightPx = config.lineHeightPx * fontScale
        val offsetInSlice = measurer.charOffsetAt(slice, config.contentWidthPx, fontSizePx, lineHeightPx, xPx, yPx)
            ?: return null
        val offsetInText = (from + offsetInSlice).coerceIn(0, text.length - 1)

        var accumulated = 0
        for (span in block.spans) {
            if (offsetInText < accumulated + span.text.length) return span
            accumulated += span.text.length
        }
        return block.spans.lastOrNull()
    }
}