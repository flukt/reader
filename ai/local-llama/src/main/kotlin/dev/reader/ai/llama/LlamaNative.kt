package dev.reader.ai.llama

/**
 * Тонкий мост к нативному слою llama.cpp (JNI). Реализация — [JniLlamaNative];
 * в unit-тестах подставляется фейк, поэтому native-библиотека не нужна.
 *
 * Хэндлы — непрозрачные идентификаторы (0 — невалидный). Контракт вызовов:
 * - все методы, кроме [cancel], вызываются последовательно из одного потока
 *   ([LocalLlamaProvider] сериализует доступ Mutex'ом);
 * - [cancel] безопасен из любого потока (атомарный флаг на стороне native),
 *   но только до [freeSession]: после освобождения хэндл становится невалидным.
 *
 * Ошибки native-слоя бросаются как [IllegalStateException] с понятным сообщением.
 */
interface LlamaNative {

    /** Загружает GGUF-модель по пути; возвращает хэндл модели. */
    fun loadModel(path: String): Long

    /**
     * Создаёт сессию генерации (контекст + цепочка сэмплеров + KV-кэш).
     * @param contextTokens размер контекста в токенах
     * @param threads число потоков CPU для генерации
     */
    fun createSession(modelHandle: Long, contextTokens: Int, threads: Int): Long

    /**
     * Подаёт промпт в контекст (сбрасывает состояние предыдущего запроса).
     * @param maxTokens лимит токенов генерации на запрос
     */
    fun prompt(session: Long, text: String, maxTokens: Int)

    /**
     * Сырые байты следующего piece'а сгенерированного текста (UTF-8).
     * BPE-токены могут разрывать последовательности между piece'ами —
     * декодирует [Utf8PieceDecoder] на стороне Kotlin.
     * @return байты piece'а или null — генерация завершена (EOS либо лимит токенов)
     */
    fun generateNext(session: Long): ByteArray?

    /**
     * Запрашивает отмену текущей операции; безопасен из любого потока,
     * пока сессия не освобождена ([freeSession]).
     */
    fun cancel(session: Long)

    /** Освобождает ресурсы сессии. */
    fun freeSession(session: Long)

    /** Освобождает ресурсы модели. */
    fun freeModel(handle: Long)
}

/**
 * JNI-реализация [LlamaNative]. Нативная библиотека (`libreader_llama.so`)
 * загружается [LocalLlamaProvider.load] до первого вызова — конструктор и
 * создание объекта native-код не трогают (контракт ADR 0003).
 */
internal object JniLlamaNative : LlamaNative {

    private external fun nativeLoadModel(path: String): Long
    private external fun nativeCreateSession(modelHandle: Long, contextTokens: Int, threads: Int): Long
    private external fun nativePrompt(session: Long, text: String, maxTokens: Int)
    private external fun nativeGenerateNext(session: Long): ByteArray?
    private external fun nativeCancel(session: Long)
    private external fun nativeFreeSession(session: Long)
    private external fun nativeFreeModel(handle: Long)

    override fun loadModel(path: String): Long = nativeLoadModel(path)

    override fun createSession(modelHandle: Long, contextTokens: Int, threads: Int): Long =
        nativeCreateSession(modelHandle, contextTokens, threads)

    override fun prompt(session: Long, text: String, maxTokens: Int) = nativePrompt(session, text, maxTokens)

    override fun generateNext(session: Long): ByteArray? = nativeGenerateNext(session)

    override fun cancel(session: Long) = nativeCancel(session)

    override fun freeSession(session: Long) = nativeFreeSession(session)

    override fun freeModel(handle: Long) = nativeFreeModel(handle)
}