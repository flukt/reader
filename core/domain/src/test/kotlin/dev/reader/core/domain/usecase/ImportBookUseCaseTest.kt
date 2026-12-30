package dev.reader.core.domain.usecase

import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportBookUseCaseTest {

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
    }

    @Test
    fun `imports file by uri and derives title and format`() = runTest {
        val books = FakeBookRepository()
        val useCase = ImportBookUseCase(
            bookRepository = books,
            nowMillis = { 42L },
            idGenerator = { "fixed-id" },
        )

        val book = useCase(
            location = "content://com.android.providers.media.documents/document/book%201.epub",
            displayName = "book 1.epub",
        )

        assertEquals("fixed-id", book.id)
        assertEquals("book 1.epub", book.title) // имя файла до точки... проверим ниже
        assertEquals(BookFormat.EPUB, book.format)
        assertEquals(42L, book.addedAtEpochMs)
        assertEquals(listOf(book), books.saved)
    }

    @Test
    fun `title strips extension`() = runTest {
        val useCase = ImportBookUseCase(FakeBookRepository(), idGenerator = { "id" })
        val book = useCase("/storage/emulated/0/Download/Война и мир.fb2", "Война и мир.fb2")
        assertEquals("Война и мир", book.title)
        assertEquals(BookFormat.FB2, book.format)
    }

    @Test
    fun `unknown extension maps to UNKNOWN format`() = runTest {
        val useCase = ImportBookUseCase(FakeBookRepository(), idGenerator = { "id" })
        val book = useCase("/storage/book.txt", "book.txt")
        assertEquals(BookFormat.UNKNOWN, book.format)
    }
}