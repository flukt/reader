package dev.reader.feature.reader.tts

import org.junit.Assert.assertEquals
import org.junit.Test

/** Табличные тесты разбиения на предложения (ru/en пунктуация). */
class SentenceSplitterTest {

    private fun textsOf(text: String): List<String> =
        splitSentenceRanges(text).map { text.substring(it.start, it.endExclusive) }

    @Test
    fun `splits on dot question exclamation`() {
        assertEquals(
            listOf("Привет.", "Как дела?", "Хорошо!"),
            textsOf("Привет. Как дела? Хорошо!"),
        )
    }

    @Test
    fun `ellipsis is one boundary`() {
        assertEquals(listOf("Раз...", "Два...", "Три"), textsOf("Раз... Два... Три"))
    }

    @Test
    fun `decimal numbers are not split`() {
        assertEquals(listOf("Цена 1.5 рубля."), textsOf("Цена 1.5 рубля."))
        assertEquals(listOf("Итого 10.00 и 3.14."), textsOf("Итого 10.00 и 3.14."))
    }

    @Test
    fun `last sentence without punctuation is kept`() {
        assertEquals(listOf("Первое.", "Хвост без точки"), textsOf("Первое. Хвост без точки"))
    }

    @Test
    fun `closing quotes do not break boundary`() {
        // «Ушёл». — точка после закрывающей кавычки: граница после всего скопленного.
        assertEquals(listOf("Сказал он.", "«Ушёл»."), textsOf("Сказал он. «Ушёл»."))
    }

    @Test
    fun `ranges skip whitespace between sentences`() {
        val text = "Первое.   Второе"
        val ranges = splitSentenceRanges(text)
        assertEquals(2, ranges.size)
        // Границы включают пунктуацию, пробелы между предложениями отброшены.
        assertEquals("Первое.", text.substring(ranges[0].start, ranges[0].endExclusive))
        assertEquals("Второе", text.substring(ranges[1].start, ranges[1].endExclusive))
    }

    @Test
    fun `empty and blank text yields no sentences`() {
        assertEquals(emptyList<SentenceRange>(), splitSentenceRanges(""))
        assertEquals(emptyList<SentenceRange>(), splitSentenceRanges("   \n\t "))
    }

    @Test
    fun `single word without punctuation`() {
        assertEquals(listOf("Раз"), textsOf("Раз"))
    }
}
