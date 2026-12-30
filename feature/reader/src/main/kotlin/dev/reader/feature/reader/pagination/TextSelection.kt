package dev.reader.feature.reader.pagination

/** Точка в локальных координатах блока (px) — позиции маркеров выделения. */
data class BlockPoint(val x: Int, val y: Int)

/**
 * Диапазон выделения внутри plain-текста блока: [charStart] включительно,
 * [charEnd] исключительно (как границы символьных слайсов страниц).
 */
data class TextSelection(val charStart: Int, val charEnd: Int) {
    init {
        require(charStart in 0..charEnd) { "charStart must be in 0..charEnd" }
    }

    val isEmpty: Boolean get() = charStart == charEnd
}

/** Какой маркер выделения перетаскивают (начало/конец диапазона). */
enum class SelectionHandle { START, END }

/**
 * Границы слова вокруг [offset]: непрерывные буквы/цифры (Unicode, включая кириллицу).
 * Если offset попадает на пробел/пунктуацию — берётся ближайшее слово справа,
 * при его отсутствии — слева. null — если в тексте нет ни одного слова.
 */
fun wordRangeAt(text: String, offset: Int): IntRange? {
    if (text.isEmpty()) return null
    val pos = offset.coerceIn(0, text.length - 1)
    if (text[pos].isLetterOrDigit()) {
        var start = pos
        while (start > 0 && text[start - 1].isLetterOrDigit()) start--
        var end = pos
        while (end + 1 < text.length && text[end + 1].isLetterOrDigit()) end++
        return start..end
    }
    // Пробел/пунктуация: слово справа от позиции.
    var right = pos
    while (right < text.length && !text[right].isLetterOrDigit()) right++
    if (right < text.length) {
        var end = right
        while (end + 1 < text.length && text[end + 1].isLetterOrDigit()) end++
        return right..end
    }
    // Слова справа нет — ближайшее слово слева.
    var left = pos
    while (left >= 0 && !text[left].isLetterOrDigit()) left--
    if (left < 0) return null
    var start = left
    while (start > 0 && text[start - 1].isLetterOrDigit()) start--
    return start..left
}