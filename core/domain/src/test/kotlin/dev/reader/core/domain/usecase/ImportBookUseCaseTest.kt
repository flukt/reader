package dev.reader.core.domain.usecase

import dev.reader.core.domain.metadata.BookMetadata
import dev.reader.core.domain.metadata.BookMetadataExtractor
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
        override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
    }

    /** Фейковый экстрактор метаданных: фиксированный результат или исключение. */
    private class FakeExtractor(
        private val result: BookMetadata?,
        private val error: Exception? = null,
    ) : BookMetadataExtractor {
        var lastLocation: String? = null
        var lastFileName: String? = null

        override suspend fun extract(location: String, fileName: String): BookMetadata? {
            lastLocation = location
            lastFileName = fileName
            error?.let { throw it }
            return result
        }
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
        assertEquals("book 1", book.title) // имя файла из displayName, без расширения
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

    // ---------- извлечение метаданных (этап 6) ----------

    @Test
    fun `metadata from extractor wins over file name`() = runTest {
        val books = FakeBookRepository()
        val extractor = FakeExtractor(BookMetadata("Война и мир", listOf("Лев Толстой")))
        val useCase = ImportBookUseCase(books, metadataExtractor = extractor, idGenerator = { "id" })

        val book = useCase("/storage/emulated/0/Download/book.fb2", "book.fb2")

        assertEquals("Война и мир", book.title)
        assertEquals(listOf("Лев Толстой"), book.authors)
        assertEquals(BookFormat.FB2, book.format) // формат — всё равно из имени файла
        assertEquals("/storage/emulated/0/Download/book.fb2", extractor.lastLocation)
        assertEquals("book.fb2", extractor.lastFileName)
        assertEquals(listOf(book), books.saved) // один upsert
    }

    @Test
    fun `extractor failure falls back to file name`() = runTest {
        val useCase = ImportBookUseCase(
            FakeBookRepository(),
            metadataExtractor = FakeExtractor(null, error = IllegalStateException("битый файл")),
            idGenerator = { "id" },
        )
        val book = useCase("/storage/book.epub", "book.epub")
        assertEquals("book", book.title)
        assertEquals(emptyList<String>(), book.authors)
    }

    @Test
    fun `null metadata falls back to file name`() = runTest {
        val useCase = ImportBookUseCase(
            FakeBookRepository(),
            metadataExtractor = FakeExtractor(null), // формат без метаданных (PDF/DJVU)
            idGenerator = { "id" },
        )
        val book = useCase("/storage/book.pdf", "book.pdf")
        assertEquals("book", book.title)
        assertEquals(emptyList<String>(), book.authors)
    }

    @Test
    fun `blank metadata title falls back to file name`() = runTest {
        val useCase = ImportBookUseCase(
            FakeBookRepository(),
            metadataExtractor = FakeExtractor(BookMetadata("   ", listOf("Автор"))),
            idGenerator = { "id" },
        )
        val book = useCase("/storage/book.fb2", "book.fb2")
        assertEquals("book", book.title)
        assertEquals(emptyList<String>(), book.authors) // пустые метаданные не используются целиком
    }

    @Test
    fun `metadata without authors keeps empty list`() = runTest {
        val useCase = ImportBookUseCase(
            FakeBookRepository(),
            metadataExtractor = FakeExtractor(BookMetadata("Только название")),
            idGenerator = { "id" },
        )
        val book = useCase("/storage/book.epub", "book.epub")
        assertEquals("Только название", book.title)
        assertEquals(emptyList<String>(), book.authors)
    }
}