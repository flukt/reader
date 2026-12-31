package dev.reader.app.tts

import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.SpeechSynthesizerFactory
import dev.reader.ai.tts.TtsEngineInfo

/**
 * Комбинация нескольких фабрик движков: список — объединение, создание — первая
 * непустая. Используется во флейворе full (системный голос + sherpa-onnx).
 */
class CompositeSpeechSynthesizerFactory(
    private val delegates: List<SpeechSynthesizerFactory>,
) : SpeechSynthesizerFactory {

    override fun availableEngines(): List<TtsEngineInfo> =
        delegates.flatMap { it.availableEngines() }

    override fun create(engineId: String): SpeechSynthesizer? {
        for (delegate in delegates) {
            delegate.create(engineId)?.let { return it }
        }
        return null
    }
}
