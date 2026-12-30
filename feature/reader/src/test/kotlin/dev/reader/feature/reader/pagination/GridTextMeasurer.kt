package dev.reader.feature.reader.pagination

import kotlin.math.ceil

/**
 * Детерминированный «сеточный» измеритель для юнит-тестов: моноширинный шрифт,
 * [charsPerLine] символов в строке. [layoutLines] режет текст на фиксированные куски;
 * [charOffsetAt] отображает точку (x, y) в символ по сетке: строка = y / lineHeightPx
 * (высота строки рендера), символ внутри строки = x / charWidthPx. Координаты зажимаются
 * к ближайшим строке/символу — как в StaticLayout.
 */
class GridTextMeasurer(
    private val charsPerLine: Int,
    private val charWidthPx: Float = 10f,
) : TextMeasurer {

    init {
        require(charsPerLine > 0) { "charsPerLine must be positive" }
    }

    override fun layoutLines(text: String, widthPx: Int, fontSizePx: Float): List<TextLine> {
        if (text.isEmpty()) return emptyList()
        val lineCount = ceil(text.length.toDouble() / charsPerLine).toInt()
        return (0 until lineCount).map { i ->
            val start = i * charsPerLine
            TextLine(start, minOf(start + charsPerLine, text.length))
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
        val lines = layoutLines(text, widthPx, fontSizePx)
        if (lines.isEmpty()) return null
        val lineIndex = (yPx / lineHeightPx).toInt().coerceIn(0, lines.size - 1)
        val line = lines[lineIndex]
        val lineLength = line.endChar - line.startChar
        val offsetInLine = (xPx / charWidthPx).toInt().coerceIn(0, maxOf(0, lineLength - 1))
        return line.startChar + offsetInLine
    }

    override fun pointAtChar(
        text: String,
        widthPx: Int,
        fontSizePx: Float,
        lineHeightPx: Float,
        charOffset: Int,
    ): BlockPoint? {
        if (text.isEmpty()) return null
        val offset = charOffset.coerceIn(0, text.length - 1)
        val lineIndex = offset / charsPerLine
        val column = offset % charsPerLine
        // Точка — слева от символа, по вертикали середина строки сетки.
        return BlockPoint(column * charWidthPx.toInt(), (lineIndex * lineHeightPx + lineHeightPx / 2f).toInt())
    }
}