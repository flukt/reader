package dev.reader.app.loader

import dev.reader.bookio.api.parser.ParserRegistry
import dev.reader.bookio.api.source.BookSource
import dev.reader.core.domain.metadata.BookMetadata
import dev.reader.core.domain.metadata.BookMetadataExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Извлечение метаданных при импорте через лёгкий путь парсеров ([dev.reader.bookio.api.parser.BookParser.parseMetadata]):
 * EPUB — container.xml + OPF, FB2 — только <description>; тело книги не читается.
 *
 * Резолв источника — как у [FileBookDocumentLoader]: content-URI (SAF) копируется
 * в кэш ([ContentUriCache]), парсер выбирается по расширению. Фиксированные форматы
 * (PDF/DJVU) и неизвестные расширения метаданных не имеют — null.
 * Любая ошибка чтения/парсинга глотается: импорт не должен падать из-за метаданных.
 */
class ParserMetadataExtractor(
    private val parserRegistry: ParserRegistry,
    private val contentUriCache: ContentUriCache,
) : BookMetadataExtractor {

    override suspend fun extract(location: String, fileName: String): BookMetadata? =
        withContext(Dispatchers.IO) {
            runCatching {
                val extension = fileName.substringAfterLast('.', "").lowercase()
                val source = if (location.startsWith("content://")) {
                    val cached = contentUriCache.cachedFile(location, extension)
                    BookSource.FilePath(cached.absolutePath)
                } else {
                    BookSource.FilePath(location)
                }

                val parser = parserRegistry.parserFor(source.path) ?: return@runCatching null
                val document = parser.parseMetadata(source)
                BookMetadata(
                    title = document.title.trim(),
                    authors = document.authors.map { it.trim() }.filter { it.isNotEmpty() },
                )
            }.getOrNull()
        }
}