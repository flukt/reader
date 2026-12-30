package dev.reader.ai.llama

import dev.reader.ai.api.LlmRequest
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Фейк нативного моста: генерация детерминирована, native-библиотека не нужна.
 * Хэндлы выдаются по возрастанию; [endless] — генератор бесконечных токенов
 * (проверка лимита maxTokens на стороне Kotlin).
 */
private class FakeLlamaNative : LlamaNative {
    var loadModelCalls = 0
    var createSessionCalls = 0
    var freeSessionCalls = 0
    var freeModelCalls = 0
    var lastPromptText: String? = null
    var lastMaxTokens = 0
    var promptError: Exception? = null

    /** Токены, которые возвращает generateNext; исчерпали — null (конец генерации). */
    var tokens: List<String> = emptyList()
    var endless = false

    private var index = 0
    private var nextHandle = 1L

    override fun loadModel(path: String): Long {
        loadModelCalls++
        return nextHandle++
    }

    override fun createSession(modelHandle: Long, contextTokens: Int, threads: Int): Long {
        createSessionCalls++
        check(modelHandle != 0L) { "сессия создаётся у валидной модели" }
        check(contextTokens > 0 && threads > 0)
        return nextHandle++
    }

    override fun prompt(session: Long, text: String, maxTokens: Int) {
        promptError?.let { throw it }
        lastPromptText = text
        lastMaxTokens = maxTokens
        index = 0
    }

    override fun generateNext(session: Long): String? {
        if (endless) return "x"
        return if (index < tokens.size) tokens[index++] else null
    }

    override fun cancel(session: Long) {}

    override fun freeSession(session: Long) {
        freeSessionCalls++
    }

    override fun freeModel(handle: Long) {
        freeModelCalls++
    }
}

class LocalLlamaProviderTest {

    private class LoaderCounter {
        var count = 0
        val loader: () -> Unit = { count++ }
    }

    /** Провайдер, уже загруженный через фейковый нативный мост. */
    private suspend fun loadedProvider(native: LlamaNative): LocalLlamaProvider {
        val provider = LocalLlamaProvider(
            modelPath = "/data/models/model.gguf",
            nativeLoader = {},
            native = native,
        )
        provider.load()
        return provider
    }

    @Test
    fun `native library is NOT loaded until load is called`() {
        // Требование: выключенный ИИ не занимает память — конструктор не грузит native.
        val counter = LoaderCounter()
        val provider = LocalLlamaProvider(modelPath = "/data/models/model.gguf", nativeLoader = counter.loader)

        assertFalse(provider.isLoaded)
        assertEquals(0, counter.count)
    }

    @Test
    fun `load loads native library and model once`() = runTest {
        val counter = LoaderCounter()
        val native = FakeLlamaNative()
        val provider = LocalLlamaProvider(
            modelPath = "/data/models/model.gguf",
            nativeLoader = counter.loader,
            native = native,
        )

        provider.load()
        assertTrue(provider.isLoaded)
        assertEquals(1, counter.count)
        assertEquals(1, native.loadModelCalls)
        assertEquals(1, native.createSessionCalls)

        provider.load() // повторный вызов — no-op
        assertEquals(1, counter.count)
        assertEquals(1, native.loadModelCalls)
    }

    @Test
    fun `unload releases model`() = runTest {
        val counter = LoaderCounter()
        val native = FakeLlamaNative()
        val provider = LocalLlamaProvider(
            modelPath = "/data/models/model.gguf",
            nativeLoader = counter.loader,
            native = native,
        )

        provider.load()
        provider.unload()
        assertFalse(provider.isLoaded)
        assertEquals(1, native.freeSessionCalls)
        assertEquals(1, native.freeModelCalls)

        provider.unload() // повторный вызов — no-op
        assertEquals(1, native.freeSessionCalls)

        provider.load()
        assertEquals(2, counter.count) // модель загружена заново
        assertEquals(2, native.loadModelCalls)
    }

