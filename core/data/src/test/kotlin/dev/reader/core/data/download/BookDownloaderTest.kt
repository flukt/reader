package dev.reader.core.data.download

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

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

    private fun downloader() = BookDownloader(OkHttpClient())

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    // --- загрузка через MockWebServer ---

    @Test
    fun `downloads file with progress and browser user agent`() = runBlocking {
        val body = ByteArray(300 * 1024) { (it % 251).toByte() }
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(body))
                .setHeader("Content-Disposition", "attachment; filename=\"book.epub\""),
        )
        val dir = tmp.newFolder("dl")
        val progress = mutableListOf<Pair<Long, Long?>>()

        val outcome = downloader().download(
            url = server.url("/b/1/fb2").toString(),
            dir = dir,
            bookId = "flibusta:1",
        ) { done, total -> progress += done to total }

        assertTrue(outcome is DownloadOutcome.Success)
        val file = (outcome as DownloadOutcome.Success).file
        assertEquals("book.epub", file.name)
        assertArrayEquals(body, file.readBytes())
        assertFalse(dir.listFiles()!!.any { it.name.endsWith(".part") })

        // Прогресс: промежуточные доклады + финальный с известным общим размером.
        assertTrue(progress.size >= 2)
        assertEquals(300L * 1024, progress.last().first)
        assertEquals(300L * 1024, progress.last().second)
        val doneValues = progress.map { it.first }
        assertEquals(doneValues.sorted(), doneValues)

        val request = server.takeRequest()
        assertEquals(BookDownloader.BROWSER_USER_AGENT, request.getHeader("User-Agent"))
        assertNull(request.getHeader("Range"))
    }

    @Test
    fun `resumes from part file using range`() = runBlocking {
        val full = ByteArray(200 * 1024) { (it % 199).toByte() }
        val partSize = 100 * 1024
        val url = server.url("/b/2/epub").toString()
        val dir = tmp.newFolder("dl-resume")
        File(dir, BookDownloader.partFileName(url)).writeBytes(full.copyOfRange(0, partSize))

        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody(Buffer().write(full.copyOfRange(partSize, full.size)))
                .setHeader("Content-Range", "bytes $partSize-${full.size - 1}/${full.size}"),
        )

        val outcome = downloader().download(url, dir, "flibusta:2", knownTotalBytes = full.size.toLong())

        assertTrue(outcome is DownloadOutcome.Success)
        val file = (outcome as DownloadOutcome.Success).file
        assertEquals("flibusta_2.epub", file.name) // fallback-имя из сегмента URL
        assertArrayEquals(full, file.readBytes())

        val request = server.takeRequest()
        assertEquals("bytes=$partSize-", request.getHeader("Range"))
    }

    @Test
    fun `stale part is overwritten when server ignores range`() = runBlocking {
        val full = ByteArray(50 * 1024) { (it % 97).toByte() }
        val url = server.url("/b/3/fb2").toString()
        val dir = tmp.newFolder("dl-stale")
        File(dir, BookDownloader.partFileName(url)).writeBytes(ByteArray(30 * 1024))

        server.enqueue(MockResponse().setBody(Buffer().write(full))) // обычный 200 без поддержки Range

        val outcome = downloader().download(url, dir, "flibusta:3")

        assertTrue(outcome is DownloadOutcome.Success)
        assertArrayEquals(full, (outcome as DownloadOutcome.Success).file.readBytes())
    }

    @Test
    fun `range not satisfiable restarts download`() = runBlocking {
        val body = ByteArray(20 * 1024) { it.toByte() }
        val url = server.url("/b/4/fb2").toString()
        val dir = tmp.newFolder("dl-416")
        File(dir, BookDownloader.partFileName(url)).writeBytes(ByteArray(500 * 1024)) // .part больше файла

        server.enqueue(MockResponse().setResponseCode(416))
        server.enqueue(MockResponse().setBody(Buffer().write(body)))

        val outcome = downloader().download(url, dir, "flibusta:4")

        assertTrue(outcome is DownloadOutcome.Success)
        assertArrayEquals(body, (outcome as DownloadOutcome.Success).file.readBytes())

        assertNotNull(server.takeRequest().getHeader("Range")) // первая — с Range
        assertNull(server.takeRequest().getHeader("Range")) // вторая — заново
    }

    @Test
    fun `single book file zip is extracted`() = runBlocking {
        val inner = "<fb2>book</fb2>".toByteArray()
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(zipOf("890864.fb2" to inner)))
                .setHeader("Content-Disposition", "attachment; filename=\"890864.fb2.zip\""),
        )
        val dir = tmp.newFolder("dl-zip")

        val outcome = downloader().download(server.url("/b/890864/fb2").toString(), dir, "flibusta:890864")

        assertTrue(outcome is DownloadOutcome.Success)
        val file = (outcome as DownloadOutcome.Success).file
        assertEquals("890864.fb2", file.name) // имя из записи архива
        assertArrayEquals(inner, file.readBytes())
        assertFalse(dir.listFiles()!!.any { it.name.endsWith(".part") })
    }

    @Test
    fun `multi entry zip is kept as is`() = runBlocking {
        val zip = zipOf("a.fb2" to "a".toByteArray(), "b.fb2" to "b".toByteArray())
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(zip))
                .setHeader("Content-Disposition", "attachment; filename=\"pack.zip\""),
        )
        val dir = tmp.newFolder("dl-zip-multi")

        val outcome = downloader().download(server.url("/files/pack").toString(), dir, "flibusta:5")

        assertTrue(outcome is DownloadOutcome.Success)
        val file = (outcome as DownloadOutcome.Success).file
        assertEquals("pack.zip", file.name)
        assertArrayEquals(zip, file.readBytes())
    }

    @Test
    fun `html response is detected`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setBody("<html><body>login</body></html>")
                .setHeader("Content-Type", "text/html; charset=UTF-8"),
        )
        val dir = tmp.newFolder("dl-html")

        val outcome = downloader().download(server.url("/dl/123").toString(), dir, "zlibrary:123")

        assertTrue(outcome is DownloadOutcome.HtmlPage)
    }

    @Test
    fun `http errors are classified`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val notFound = downloader().download(server.url("/b/x/fb2").toString(), tmp.newFolder("dl-404"), "flibusta:x")
        assertTrue(notFound is DownloadOutcome.Failed)
        assertFalse((notFound as DownloadOutcome.Failed).retryable)

        server.enqueue(MockResponse().setResponseCode(503))
        val unavailable = downloader().download(server.url("/b/y/fb2").toString(), tmp.newFolder("dl-503"), "flibusta:y")
        assertTrue((unavailable as DownloadOutcome.Failed).retryable)

        server.enqueue(MockResponse().setResponseCode(429))
        val tooMany = downloader().download(server.url("/b/z/fb2").toString(), tmp.newFolder("dl-429"), "flibusta:z")
        assertTrue((tooMany as DownloadOutcome.Failed).retryable)
    }

    @Test
    fun `network failure keeps part file for resume`() = runBlocking {
        val url = server.url("/b/6/fb2").toString()
        val dir = tmp.newFolder("dl-net")
        val partBytes = ByteArray(10 * 1024)
        File(dir, BookDownloader.partFileName(url)).writeBytes(partBytes)

        // Обрыв соединения в начале: политика — у ответа, не у сервера (OkHttp 4.x).
        server.enqueue(MockResponse().apply { socketPolicy = SocketPolicy.DISCONNECT_AT_START })

        val outcome = downloader().download(url, dir, "flibusta:6")

        assertTrue(outcome is DownloadOutcome.Failed)
        assertTrue((outcome as DownloadOutcome.Failed).retryable)
        assertArrayEquals(partBytes, File(dir, BookDownloader.partFileName(url)).readBytes())
    }

    @Test
    fun `empty response fails`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer())) // пустое тело

        val outcome = downloader().download(server.url("/b/7/fb2").toString(), tmp.newFolder("dl-empty"), "flibusta:7")

        assertTrue(outcome is DownloadOutcome.Failed)
        assertFalse((outcome as DownloadOutcome.Failed).retryable)
    }

    // --- имена файлов и заголовки (unit) ---

    @Test
    fun `resolve file name from content disposition`() {
        val url = "https://example.com/files/x"
        assertEquals(
            "Книга.epub",
            BookDownloader.resolveFileName("attachment; filename=\"Книга.epub\"", url, "id"),
        )
        assertEquals(
            "book name.epub",
            BookDownloader.resolveFileName("attachment; filename*=UTF-8''book%20name.epub", url, "id"),
        )
    }

    @Test
    fun `fallback file name uses known format segments only`() {
        assertEquals(
            "flibusta_890864.fb2",
            BookDownloader.fallbackFileName("https://flibusta.site/b/890864/fb2", "flibusta:890864"),
        )
        assertEquals( // get.php — книжного расширения в URL нет
            "libgen_abc",
            BookDownloader.fallbackFileName("https://libgen.gl/get.php?md5=x&key=y", "libgen:abc"),
        )
        assertEquals(
            "src_1.epub",
            BookDownloader.fallbackFileName("https://host/files/src_1.epub?v=2", "src:1"),
        )
    }

    @Test
    fun `sanitize file name strips path and control characters`() {
        assertEquals("passwd", BookDownloader.sanitizeFileName("../../etc/passwd"))
        assertEquals("evil.exe", BookDownloader.sanitizeFileName("..\\..\\evil.exe"))
        assertEquals("a_b_c.txt", BookDownloader.sanitizeFileName("a\u0000b:c.txt"))
        assertEquals("book", BookDownloader.sanitizeFileName("///"))
    }

    @Test
    fun `sanitize file name limits length keeping extension`() {
        val cleaned = BookDownloader.sanitizeFileName("x".repeat(200) + ".epub")
        assertEquals(120, cleaned.length)
        assertTrue(cleaned.endsWith(".epub"))
    }

    @Test
    fun `parse content range total`() {
        assertEquals(1234L, BookDownloader.parseContentRangeTotal("bytes 0-99/1234"))
        assertNull(BookDownloader.parseContentRangeTotal("bytes */0"))
        assertNull(BookDownloader.parseContentRangeTotal(null))
    }

    @Test
    fun `part file name is stable per url`() {
        val a = BookDownloader.partFileName("https://example.com/a")
        val b = BookDownloader.partFileName("https://example.com/a")
        val c = BookDownloader.partFileName("https://example.com/b")
        assertEquals(a, b)
        assertTrue(a != c)
        assertTrue(a.endsWith(".part"))
    }
}
