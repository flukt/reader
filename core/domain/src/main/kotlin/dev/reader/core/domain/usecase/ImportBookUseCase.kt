package dev.reader.core.domain.usecase

import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import java.util.UUID

/**
 * Импорт книги из внешнего источника (файл/URI, выбранный через SAF).
 * Метаданные на скелете берутся из имени файла; извлечение метаданных из EPUB/FB2 — TODO.
 */
class ImportBookUseCase(
    private val bookRepository: BookRepository,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    suspend operator fun invoke(location: String, displayName: String): Book {
        // SAF отдаёт непрозрачный URI и человекочитаемое имя файла — метаданные
        // выводим из displayName; если его нет — из пути в location.
        val sourceName = displayName.ifBlank { location.substringAfterLast('/').substringBefore('?') }
        val fileName = sourceName.substringBefore('?')
        val title = fileName.substringBeforeLast('.', fileName).ifBlank { "Без названия" }
        val format = BookFormat.fromExtension(fileName.substringAfterLast('.', ""))

        val book = Book(
            id = idGenerator(),
            title = title,
            authors = emptyList(), // TODO: извлечь из метаданных книги при первом открытии
            format = format,
            location = location,
            addedAtEpochMs = nowMillis(),
        )
        bookRepository.upsert(book)
        return book
    }
}