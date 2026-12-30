package dev.reader.app.tts

import android.content.Context
import dev.reader.feature.reader.tts.SpeechSynthesizer
import dev.reader.feature.reader.tts.SpeechSynthesizerFactory
import dev.reader.feature.reader.tts.TtsEngineInfo

/**
 * Фабрика синтезаторов app-слоя: системный голос TextToSpeech.
 * Провайдер — по флейворам (LiteTtsModule/FullTtsModule): full дополняется
 * движком sherpa-onnx (ai:sherpa-tts).
 */
class AndroidSpeechSynthesizerFactory(
    private val context: Context,
) : SpeechSynthesizerFactory {

    override fun availableEngines(): List<TtsEngineInfo> =
        listOf(TtsEngineInfo(SYSTEM_ENGINE_ID, "Системный голос"))

    override fun create(engineId: String): SpeechSynthesizer? =
        if (engineId == SYSTEM_ENGINE_ID) SystemTtsSynthesizer(context) else null

    companion object {
        const val SYSTEM_ENGINE_ID = "system"
    }
}
