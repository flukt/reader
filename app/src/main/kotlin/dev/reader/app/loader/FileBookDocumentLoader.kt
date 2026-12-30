package dev.reader.app.loader

import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.parser.ParserRegistry
import dev.reader.bookio.api.source.BookSource
import dev.reader.core.domain.model.Book
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Загрузка рефлоу-форматов (EPUB/FB2) через [ParserRegistry].
 * Фиксированные форматы (PDF/DJVU) идут отдельным путём постраничного рендера — TODO.
 */
class FileBookDocumentLoader(
    private val parserRegistry: ParserRegistry,
) : BookDocumentLoader {

    override suspend fun load(book: Book): BookDocument = withContext(Dispatchers.IO) {
        val location = book.location ?: error("Книга «${book.title}» ещё не скачана")

        val source = when {
            location.startsWith("content://") -> BookSource.ContentUri(location)
            else -> BookSource.FilePath(location)
        }

        val parser = parserRegistry.parserFor(location)
            ?: error("Формат ${book.format.name.lowercase()} пока не поддерживается рендером (PDF/DJVU — TODO этапа реализации)")

        parser.parse(source)
    }
}