    @Test
    fun `complete before load fails`() = runTest {
        val provider = LocalLlamaProvider(modelPath = "/data/models/model.gguf", nativeLoader = {})
        try {
            provider.complete(LlmRequest("тест")).collect {}
            throw AssertionError("ожидалось исключение")
        } catch (e: IllegalStateException) {
            // ok: check(loaded)
        }
    }

    @Test
    fun `blank model path rejected on load`() = runTest {
        val provider = LocalLlamaProvider(modelPath = "  ", nativeLoader = {})
        try {
            provider.load()
            throw AssertionError("ожидалось исключение")
        } catch (e: IllegalArgumentException) {
            // ok
        }
    }

    @Test
    fun `complete streams tokens in order`() = runTest {
        val native = FakeLlamaNative().apply { tokens = listOf("Раз", " два", " три") }
        val provider = loadedProvider(native)

        val collected = provider.complete(LlmRequest(prompt = "привет")).toList()
        assertEquals(listOf("Раз", " два", " три"), collected)
    }

    @Test
    fun `generation stops when native reports end`() = runTest {
        // Токенов меньше лимита (512 по умолчанию) — поток завершается после null.
        val native = FakeLlamaNative().apply { tokens = listOf("раз", "два") }
        val provider = loadedProvider(native)

        val collected = provider.complete(LlmRequest(prompt = "?")).toList()
        assertEquals(listOf("раз", "два"), collected)
    }

    @Test
    fun `prompt template includes excerpt and question`() = runTest {
        val native = FakeLlamaNative().apply { tokens = listOf("ok") }
        val provider = loadedProvider(native)

        provider.complete(
            LlmRequest(prompt = "  объясни  ", contextExcerpt = "  Тихий Дон.  ", maxTokens = 10),
        ).collect {}

        assertEquals("Фрагмент книги:\nТихий Дон.\n\nВопрос: объясни\nОтвет:", native.lastPromptText)
        assertEquals(10, native.lastMaxTokens)
    }

    @Test
    fun `prompt without excerpt has no fragment section`() = runTest {
        val native = FakeLlamaNative().apply { tokens = listOf("ok") }
        val provider = loadedProvider(native)

        provider.complete(LlmRequest(prompt = "привет")).collect {}

        assertEquals("Вопрос: привет\nОтвет:", native.lastPromptText)
    }

    @Test
    fun `kotlin enforces maxTokens even if native ignores it`() = runTest {
        val native = FakeLlamaNative().apply { endless = true }
        val provider = loadedProvider(native)

        val collected = provider.complete(LlmRequest(prompt = "печатай", maxTokens = 3)).toList()
        assertEquals(3, collected.size)
    }

    @Test
    fun `native prompt error propagates to collector`() = runTest {
        val native = FakeLlamaNative().apply { promptError = IllegalStateException("boom") }
        val provider = loadedProvider(native)

        try {
            provider.complete(LlmRequest(prompt = "?")).collect {}
            throw AssertionError("ожидалось исключение")
        } catch (e: IllegalStateException) {
            assertEquals("boom", e.message)
        }
    }

    @Test
    fun `cancellation stops generation without crash`() = runTest {
        val native = FakeLlamaNative().apply { endless = true }
        val provider = loadedProvider(native)

        // take(2) отменяет сборку после двух токенов — провайдер не должен падать.
        val collected = provider.complete(LlmRequest(prompt = "?")).take(2).toList()
        assertEquals(listOf("x", "x"), collected)
    }

    @Test
    fun `session is reusable across requests`() = runTest {
        val native = FakeLlamaNative().apply { tokens = listOf("a", "b") }
        val provider = loadedProvider(native)

        val first = provider.complete(LlmRequest(prompt = "1")).toList()
        val second = provider.complete(LlmRequest(prompt = "2")).toList()

        assertEquals(listOf("a", "b"), first)
        assertEquals(listOf("a", "b"), second) // prompt сбрасывает позицию фейка
        assertEquals(1, native.createSessionCalls) // сессия одна на все запросы
    }
}