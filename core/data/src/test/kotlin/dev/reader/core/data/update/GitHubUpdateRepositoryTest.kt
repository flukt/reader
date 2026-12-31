package dev.reader.core.data.update

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * GitHubUpdateRepository на MockWebServer (чистый JVM): разбор ответа releases/latest,
 * выборка APK-ассета, сравнение с установленной версией, поведение при ошибках API.
 */
class GitHubUpdateRepositoryTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun repository(currentVersion: String) = GitHubUpdateRepository(
        client = OkHttpClient(),
        installedVersionProvider = { currentVersion },
        apiBaseUrl = server.url("/").toString().trimEnd('/'),
    )

    private fun releaseJson(tag: String, assets: String) =
        """{"tag_name":"$tag","assets":[$assets]}"""

    @Test
    fun `newer release marks update available and picks apk asset`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                releaseJson(
                    "v0.0.2",
                    """
                    {"name":"sources.zip","browser_download_url":"https://example.com/sources.zip"},
                    {"name":"app-full-arm64-v8a-release.apk","browser_download_url":"https://example.com/app.apk"}
                    """.trimIndent(),
                ),
            ),
        )

        val info = repository("0.0.1").checkForUpdate()

        assertTrue(info.updateAvailable)
        assertEquals("v0.0.2", info.latestVersion)
        // Из ассетов выбран APK (sources.zip пропущен).
        assertEquals("https://example.com/app.apk", info.apkUrl)
        // Запрошен именно последний релиз репозитория.
        assertEquals("/repos/flukt/reader/releases/latest", server.takeRequest().path)
    }

    @Test
    fun `same or older release means no update`() = runBlocking {
        server.enqueue(MockResponse().setBody(releaseJson("v0.0.1", "")))

        val info = repository("0.0.1").checkForUpdate()

        assertFalse(info.updateAvailable)
        assertEquals("v0.0.1", info.latestVersion)
    }

    @Test
    fun `release without apk asset has null url`() = runBlocking {
        server.enqueue(MockResponse().setBody(releaseJson("v0.0.2", "")))

        val info = repository("0.0.1").checkForUpdate()

        assertTrue(info.updateAvailable)
        assertNull(info.apkUrl)
    }

    @Test
    fun `http error surfaces as exception`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))

        val result = runCatching { repository("0.0.1").checkForUpdate() }

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("500"))
    }
}
