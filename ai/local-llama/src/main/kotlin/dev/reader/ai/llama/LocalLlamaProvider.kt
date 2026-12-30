package dev.reader.ai.llama

import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Локальный провайдер llama.cpp (GGUF-модель на устройстве).
 *
 * Требование архитектуры: нативная библиотека и модель НЕ загружаются в память,
 * пока ИИ выключен. Загрузка происходит лениво — только в [load] при первом
 * включении; [unload] освобождает память при выключении.
 *
 * Скелет: JNI-слой llama.cpp (externalNativeBuild + cpp/) подключается на этапе
 * реализации; конструктор намеренно не трогает System.loadLibrary.
 */
class LocalLlamaProvider(
    private val modelPath: String,
    /** Инъекция для тестов: по умолчанию — реальная загрузка native-библиотеки. */
    private val nativeLoader: () -> Unit = { System.loadLibrary("reader_llama") },
    private val contextTokens: Int = 4096,
) : LlmProvider {

    override val id: String get() = "local:$modelPath"

    @Volatile
    private var loaded = false

    override val isLoaded: Boolean get() = loaded

    override suspend fun load() {
        if (loaded) return
        require(modelPath.isNotBlank()) { "путь к модели не задан" }
        // Ленивая загрузка: native-библиотека и модель попадают в память только здесь.
        nativeLoader()
        // TODO(реализация): JNI llama.cpp — llama_load_model, параметры контекста.
        loaded = true
    }

    override suspend fun unload() {
        if (!loaded) return
        // TODO(реализация): JNI llama.cpp — освобождение памяти модели и контекста.
        loaded = false
    }

    override fun complete(request: LlmRequest): Flow<String> = flow {
        check(loaded) { "Локальная модель не загружена: вызов load() до complete()" }
        // TODO(реализация): JNI-стриминг генерации (llama decode loop + колбэки токенов).
        error("Локальная генерация будет реализована на этапе реализации (llama.cpp JNI)")
    }
}