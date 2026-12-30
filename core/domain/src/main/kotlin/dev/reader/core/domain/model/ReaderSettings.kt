package dev.reader.core.domain.model

/** Настройки чтения и приложения. */
data class ReaderSettings(
    val themeId: String = "light",
    val fontFamilyId: String = "pt_serif",
    val fontScale: Float = 1.0f,
    /** Глобальный флаг ИИ-ассистента. Выключен — провайдер не создаётся и в память не грузится. */
    val aiEnabled: Boolean = false,
    /** Путь к локальной GGUF-модели (полный флейвор). Null — использовать удалённый эндпоинт. */
    val aiLocalModelPath: String? = null,
    /** Базовый URL OpenAI-совместимого эндпоинта (Ollama/LM Studio). */
    val aiRemoteBaseUrl: String? = null,
)