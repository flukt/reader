package dev.reader.ai.llama

import dev.reader.ai.api.LlmRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLlamaProviderTest {

    private class LoaderCounter {
        var count = 0
        val loader: () -> Unit = { count++ }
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
    fun `load loads native library once`() = runTest {
        val counter = LoaderCounter()
        val provider = LocalLlamaProvider(modelPath = "/data/models/model.gguf", nativeLoader = counter.loader)

        provider.load()
        assertTrue(provider.isLoaded)
        assertEquals(1, counter.count)

        provider.load() // повторный вызов — no-op
        assertEquals(1, counter.count)
    }

    @Test
    fun `unload releases model`() = runTest {
        val counter = LoaderCounter()
        val provider = LocalLlamaProvider(modelPath = "/data/models/model.gguf", nativeLoader = counter.loader)

        provider.load()
        provider.unload()
        assertFalse(provider.isLoaded)

        provider.unload() // повторный вызов — no-op
        provider.load()
        assertEquals(2, counter.count) // модель загружена заново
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
}