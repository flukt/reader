package dev.reader.feature.reader.tts

/** Границы предложения в plain-тексте: [start] включительно, [endExclusive] исключительно. */
data class SentenceRange(val start: Int, val endExclusive: Int) {
    init {
        require(start in 0..endExclusive) { "start must be in 0..endExclusive" }
    }
}

/**
 * Разбиение текста на предложения (ru/en): граница — после `.!?…` (с учётом закрывающих
 * кавычек/скобок), если далее пробел или конец текста. Точка между цифрами («10.00»,
 * «1.5») границей не считается. Границы диапазона обрезаются по пробельным символам.
 */
fun splitSentenceRanges(text: String): List<SentenceRange> {
    if (text.isBlank()) return emptyList()
    val result = mutableListOf<SentenceRange>()
    var i = 0
    while (i < text.length) {
        // Пропускаем пробелы между предложениями.
        while (i < text.length && text[i].isWhitespace()) i++
        if (i >= text.length) break
        val start = i

        // Ищем конец предложения: терминальная пунктуация + закрывающие кавычки/скобки,
        // после которых пробел или конец текста.
        var end = -1
        while (i < text.length) {
            val c = text[i]
            if (c == '.' || c == '!' || c == '?' || c == '…') {
                // Точка между цифрами — дробная часть числа, не граница предложения.
                val isDecimalDot = c == '.' &&
                    i > 0 && text[i - 1].isDigit() &&
                    i + 1 < text.length && text[i + 1].isDigit()
                if (!isDecimalDot) {
                    var j = i + 1
                    while (j < text.length && text[j] in "\"»')") j++
                    if (j >= text.length || text[j].isWhitespace()) {
                        end = i + 1 // пунктуация входит в предложение
                        i = j
                        break
                    }
                }
            }
            i++
        }
        if (end == -1) {
            // Последнее предложение без терминальной пунктуации.
            end = text.length
            i = text.length
        }

        // Обрезаем хвостовые пробелы от границы.
        var trimmedEnd = end
        while (trimmedEnd > start && text[trimmedEnd - 1].isWhitespace()) trimmedEnd--
        if (trimmedEnd > start) result += SentenceRange(start, trimmedEnd)
    }
    return result
}
