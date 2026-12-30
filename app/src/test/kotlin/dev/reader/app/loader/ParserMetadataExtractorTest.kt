package dev.reader.app.loader

import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.parser.BookParser
import dev.reader.bookio.api.parser.ParserRegistry
import dev.reader.bookio.api.source.BookSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class ParserMetadataExtractorTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    /** Фейк-парсер: лёгкий путь (parseMetadata) вместо полного разбора. */
    private class MetadataParser(
        override val supportedExtensions: Set<String>,
        private val document: BookDocument,
        private val error: Exception? = null,
    ) : BookParser {
        var parsedSource: BookSource? = null

        override fun parse(source: BookSource): BookDocument = error("полный разбор при извлечении метаданных не нужен")

        override fun parseMetadata(source: BookSource): BookDocument {
            parsedSource = source
            error?.let { throw it }
            return document
        }
    }

    private val epubParser = MetadataParser(
        setOf("epub"),
        BookDocument(title = "  Реальная книга  ", authors = listOf(" Автор ", "", "Второй"), chapters = emptyList()),
    )
    // Как в проде: в реестре только рефлоу-парсеры (PDF/DJVU рендерятся постранично, не парсятся).
    private val registry = ParserRegistry(listOf(epubParser))

    private fun newExtractor(): ParserMetadataExtractor {
        val cache = ContentUriCache(tempDir.root) { ByteArrayInputStream("данные книги".toByteArray()) }
        return ParserMetadataExtractor(registry, cache)
    }

    @Test
    fun `file path source is passed to parser and metadata trimmed`() = runTest {
        val extractor = newExtractor()

        val result = extractor.extract("/storage/books/book.epub", "book.epub")

        assertEquals(BookSource.FilePath("/storage/books/book.epub"), epubParser.parsedSource)
        assertEquals("Реальная книга", result?.title) // пробелы вокруг значения отброшены
        assertEquals(listOf("Автор", "Второй"), result?.authors) // пустое имя отброшено
    }

    @Test
    fun `content uri is cached and passed as file path`() = runTest {
        val extractor = newExtractor()

        extractor.extract("content://provider/document/doc1", "книга.epub")

        val source = epubParser.parsedSource
        assertTrue("парсер должен получить FilePath кэша", source is BookSource.FilePath)
        val path = (source as BookSource.FilePath).path
        assertTrue("кэш-файл в books/<sha1>.epub", path.contains("/books/") && path.endsWith(".epub"))
    }

    @Test
    fun `unsupported format yields null without parsing`() = runTest {
        val extractor = newExtractor()

        // PDF: парсера в реестре нет — экстрактор отдаёт null, парсеры не вызываются.
        val result = extractor.extract("/storage/books/book.pdf", "book.pdf")

        assertNull(result)
        assertNull(epubParser.parsedSource)
    }

    @Test
    fun `unknown extension yields null`() = runTest {
        val extractor = newExtractor()

        assertNull(extractor.extract("/storage/books/book.xyz", "book.xyz"))
    }

    @Test
    fun `parser failure yields null instead of exception`() = runTest {
        val failingParser = MetadataParser(
            setOf("fb2"),
            BookDocument(title = "x", chapters = emptyList()),
            error = RuntimeException("битый XML"),
        )
        val cache = ContentUriCache(tempDir.root) { ByteArrayInputStream(ByteArray(0)) }
        val extractor = ParserMetadataExtractor(ParserRegistry(listOf(failingParser)), cache)

        assertNull(extractor.extract("/storage/books/book.fb2", "book.fb2"))
    }
}