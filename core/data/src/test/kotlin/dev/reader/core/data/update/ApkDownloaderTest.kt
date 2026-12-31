package dev.reader.core.data.update

import java.io.File
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Скачивание APK обновления: байты в файл, ошибки HTTP, перезапись при повторе. */
class ApkDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var downloader: ApkDownloader

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        downloader = ApkDownloader(OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // Один и тот же каталог на весь тест (newFolder падает на повторе).
    private fun targetDir(): File = tmp.root.resolve("updates").apply { mkdirs() }

    @Test
    fun `downloads apk bytes to target file`() {
        server.enqueue(MockResponse().setBody("apk-bytes"))

        val file = downloader.download(server.url("/app.apk").toString(), targetDir())

        assertEquals("reader-update.apk", file.name)
        assertEquals("apk-bytes", file.readText())
    }

    @Test
    fun `http error surfaces as exception`() {
        server.enqueue(MockResponse().setResponseCode(404))

        val result = runCatching { downloader.download(server.url("/app.apk").toString(), targetDir()) }

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("404"))
    }

    @Test
    fun `repeat download overwrites previous file`() {
        server.enqueue(MockResponse().setBody("first"))
        downloader.download(server.url("/app.apk").toString(), targetDir())
        server.enqueue(MockResponse().setBody("second"))

        val file = downloader.download(server.url("/app.apk").toString(), targetDir())

        assertEquals("second", file.readText())
    }
}
