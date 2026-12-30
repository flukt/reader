package dev.reader.core.domain.usecase

import dev.reader.core.domain.metadata.BookMetadataExtractor
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import java.util.UUID

/**
 * Импорт книги из внешнего источника (файл/URI, выбранный через SAF).
 * Название и авторы извлекаются из файла ([BookMetadataExtractor], EPUB/FB2);
 * при сбое или неподдерживаемом формате — fallback на имя файла.
 */
class ImportBookUseCase(
    private val bookRepository: BookRepository,
    private val metadataExtractor: BookMetadataExtractor? = null,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    suspend operator fun invoke(location: String, displayName: String): Book {
        // SAF отдаёт непрозрачный URI и человекочитаемое имя файла — метаданные
        // выводим из displayName; если его нет — из пути в location.
        val sourceName = displayName.ifBlank { location.substringAfterLast('/').substringBefore('?') }
        val fileName = sourceName.substringBefore('?')
        val format = BookFormat.fromExtension(fileName.substringAfterLast('.', ""))

        // Метаданные из файла; при ошибке/пустоте — graceful fallback на имя файла.
        val metadata = metadataExtractor?.let { extractor ->
            runCatching { extractor.extract(location, fileName) }.getOrNull()
        }?.takeIf { it.title.isNotBlank() }

        val book = Book(
            id = idGenerator(),
            title = metadata?.title ?: fileName.substringBeforeLast('.', fileName).ifBlank { "Без названия" },
            authors = metadata?.authors.orEmpty(),
            format = format,
            location = location,
            addedAtEpochMs = nowMillis(),
        )
        bookRepository.upsert(book)
        return book
    }
}