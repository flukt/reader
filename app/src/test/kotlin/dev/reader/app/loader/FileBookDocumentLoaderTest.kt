package dev.reader.app.loader

import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.parser.BookParser
import dev.reader.bookio.api.parser.ParserRegistry
import dev.reader.bookio.api.source.BookSource
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class FileBookDocumentLoaderTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    /** Фейк-парсер: запоминает источник и отдаёт фиксированный документ. */
    private class RecordingParser(override val supportedExtensions: Set<String>) : BookParser {
        var parsedSource: BookSource? = null

        override fun parse(source: BookSource): BookDocument {
            parsedSource = source
            return BookDocument(title = "Тест", chapters = emptyList())
        }
    }

    private val epubParser = RecordingParser(setOf("epub"))
    private val fb2Parser = RecordingParser(setOf("fb2"))
    private val registry = ParserRegistry(listOf(epubParser, fb2Parser))

    private fun newLoader(): FileBookDocumentLoader {
        val cache = ContentUriCache(tempDir.root) { ByteArrayInputStream("данные книги".toByteArray()) }
        return FileBookDocumentLoader(registry, cache)
    }

    private fun book(format: BookFormat, location: String?) = Book(
        id = "b1",
        title = "Книга",
        authors = emptyList(),
        format = format,
        location = location,
        addedAtEpochMs = 0L,
    )

    @Test
    fun `file path source is passed to parser as is`() = runTest {
        val loader = newLoader()

        loader.load(book(BookFormat.EPUB, "/storage/books/book.epub"))

        assertEquals(BookSource.FilePath("/storage/books/book.epub"), epubParser.parsedSource)
    }

    @Test
    fun `content uri is cached and passed as file path`() = runTest {
        val loader = newLoader()

        loader.load(book(BookFormat.EPUB, "content://provider/document/doc1"))

        val source = epubParser.parsedSource
        assertTrue("парсер должен получить FilePath кэша", source is BookSource.FilePath)
        val path = (source as BookSource.FilePath).path
        assertTrue("кэш-файл в books/<sha1>.epub", path.contains("/books/") && path.endsWith(".epub"))
    }

    @Test
    fun `content uri without extension cannot resolve parser`() = runTest {
        val loader = newLoader()

        // У непрозрачного URI расширения нет, формат UNKNOWN — парсер не выбрать.
        val result = runCatching { loader.load(book(BookFormat.UNKNOWN, "content://provider/document/doc2")) }

        val error = result.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error!!.message!!.contains("парсер"))
    }

    @Test
    fun `missing location fails with clear error`() = runTest {
        val loader = newLoader()

        val result = runCatching { loader.load(book(BookFormat.EPUB, null)) }

        assertTrue(result.exceptionOrNull()!!.message!!.contains("ещё не скачана"))
    }

    @Test
    fun `unsupported reflow format fails`() = runTest {
        val loader = newLoader()

        val result = runCatching { loader.load(book(BookFormat.UNKNOWN, "/storage/books/book.xyz")) }

        assertTrue(result.exceptionOrNull()!!.message!!.contains("парсер"))
    }
}
