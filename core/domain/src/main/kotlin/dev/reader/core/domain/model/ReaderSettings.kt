package dev.reader.core.domain.model

/** Настройки чтения и приложения. */
data class ReaderSettings(
    val themeId: String = "light",
    /** Id шрифта из BundledFonts; по умолчанию — JetBrainsMono Nerd Font (основной). */
    val fontFamilyId: String = "jetbrains_mono_nerd",
    val fontScale: Float = 1.0f,
    /** Глобальный флаг ИИ-ассистента. Выключен — провайдер не создаётся и в память не грузится. */
    val aiEnabled: Boolean = false,
    /** Путь к локальной GGUF-модели (полный флейвор). Null — использовать удалённый эндпоинт. */
    val aiLocalModelPath: String? = null,
    /** Базовый URL OpenAI-совместимого эндпоинта (Ollama/LM Studio). */
    val aiRemoteBaseUrl: String? = null,
    /** Целевой язык перевода (text-to-text); исходный определяет LLM по контексту. */
    val translationTargetLanguage: String = "ru",
    /**
     * Переопределения базовых URL источников каталогов: sourceId -> URL.
     * Пустая строка — сброс к значению по умолчанию источника.
     */
    val catalogBaseUrls: Map<String, String> = emptyMap(),
)