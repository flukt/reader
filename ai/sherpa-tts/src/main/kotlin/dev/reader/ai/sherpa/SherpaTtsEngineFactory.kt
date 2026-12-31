package dev.reader.ai.sherpa

import android.content.Context
import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.SpeechSynthesizerFactory
import dev.reader.ai.tts.TtsEngineInfo

/**
 * Фабрика движка sherpa-onnx (флейвор full). Движок доступен, только если модель
 * лежит в assets (её скачивает scripts/fetch-sherpa.sh); иначе список пуст —
 * читалка предложит лишь системный голос.
 */
class SherpaTtsEngineFactory(private val context: Context) : SpeechSynthesizerFactory {

    override fun availableEngines(): List<TtsEngineInfo> =
        if (isModelAvailable()) listOf(TtsEngineInfo(ENGINE_ID, ENGINE_NAME)) else emptyList()

    override fun create(engineId: String): SpeechSynthesizer? =
        if (engineId == ENGINE_ID && isModelAvailable()) SherpaTtsSynthesizer(context) else null

    private fun isModelAvailable(): Boolean = runCatching {
        context.assets.open("${SherpaTtsSynthesizer.MODEL_DIR}/tokens.txt").use { /* только проверка */ }
    }.isSuccess

    companion object {
        const val ENGINE_ID = "sherpa"
        const val ENGINE_NAME = "Локальная нейросеть (sherpa-onnx)"
    }
}
