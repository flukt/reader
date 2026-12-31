package dev.reader.core.domain.usecase

import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.DownloadManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class StartDownloadUseCaseTest {

    private class FakeBookRepository(initial: List<Book> = emptyList()) : BookRepository {
        val books = initial.toMutableList()
        override fun observeAll(): Flow<List<Book>> = flowOf(books.toList())
        override suspend fun getById(id: String): Book? = books.find { it.id == id }
        override suspend fun upsert(book: Book) {
            books.removeAll { it.id == book.id }
            books += book
        }

        override suspend fun delete(id: String) { books.removeAll { it.id == id } }
        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) = Unit
        override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
    }

    private class FakeDownloadManager : DownloadManager {
        val retried = mutableListOf<Pair<DownloadLink, String>>()
        override fun enqueue(link: DownloadLink, bookId: String) = Unit
        override fun retry(link: DownloadLink, bookId: String) { retried += link to bookId }
        override fun observeStates(): Flow<Map<String, DownloadState>> = flowOf(emptyMap())
    }

    private fun book(location: String? = null, url: String? = "https://example.com/b.fb2", size: Long = 1024) = Book(
        id = "flibusta:1",
        title = "Книга",
        authors = emptyList(),
        format = BookFormat.FB2,
        location = location,
        addedAtEpochMs = 0,
        downloadUrl = url,
        downloadSizeBytes = size,
    )

    @Test
    fun `retry re-enqueues with saved url and size`() = runTest {
        val repo = FakeBookRepository(listOf(book()))
        val downloads = FakeDownloadManager()
        StartDownloadUseCase(repo, downloads)("flibusta:1")

        assertEquals(
            listOf(DownloadLink("https://example.com/b.fb2", BookFormat.FB2, 1024) to "flibusta:1"),
            downloads.retried,
        )
    }

    @Test
    fun `no-op when book already downloaded`() = runTest {
        val repo = FakeBookRepository(listOf(book(location = "/tmp/b.fb2")))
        val downloads = FakeDownloadManager()
        StartDownloadUseCase(repo, downloads)("flibusta:1")

        assertEquals(emptyList<Pair<DownloadLink, String>>(), downloads.retried)
    }

    @Test
    fun `no-op without saved url`() = runTest {
        val repo = FakeBookRepository(listOf(book(url = null)))
        val downloads = FakeDownloadManager()
        StartDownloadUseCase(repo, downloads)("flibusta:1")

        assertEquals(emptyList<Pair<DownloadLink, String>>(), downloads.retried)
    }

    @Test
    fun `no-op for unknown book`() = runTest {
        val downloads = FakeDownloadManager()
        StartDownloadUseCase(FakeBookRepository(), downloads)("flibusta:404")

        assertEquals(emptyList<Pair<DownloadLink, String>>(), downloads.retried)
    }
}
