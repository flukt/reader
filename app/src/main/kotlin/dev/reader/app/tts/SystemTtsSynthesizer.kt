package dev.reader.app.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import dev.reader.feature.reader.tts.SpeechSynthesizer
import dev.reader.feature.reader.tts.UtteranceListener

/**
 * Системный синтезатор речи (android.speech.tts.TextToSpeech).
 * Инициализация асинхронная: фразы до готовности копятся в очереди и озвучиваются
 * после SUCCESS; при ошибке инициализации — onUtteranceError для всех накопленных.
 */
class SystemTtsSynthesizer(context: Context) : SpeechSynthesizer {

    private var listener: UtteranceListener? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var shutDown = false
    private val pending = ArrayDeque<Pair<String, String>>()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (shutDown) return@TextToSpeech
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                while (pending.isNotEmpty()) {
                    val (id, text) = pending.removeFirst()
                    speakNow(id, text)
                }
            } else {
                pending.forEach { (id, _) -> listener?.onUtteranceError(id, "Системный голос недоступен") }
                pending.clear()
            }
        }
    }

    override fun setListener(listener: UtteranceListener?) {
        this.listener = listener
    }

    override fun speak(utteranceId: String, text: String) {
        if (shutDown) return
        if (!ready) {
            pending.addLast(utteranceId to text)
            return
        }
        speakNow(utteranceId, text)
    }

    private fun speakNow(utteranceId: String, text: String) {
        val engine = tts ?: return
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            listener?.onUtteranceError(utteranceId, "Не удалось озвучить фразу")
        }
    }

    override fun stop() {
        pending.clear()
        tts?.stop()
    }

    override fun shutdown() {
        shutDown = true
        ready = false
        pending.clear()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }
}
