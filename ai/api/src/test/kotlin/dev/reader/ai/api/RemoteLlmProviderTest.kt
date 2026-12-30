package dev.reader.ai.api

import dev.reader.core.domain.model.ReaderSettings
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class RemoteLlmProviderTest {

    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    private fun provider() = RemoteLlmProvider(
        baseUrl = server.url("/v1").toString(),
        client = OkHttpClient(),
    )

    @Test
    fun `streams tokens from SSE response`() = runTest {
        server.enqueue(
            MockResponse().apply {
                setHeader("Content-Type", "text/event-stream")
                setBody(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"Привет\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{\"content\":\"!\"}}]}\n\n" +
                        "data: [DONE]\n\n",
                )
            },
        )

        val tokens = provider().complete(LlmRequest("привет")).toList()

        assertEquals(listOf("Привет", "!"), tokens)
    }

    @Test
    fun `sends chat completions request`() = runTest {
        server.enqueue(
            MockResponse().setBody("data: [DONE]\n\n"),
        )

        provider().complete(LlmRequest("вопрос", contextExcerpt = "фрагмент книги")).toList()

        val recorded = server.takeRequest()
        assertEquals("/v1/chat/completions", recorded.path)
        val body = recorded.body.readUtf8()
        assertEquals(true, body.contains("\"stream\":true"))
        assertEquals(true, body.contains("вопрос"))
        assertEquals(true, body.contains("фрагмент книги"))
    }

    @Test
    fun `http error fails the flow`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))

        try {
            provider().complete(LlmRequest("тест")).toList()
            fail("ожидалось исключение")
        } catch (e: IllegalStateException) {
            assertEquals(true, e.message?.contains("500"))
        }
    }

    @Test
    fun `factory returns null when AI disabled`() {
        val factory = RemoteLlmProviderFactory()
        assertNull(factory.createIfEnabled(ReaderSettings(aiEnabled = false)))
    }

    @Test
    fun `factory creates provider when AI enabled`() {
        val factory = RemoteLlmProviderFactory()
        assertNotNull(factory.createIfEnabled(ReaderSettings(aiEnabled = true)))
    }

    @Test
    fun `factory prefers settings base url`() {
        val factory = RemoteLlmProviderFactory(resolveBaseUrl = { "http://default.example/v1" })
        val provider = factory.createIfEnabled(
            ReaderSettings(aiEnabled = true, aiRemoteBaseUrl = "http://custom.example/v1"),
        ) as RemoteLlmProvider
        assertEquals("remote:http://custom.example/v1", provider.id)
    }
}