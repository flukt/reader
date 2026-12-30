package dev.reader.ai.api

import dev.reader.core.domain.model.ReaderSettings
import kotlinx.coroutines.flow.Flow

/** Запрос к LLM. */
data class LlmRequest(
    val prompt: String,
    /** Фрагмент текущей книги для контекста (выдача «объясни этот абзац» и т.п.). */
    val contextExcerpt: String? = null,
    val maxTokens: Int = 512,
)

/**
 * Провайдер локальной/удалённой LLM.
 *
 * Контракт памяти (требование): провайдер не должен загружать модель в память,
 * пока ИИ выключен; [unload] освобождает ресурсы. Реализации обязаны уважать
 * ленивую инициализацию: конструктор провайдера не должен трогать native-библиотеку.
 */
interface LlmProvider {
    val id: String
    val isLoaded: Boolean

    /** Ленивая загрузка модели/соединения. Повторный вызов — no-op, если уже загружено. */
    suspend fun load()

    /** Выгрузка модели из памяти. Повторный вызов — no-op, если не загружено. */
    suspend fun unload()

    /** Стриминг completions; бросает исключение, если провайдер не загружен. */
    fun complete(request: LlmRequest): Flow<String>
}

/**
 * Фабрика провайдеров. Возвращает null, если ИИ выключен в настройках —
 * в этом случае провайдер не создаётся и память не расходуется.
 */
interface LlmProviderFactory {
    fun createIfEnabled(settings: ReaderSettings): LlmProvider?
}