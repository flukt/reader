package dev.reader.core.data.mapper

import dev.reader.core.data.db.BookEntity
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import org.json.JSONArray

/** Мапперы BookEntity <-> Book. JSON авторов — через org.json (встроен в Android). */

fun BookEntity.toDomain(): Book = Book(
    id = id,
    title = title,
    authors = parseAuthors(authorsJson),
    format = runCatching { BookFormat.valueOf(format) }.getOrDefault(BookFormat.UNKNOWN),
    location = location,
    addedAtEpochMs = addedAtEpochMs,
    lastOpenedAtEpochMs = lastOpenedAtEpochMs,
    progressPercent = progressPercent,
)

fun Book.toEntity(): BookEntity = BookEntity(
    id = id,
    title = title,
    authorsJson = JSONArray(authors).toString(),
    format = format.name,
    location = location,
    addedAtEpochMs = addedAtEpochMs,
    lastOpenedAtEpochMs = lastOpenedAtEpochMs,
    progressPercent = progressPercent,
)

internal fun parseAuthors(json: String): List<String> {
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return (0 until array.length()).mapNotNull { i -> array.optString(i).takeIf { it.isNotBlank() } }
}