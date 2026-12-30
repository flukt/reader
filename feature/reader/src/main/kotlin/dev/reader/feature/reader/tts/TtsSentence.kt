package dev.reader.feature.reader.tts

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.plainText

/**
 * Предложение главы для озвучки: блок в главе ([blockIndex]) и символьный диапазон
 * в его plain-тексте — для подсветки зачитываемого предложения на странице.
 */
data class TtsSentence(
    val blockIndex: Int,
    val charStart: Int,
    val charEndExclusive: Int,
    val text: String,
)

/**
 * Индекс предложений главы: только текстовые блоки (заголовки/изображения/таблицы
 * не озвучиваются — у них нет span-разметки для подсветки). Предложения режутся
 * внутри блока, через границу блока не склеиваются.
 */
fun buildChapterSentences(chapter: Chapter): List<TtsSentence> {
    val result = mutableListOf<TtsSentence>()
    chapter.blocks.forEachIndexed { blockIndex, block ->
        if (block is Block.Text) {
            val text = block.plainText()
            splitSentenceRanges(text).forEach { range ->
                result += TtsSentence(
                    blockIndex = blockIndex,
                    charStart = range.start,
                    charEndExclusive = range.endExclusive,
                    text = text.substring(range.start, range.endExclusive),
                )
            }
        }
    }
    return result
}
