package dev.reader.core.data.mapper

import dev.reader.core.data.db.BookEntity
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Мапперы BookEntity <-> Book. JSON авторов — kotlinx.serialization (чистый JVM, тестируем без Android). */

fun BookEntity.toDomain(): Book = Book(
    id = id,
    title = title,
    authors = parseAuthors(authorsJson),
    format = runCatching { BookFormat.valueOf(format) }.getOrDefault(BookFormat.UNKNOWN),
    location = location,
    addedAtEpochMs = addedAtEpochMs,
    lastOpenedAtEpochMs = lastOpenedAtEpochMs,
    progressPercent = progressPercent,
    downloadUrl = downloadUrl,
    downloadSizeBytes = downloadSizeBytes,
    isFavorite = isFavorite,
)

fun Book.toEntity(): BookEntity = BookEntity(
    id = id,
    title = title,
    authorsJson = Json.encodeToString(authors),
    format = format.name,
    location = location,
    addedAtEpochMs = addedAtEpochMs,
    lastOpenedAtEpochMs = lastOpenedAtEpochMs,
    progressPercent = progressPercent,
    downloadUrl = downloadUrl,
    downloadSizeBytes = downloadSizeBytes,
    isFavorite = isFavorite,
)

internal fun parseAuthors(json: String): List<String> {
    if (json.isBlank()) return emptyList()
    val decoded = runCatching { Json.decodeFromString<List<String>>(json) }.getOrNull() ?: return emptyList()
    return decoded.filter { it.isNotBlank() }
}
