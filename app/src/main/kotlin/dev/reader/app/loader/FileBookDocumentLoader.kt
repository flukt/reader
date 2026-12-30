package dev.reader.app.loader

import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.parser.ParserRegistry
import dev.reader.bookio.api.source.BookSource
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Загрузка рефлоу-форматов (EPUB/FB2) через [ParserRegistry].
 * Фиксированные форматы (PDF/DJVU) идут отдельным путём постраничного рендера
 * в ReaderViewModel (FixedLayoutRendererFactory) и сюда не попадают.
 *
 * Книги, импортированные через SAF (content-URI), сначала копируются в кэш
 * приложения ([ContentUriCache]): парсеры работают с файлами, а content-URI
 * непрозрачен (расширения может не быть).
 */
class FileBookDocumentLoader(
    private val parserRegistry: ParserRegistry,
    private val contentUriCache: ContentUriCache,
) : BookDocumentLoader {

    override suspend fun load(book: Book): BookDocument = withContext(Dispatchers.IO) {
        val location = book.location ?: error("Книга «${book.title}» ещё не скачана")

        val source = if (location.startsWith("content://")) {
            val cached = contentUriCache.cachedFile(location, book.formatExtension())
            BookSource.FilePath(cached.absolutePath)
        } else {
            BookSource.FilePath(location)
        }

        val parser = parserRegistry.parserFor(source.path)
            ?: error("Не удалось определить парсер книги «${book.title}»: формат не поддерживается")

        parser.parse(source)
    }

    /** Расширение файла книги: из формата (для SAF-книг) либо из имени в location. */
    private fun Book.formatExtension(): String = when (format) {
        BookFormat.EPUB -> "epub"
        BookFormat.FB2 -> "fb2"
        BookFormat.PDF -> "pdf"
        BookFormat.DJVU -> "djvu"
        BookFormat.UNKNOWN -> location?.substringAfterLast('.', "")?.lowercase().orEmpty()
    }
}
