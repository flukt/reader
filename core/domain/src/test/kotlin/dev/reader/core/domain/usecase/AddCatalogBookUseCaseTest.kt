package dev.reader.core.domain.usecase

import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.DownloadManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddCatalogBookUseCaseTest {

    private class FakeBookRepository : BookRepository {
        val saved = mutableListOf<Book>()
        override fun observeAll(): Flow<List<Book>> = flowOf(saved.toList())
        override suspend fun getById(id: String): Book? = saved.find { it.id == id }
        override suspend fun upsert(book: Book) {
            saved.removeAll { it.id == book.id }
            saved += book
        }

        override suspend fun delete(id: String) { saved.removeAll { it.id == id } }
        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) = Unit
        override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
    }

    private class FakeCatalogRepository(
        private val links: List<DownloadLink> = listOf(
            DownloadLink("https://example.com/book.fb2", BookFormat.FB2, 512 * 1024),
        ),
    ) : CatalogRepository {
        override suspend fun sources() = emptyList<dev.reader.core.domain.model.CatalogSource>()
        override suspend fun search(sourceId: String, query: String) = emptyList<CatalogSearchResult>()
        override suspend fun searchAuthors(sourceId: String, query: String) =
            emptyList<dev.reader.core.domain.model.CatalogAuthor>()
        override suspend fun authorBooks(sourceId: String, authorId: String) = emptyList<CatalogSearchResult>()
        override suspend fun downloadLinks(sourceId: String, externalId: String) = links
    }

    private class FakeDownloadManager : DownloadManager {
        val enqueued = mutableListOf<Pair<DownloadLink, String>>()
        val retried = mutableListOf<Pair<DownloadLink, String>>()
        override fun enqueue(link: DownloadLink, bookId: String) { enqueued += link to bookId }
        override fun retry(link: DownloadLink, bookId: String) { retried += link to bookId }
        override fun observeStates(): Flow<Map<String, DownloadState>> = flowOf(emptyMap())
    }

    private val result = CatalogSearchResult(
        sourceId = "flibusta",
        externalId = "/get/mirror/abc123?fb2=1",
        title = "Капитанская дочка",
        author = "Пушкин А.С.",
        format = BookFormat.FB2,
        sizeBytes = 512 * 1024,
    )

    @Test
    fun `adds book to library and enqueues download`() = runTest {
        val books = FakeBookRepository()
        val downloads = FakeDownloadManager()
        val useCase = AddCatalogBookUseCase(
            catalogRepository = FakeCatalogRepository(),
            bookRepository = books,
            downloadManager = downloads,
            nowMillis = { 1000L },
        )

        val book = useCase(result)

        assertEquals("flibusta:/get/mirror/abc123?fb2=1", book.id)
        assertEquals("Капитанская дочка", book.title)
        assertEquals(listOf("Пушкин А.С."), book.authors)
        assertNull(book.location)
        assertEquals(1000L, book.addedAtEpochMs)
        // URL и размер сохраняются для retry из библиотеки.
        assertEquals("https://example.com/book.fb2", book.downloadUrl)
        assertEquals(512 * 1024L, book.downloadSizeBytes)
        assertEquals(listOf(book), books.saved)
        assertEquals(1, downloads.enqueued.size)
        assertEquals(book.id, downloads.enqueued.single().second)
    }

    @Test
    fun `fails when catalog returns no download links`() = runTest {
        val useCase = AddCatalogBookUseCase(
            catalogRepository = FakeCatalogRepository(links = emptyList()),
            bookRepository = FakeBookRepository(),
            downloadManager = FakeDownloadManager(),
        )
        try {
            useCase(result)
            throw AssertionError("expected error")
        } catch (e: IllegalStateException) {
            // ok
        }
    }

    @Test
    fun `unknown format falls back to link format`() = runTest {
        val books = FakeBookRepository()
        val useCase = AddCatalogBookUseCase(
            catalogRepository = FakeCatalogRepository(),
            bookRepository = books,
            downloadManager = FakeDownloadManager(),
        )
        val book = useCase(result.copy(format = BookFormat.UNKNOWN))
        assertEquals(BookFormat.FB2, book.format)
    }
}