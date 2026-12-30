package dev.reader.feature.reader.pagination

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Span

/**
 * Срез текста блока для рендера страницы: span'ы, пересекающие [from, until), режутся
 * по границам слайса. Span, переходящий через границу, попадает в два слайса (каждый —
 * со своей частью), сохраняя стили и [Span.footnoteId] (тап по части ссылки-сноски
 * должен открывать попап).
 */
fun Block.Text.slicedSpans(from: Int, until: Int): List<Span> {
    if (spans.isEmpty() || from >= until) return emptyList()
    val result = mutableListOf<Span>()
    var position = 0
    for (span in spans) {
        val spanStart = position
        val spanEnd = position + span.text.length
        position = spanEnd
        // Нет пересечения со слайсом: span целиком до него или после него.
        if (spanEnd <= from || spanStart >= until) continue
        val startInSpan = (from - spanStart).coerceAtLeast(0)
        val endInSpan = (until - spanStart).coerceAtMost(span.text.length)
        result += Span(
            text = span.text.substring(startInSpan, endInSpan),
            bold = span.bold,
            italic = span.italic,
            footnoteId = span.footnoteId,
        )
    }
    return result
}