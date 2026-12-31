package dev.reader.feature.reader.tts

import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.UtteranceListener
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Сессия озвучки: очередь предложений, завершение, остановка, ошибки. */
class TtsSessionTest {

    /** Фейк-синтезатор: запоминает озвученное, колбэки дёргает вручную. */
    private class FakeSynthesizer : SpeechSynthesizer {
        private var currentListener: UtteranceListener? = null
        val spoken = mutableListOf<Pair<String, String>>()
        var stopCount = 0
        var shutdownCount = 0

        override fun setListener(listener: UtteranceListener?) {
            currentListener = listener
        }

        override fun speak(utteranceId: String, text: String) {
            spoken += utteranceId to text
        }

        override fun stop() {
            stopCount++
        }

        override fun shutdown() {
            shutdownCount++
        }

        fun complete(utteranceId: String) = currentListener?.onUtteranceCompleted(utteranceId)
        fun error(utteranceId: String, message: String) = currentListener?.onUtteranceError(utteranceId, message)
    }

    private val sentences = listOf(
        TtsSentence(0, 0, 7, "Первое."),
        TtsSentence(0, 8, 14, "Второе."),
        TtsSentence(0, 15, 21, "Третье"),
    )

    private val synthesizer = FakeSynthesizer()
    private val started = mutableListOf<TtsSentence>()
    private var finishedCount = 0
    private var lastError: String? = null

    private fun newSession() = TtsSession(
        sentences = sentences,
        synthesizer = synthesizer,
        onSentenceStarted = { started += it },
        onFinished = { finishedCount++ },
        onError = { lastError = it },
    )

    @Test
    fun `start speaks first sentence`() {
        val session = newSession()
        session.start()

        assertEquals(0, session.currentIndex)
        assertEquals(listOf("Первое."), started.map { it.text })
        assertEquals(listOf("tts-0" to "Первое."), synthesizer.spoken)
    }

    @Test
    fun `completion advances to next sentence`() {
        val session = newSession()
        session.start()

        synthesizer.complete("tts-0")

        assertEquals(1, session.currentIndex)
        assertEquals(listOf("Первое.", "Второе."), started.map { it.text })
        assertEquals(2, synthesizer.spoken.size)
    }

    @Test
    fun `completion of last sentence finishes session`() {
        val session = newSession()
        session.start()
        synthesizer.complete("tts-0")
        synthesizer.complete("tts-1")

        synthesizer.complete("tts-2")

        assertEquals(1, finishedCount)
        assertEquals(-1, session.currentIndex)
        assertNull(session.currentSentence)
    }

    @Test
    fun `stop cancels and stale callbacks are ignored`() {
        val session = newSession()
        session.start()

        session.stop()
        assertEquals(1, synthesizer.stopCount)
        assertEquals(-1, session.currentIndex)

        // Устаревший колбэк stopped-utterance не должен двигать сессию.
        synthesizer.complete("tts-0")
        assertEquals(0, finishedCount)
        assertEquals(1, synthesizer.spoken.size)
    }

    @Test
    fun `error stops session and reports message`() {
        val session = newSession()
        session.start()

        synthesizer.error("tts-0", "голос пропал")

        assertEquals("голос пропал", lastError)
        assertEquals(1, synthesizer.stopCount)
        assertEquals(-1, session.currentIndex)
    }

    @Test
    fun `empty sentence list finishes immediately`() {
        var finished = 0
        val session = TtsSession(
            sentences = emptyList(),
            synthesizer = synthesizer,
            onSentenceStarted = {},
            onFinished = { finished++ },
            onError = {},
        )
        session.start()
        assertEquals(1, finished)
        assertTrue(synthesizer.spoken.isEmpty())
    }

    // ---------- индекс предложений главы ----------

    @Test
    fun `chapter sentences cover text blocks only`() {
        val chapter = Chapter(
            id = "ch",
            title = null,
            blocks = listOf(
                Block.Heading(1, "Заголовок"), // не озвучивается
                Block.Text(listOf(Span("Первое. Второе."))),
                Block.Image(resourceRef = "i.png"), // не озвучивается
                Block.Text(listOf(Span("Третье!"))),
            ),
        )

        val sentences = buildChapterSentences(chapter)

        assertEquals(3, sentences.size)
        // Блок 1: «Первое.» [0, 7), «Второе.» [8, 15).
        assertEquals(TtsSentence(1, 0, 7, "Первое."), sentences[0])
        assertEquals(TtsSentence(1, 8, 15, "Второе."), sentences[1])
        // Блок 3: «Третье!» [0, 7).
        assertEquals(TtsSentence(3, 0, 7, "Третье!"), sentences[2])
    }

    @Test
    fun `chapter without text blocks yields no sentences`() {
        val chapter = Chapter(
            id = "ch",
            title = null,
            blocks = listOf(Block.Heading(1, "Глава"), Block.Image(resourceRef = "i.png")),
        )
        assertTrue(buildChapterSentences(chapter).isEmpty())
    }

    @Test
    fun `sentence text matches substring of block`() {
        val block = Block.Text(listOf(Span("Абзац. Ещё раз!")))
        val chapter = Chapter(id = "ch", title = null, blocks = listOf(block))
        val sentences = buildChapterSentences(chapter)

        assertFalse(sentences.isEmpty())
        sentences.forEach { sentence ->
            assertEquals(
                block.spans.joinToString("") { it.text }.substring(sentence.charStart, sentence.charEndExclusive),
                sentence.text,
            )
        }
    }
}
