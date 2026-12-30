package dev.reader.feature.reader.pagination

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Табличные тесты границ слов и валидации диапазона выделения. */
class TextSelectionTest {

    @Test
    fun `word range inside a word`() {
        // offset 3 — внутри «Текст» [0, 5).
        assertEquals(0..4, wordRangeAt("Текст [1] продолжение", 3))
    }

    @Test
    fun `word range on punctuation takes word to the right`() {
        // offset 8 — «]»: ближайшее слово справа — «продолжение» [10, 21).
        assertEquals(10..20, wordRangeAt("Текст [1] продолжение", 8))
    }

    @Test
    fun `word range on space takes word to the right`() {
        // offset 5 — пробел между «Текст» и «[1]»: слово справа — цифра «1» [7, 8)
        // («[» — пунктуация, в слово не входит).
        assertEquals(7..7, wordRangeAt("Текст [1] продолжение", 5))
    }

    @Test
    fun `word range after last word takes word to the left`() {
        // offset за концом текста зажимается; ближайшее слово слева — «продолжение».
        assertEquals(10..20, wordRangeAt("Текст [1] продолжение", 30))
    }

    @Test
    fun `word range on trailing punctuation takes word to the left`() {
        // offset 3 — точка в конце: слова справа нет, слово слева — «абв» [0, 3).
        assertEquals(0..2, wordRangeAt("абв.", 3))
    }

    @Test
    fun `word range includes digits and latin`() {
        // «abc123 xyz»: буквы и цифры — одно слово [0, 6); «xyz» — [7, 10).
        assertEquals(0..5, wordRangeAt("abc123 xyz", 4))
        assertEquals(7..9, wordRangeAt("abc123 xyz", 10))
    }

    @Test
    fun `word range on empty text is null`() {
        assertNull(wordRangeAt("", 0))
    }

    @Test
    fun `word range without words is null`() {
        assertNull(wordRangeAt(".,;! ", 2))
    }

    @Test
    fun `word range clamps offset to text`() {
        assertEquals(0..4, wordRangeAt("Текст", -5))
        assertEquals(0..4, wordRangeAt("Текст", 100))
    }

    @Test
    fun `selection requires ordered bounds`() {
        val ok = TextSelection(2, 5)
        assertEquals(2, ok.charStart)
        assertEquals(5, ok.charEnd)
        assertTrue(!ok.isEmpty)

        val empty = TextSelection(3, 3)
        assertTrue(empty.isEmpty)

        try {
            TextSelection(5, 2)
            throw AssertionError("ожидался IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // ок
        }
    }
}
