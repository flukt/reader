package dev.reader.ai.llama

import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * Локальный провайдер llama.cpp (GGUF-модель на устройстве).
 *
 * Требование архитектуры (ADR 0003): нативная библиотека и модель НЕ загружаются
 * в память, пока ИИ выключен. Загрузка происходит лениво — только в [load] при
 * первом включении; [unload] освобождает память при выключении.
 *
 * Генерация — pull-based цикл поверх JNI ([LlamaNative]): Kotlin-поток крутит
 * [LlamaNative.generateNext] и между шагами проверяет отмену корутины.
 * Доступ к нативным ресурсам сериализуется Mutex'ом: одновременно активна
 * только одна генерация, unload не может вырвать ресурсы из-под генерации.
 */
class LocalLlamaProvider(
    private val modelPath: String,
    /** Инъекция для тестов: по умолчанию — реальная загрузка native-библиотеки. */
    private val nativeLoader: () -> Unit = { System.loadLibrary("reader_llama") },
    /** Инъекция для тестов: мост к JNI-слою llama.cpp. */
    private val native: LlamaNative = JniLlamaNative,
    private val contextTokens: Int = 4096,
) : LlmProvider {

    override val id: String get() = "local:$modelPath"

    @Volatile
    private var loaded = false

    override val isLoaded: Boolean get() = loaded

    /** Сериализует доступ к нативным ресурсам (модель/сессия). */
    private val mutex = Mutex()

    private var modelHandle = 0L
    private var session = 0L

    override suspend fun load() {
        require(modelPath.isNotBlank()) { "путь к модели не задан" }
        withContext(Dispatchers.Default) {
            mutex.withLock {
                if (loaded) return@withLock
                // Ленивая загрузка: native-библиотека и модель попадают в память только здесь.
                nativeLoader()
                val handle = native.loadModel(modelPath)
                try {
                    session = native.createSession(handle, contextTokens, threads())
                } catch (e: Exception) {
                    native.freeModel(handle) // не оставляем модель висеть при неудаче
                    throw e
                }
                modelHandle = handle
                loaded = true
            }
        }
    }

    override suspend fun unload() {
        if (!loaded) return
        withContext(Dispatchers.Default) {
            mutex.withLock {
                // Ждём завершения текущей генерации (она держит mutex), затем освобождаем.
                if (session != 0L) {
                    native.freeSession(session)
                    session = 0L
                }
                if (modelHandle != 0L) {
                    native.freeModel(modelHandle)
                    modelHandle = 0L
                }
                loaded = false
            }
        }
    }

    override fun complete(request: LlmRequest): Flow<String> = flow {
        check(loaded) { "Локальная модель не загружена: вызов load() до complete()" }
        val promptText = buildPrompt(request)
        var emitted = 0
        mutex.withLock {
            native.prompt(session, promptText, request.maxTokens)
            // BPE-токены могут разрывать UTF-8 последовательности между piece'ами —
            // декодируем с буферизацией неполного хвоста.
            val decoder = Utf8PieceDecoder()
            // Лимит на стороне Kotlin — защита от провайдера, игнорирующего maxTokens;
            // native-слой ограничивает токены независимо.
            while (emitted < request.maxTokens && currentCoroutineContext().isActive) {
                val piece = native.generateNext(session) ?: break // EOS или лимит
                emitted++
                val text = decoder.decode(piece)
                if (text.isNotEmpty()) emit(text)
            }
            // Поток мог оборваться на середине UTF-8 последовательности:
            // заменитель для усечённого хвоста.
            if (currentCoroutineContext().isActive) {
                val tail = decoder.flush()
                if (tail.isNotEmpty()) emit(tail)
            }
        }
        // flowOn (а не withContext внутри flow): нативные вызовы — вне главного потока,
        // а emit идёт через канал. Прямой emit из чужого контекста запрещён
        // SafeCollector coroutines 1.6 ("Flow invariant is violated").
    }.flowOn(Dispatchers.Default)

    /**
     * Шаблон промпта: фрагмент книги (если есть) + вопрос.
     * Chat-template модели — отдельная работа; сейчас простая склейка.
     */
    private fun buildPrompt(request: LlmRequest): String = buildString {
        val excerpt = request.contextExcerpt?.trim()
        if (!excerpt.isNullOrEmpty()) {
            append("Фрагмент книги:\n").append(excerpt).append("\n\n")
        }
        append("Вопрос: ").append(request.prompt.trim()).append("\nОтвет:")
    }

    /** Потоки CPU для генерации: ядра устройства, но не более 4 (рекомендация для мобильных). */
    private fun threads(): Int = min(Runtime.getRuntime().availableProcessors(), 4).coerceAtLeast(1)
}