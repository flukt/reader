package dev.reader.core.data.download

import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.CatalogRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadCoordinatorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var books: FakeBookRepository
    private lateinit var catalog: FakeCatalogRepository
    private lateinit var coordinator: DownloadCoordinator

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        books = FakeBookRepository()
        catalog = FakeCatalogRepository()
        coordinator = DownloadCoordinator(BookDownloader(OkHttpClient()), books, catalog)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun book(id: String, location: String? = null, format: BookFormat = BookFormat.UNKNOWN) =
        Book(
            id = id,
            title = "Тест",
            authors = emptyList(),
            format = format,
            location = location,
            addedAtEpochMs = 0L,
        )

    @Test
    fun `success updates location and format`() = runBlocking {
        books.books["flibusta:1"] = book("flibusta:1")
        server.enqueue(
            MockResponse()
                .setBody("<epub>data</epub>")
                .setHeader("Content-Disposition", "attachment; filename=\"test.epub\""),
        )

        val result = coordinator.download(tmp.root, server.url("/b/1/epub").toString(), "flibusta:1")

        assertTrue(result is DownloadResult.Success)
        val updated = books.books.getValue("flibusta:1")
        assertEquals((result as DownloadResult.Success).file.absolutePath, updated.location)
        assertEquals(BookFormat.EPUB, updated.format)
    }

    @Test
    fun `html page triggers link re-resolve and one retry`() = runBlocking {
        books.books["libgen:abc"] = book("libgen:abc")
        val oldUrl = server.url("/get.php?md5=abc&key=OLD").toString()
        val newUrl = server.url("/get.php?md5=abc&key=NEW").toString()
        server.enqueue(
            MockResponse()
                .setBody("<html>expired</html>")
                .setHeader("Content-Type", "text/html"),
        )
        catalog.links = listOf(DownloadLink(newUrl, BookFormat.EPUB, 0))
        server.enqueue(
            MockResponse()
                .setBody("epub-bytes")
                .setHeader("Content-Disposition", "attachment; filename=\"new.epub\""),
        )

        val result = coordinator.download(tmp.root, oldUrl, "libgen:abc")

        assertTrue(result is DownloadResult.Success)
        assertEquals(listOf("libgen" to "abc"), catalog.calls) // sourceId/externalId разобраны из bookId
        assertEquals(BookFormat.EPUB, books.books.getValue("libgen:abc").format)
    }

    @Test
    fun `html page with unchanged link fails without retry`() = runBlocking {
        books.books["zlibrary:9"] = book("zlibrary:9")
        val url = server.url("/dl/9").toString()
        server.enqueue(
            MockResponse()
                .setBody("<html>login</html>")
                .setHeader("Content-Type", "text/html"),
        )
        catalog.links = listOf(DownloadLink(url, BookFormat.EPUB, 0)) // каталог дал ту же ссылку

        val result = coordinator.download(tmp.root, url, "zlibrary:9")

        assertTrue(result is DownloadResult.Failure)
        assertFalse((result as DownloadResult.Failure).retryable)
        assertEquals(1, server.requestCount) // второй попытки скачивания не было
    }

    @Test
    fun `missing book fails`() = runBlocking {
        val result = coordinator.download(tmp.root, "https://example.com/x.fb2", "flibusta:404")

        assertTrue(result is DownloadResult.Failure)
        assertFalse((result as DownloadResult.Failure).retryable)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `already downloaded book skips network`() = runBlocking {
        val existing = tmp.newFile("already.epub")
        books.books["flibusta:2"] = book("flibusta:2", location = existing.absolutePath)

        val result = coordinator.download(tmp.root, "https://example.com/never.fb2", "flibusta:2")

        assertTrue(result is DownloadResult.Success)
        assertEquals(existing.absolutePath, (result as DownloadResult.Success).file.absolutePath)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `book deleted during download removes file`() = runBlocking {
        books.books["flibusta:3"] = book("flibusta:3")
        server.enqueue(
            MockResponse()
                .setBody("epub")
                .setHeader("Content-Disposition", "attachment; filename=\"gone.epub\""),
        )

        val result = coordinator.download(
            rootDir = tmp.root,
            url = server.url("/b/3/epub").toString(),
            bookId = "flibusta:3",
        ) { _, _ -> books.books.remove("flibusta:3") } // пользователь удалил книгу во время загрузки

        assertTrue(result is DownloadResult.Success)
        assertFalse((result as DownloadResult.Success).file.exists()) // файл за собой убран
        assertTrue(books.books.isEmpty())
    }

    @Test
    fun `http errors pass through with classification`() = runBlocking {
        books.books["flibusta:5"] = book("flibusta:5")
        server.enqueue(MockResponse().setResponseCode(404))
        val notFound = coordinator.download(tmp.root, server.url("/b/5/fb2").toString(), "flibusta:5")
        assertFalse((notFound as DownloadResult.Failure).retryable)

        books.books["flibusta:6"] = book("flibusta:6")
        server.enqueue(MockResponse().setResponseCode(503))
        val unavailable = coordinator.download(tmp.root, server.url("/b/6/fb2").toString(), "flibusta:6")
        assertTrue((unavailable as DownloadResult.Failure).retryable)
    }

    @Test
    fun `external id with colon is parsed correctly`() = runBlocking {
        books.books["zlibrary:book:123"] = book("zlibrary:book:123")
        server.enqueue(
            MockResponse()
                .setBody("<html>login</html>")
                .setHeader("Content-Type", "text/html"),
        )

        coordinator.download(tmp.root, server.url("/dl/123").toString(), "zlibrary:book:123")

        assertEquals(listOf("zlibrary" to "book:123"), catalog.calls)
    }

    private class FakeBookRepository : BookRepository {
        val books = mutableMapOf<String, Book>()

        override fun observeAll(): Flow<List<Book>> = flowOf(books.values.toList())
        override suspend fun getById(id: String): Book? = books[id]
        override suspend fun upsert(book: Book) {
            books[book.id] = book
        }

        override suspend fun delete(id: String) {
            books.remove(id)
        }

        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) = Unit
        override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
    }

    private class FakeCatalogRepository : CatalogRepository {
        val calls = mutableListOf<Pair<String, String>>()
        var links: List<DownloadLink> = emptyList()

        override suspend fun sources(): List<CatalogSource> = emptyList()
        override suspend fun search(sourceId: String, query: String): List<CatalogSearchResult> = emptyList()
        override suspend fun searchAuthors(sourceId: String, query: String): List<CatalogAuthor> = emptyList()
        override suspend fun authorBooks(sourceId: String, authorId: String): List<CatalogSearchResult> = emptyList()
        override suspend fun downloadLinks(sourceId: String, externalId: String): List<DownloadLink> {
            calls += sourceId to externalId
            return links
        }
    }
}
