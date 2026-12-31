package dev.reader.ai.tts

/** Слушатель завершения озвучки (реализуется сессией TTS в VM). */
interface UtteranceListener {
    fun onUtteranceCompleted(utteranceId: String)
    fun onUtteranceError(utteranceId: String, message: String)
}

/**
 * Порт синтеза речи. Реализации: системный TextToSpeech (app), sherpa-onnx (ai:sherpa-tts).
 * Контракт: [speak] озвучивает асинхронно; по завершении вызывается
 * [UtteranceListener.onUtteranceCompleted] с тем же [utteranceId].
 * Конструктор реализации не должен грузить нативную библиотеку — только явный вызов.
 */
interface SpeechSynthesizer {

    fun setListener(listener: UtteranceListener?)

    /** Поставить фразу в очередь озвучки. */
    fun speak(utteranceId: String, text: String)

    /** Остановить текущую и отменить очередь. */
    fun stop()

    /** Освободить ресурсы синтезатора. */
    fun shutdown()
}

/** Описание движка синтеза для меню переключения в читалке. */
data class TtsEngineInfo(val id: String, val displayName: String)

/**
 * Фабрика синтезаторов по id движка. Реализуется в app-слое: lite — только системный;
 * full — системный + sherpa-onnx (если модель на устройстве).
 */
interface SpeechSynthesizerFactory {

    /** Доступные движки (пустой список — TTS недоступен на устройстве/сборке). */
    fun availableEngines(): List<TtsEngineInfo>

    /** Создать синтезатор движка; null — движок недоступен. */
    fun create(engineId: String): SpeechSynthesizer?
}
