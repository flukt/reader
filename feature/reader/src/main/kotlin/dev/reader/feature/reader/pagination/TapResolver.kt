package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Span
import dev.reader.bookio.api.model.plainText
import kotlin.math.max

/**
 * Разрешение тапа по странице в span (для всплывающих сносок).
 *
 * Скелет использует равномерную approximation «символов на строку»;
 * точный hit-testing через метрики StaticLayout — TODO этапа реализации.
 */
class TapResolver {

    /**
     * @param lineIndex строка на странице (0-based, отсчёт от верхнего края контента)
     * @param charOffsetInLine примерное смещение в символах внутри строки
     * @return span под тапом или null, если тап пришёлся мимо текста/сносок
     */
    fun resolveSpan(page: Page, lineIndex: Int, charOffsetInLine: Int): Span? {
        if (lineIndex < 0 || charOffsetInLine < 0) return null

        val placed = page.blocks.firstOrNull {
            lineIndex in it.startLineOnPage until (it.startLineOnPage + it.lineCount)
        } ?: return null

        val text = placed.block.plainText()
        if (text.isBlank()) return null

        val totalLines = placed.lineCount
        val charsPerLine = max(1, (text.length + totalLines - 1) / totalLines) // ceil
        val lineInBlock = (lineIndex - placed.startLineOnPage) + placed.lineOffsetInBlock
        val offsetInText = (lineInBlock * charsPerLine + charOffsetInLine).coerceIn(0, text.length - 1)

        val spans = (placed.block as? Block.Text)?.spans ?: return null
        var accumulated = 0
        for (span in spans) {
            if (offsetInText < accumulated + span.text.length) return span
            accumulated += span.text.length
        }
        return spans.lastOrNull()
    }
}