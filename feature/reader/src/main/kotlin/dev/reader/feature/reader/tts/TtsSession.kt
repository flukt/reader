package dev.reader.feature.reader.tts

import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.UtteranceListener

/**
 * Сессия озвучки главы: очередь предложений, переключение по завершению utterance,
 * остановка. Чистая логика — синтезатор подаётся извне (фейк в юнит-тестах).
 *
 * Контракт: [start] озвучивает первое предложение и вызывает [onSentenceStarted];
 * по завершению каждого utterance — следующее предложение либо [onFinished]
 * (конец главы). [stop] прерывает сессию; устаревшие колбэки синтезатора игнорируются.
 */
class TtsSession(
    private val sentences: List<TtsSentence>,
    private val synthesizer: SpeechSynthesizer,
    private val onSentenceStarted: (TtsSentence) -> Unit,
    private val onFinished: () -> Unit,
    private val onError: (String) -> Unit,
) : UtteranceListener {

    var currentIndex: Int = -1
        private set

    val currentSentence: TtsSentence? get() = sentences.getOrNull(currentIndex)

    fun start() {
        synthesizer.setListener(this)
        if (sentences.isEmpty()) {
            onFinished()
            return
        }
        speakAt(0)
    }

    fun stop() {
        synthesizer.stop()
        currentIndex = -1
    }

    override fun onUtteranceCompleted(utteranceId: String) {
        val index = currentIndex
        if (index < 0 || utteranceId != utteranceIdFor(index)) return // устаревший колбэк
        if (index + 1 >= sentences.size) {
            currentIndex = -1
            onFinished()
        } else {
            speakAt(index + 1)
        }
    }

    override fun onUtteranceError(utteranceId: String, message: String) {
        val index = currentIndex
        if (index < 0 || utteranceId != utteranceIdFor(index)) return
        synthesizer.stop()
        currentIndex = -1
        onError(message)
    }

    private fun speakAt(index: Int) {
        currentIndex = index
        val sentence = sentences[index]
        onSentenceStarted(sentence)
        synthesizer.speak(utteranceIdFor(index), sentence.text)
    }

    private fun utteranceIdFor(index: Int) = "tts-$index"
}
