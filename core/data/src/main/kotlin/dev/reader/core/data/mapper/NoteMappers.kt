package dev.reader.core.data.mapper

import dev.reader.core.data.db.NoteEntity
import dev.reader.core.domain.model.Note

/** Мапперы NoteEntity <-> Note (чистый JVM, тестируются без Android). */

fun NoteEntity.toDomain(): Note = Note(
    id = id,
    bookId = bookId,
    chapterIndex = chapterIndex,
    quotedText = quotedText,
    text = text,
    createdAtEpochMs = createdAtEpochMs,
)

fun Note.toEntity(): NoteEntity = NoteEntity(
    id = id,
    bookId = bookId,
    chapterIndex = chapterIndex,
    quotedText = quotedText,
    text = text,
    createdAtEpochMs = createdAtEpochMs,
)
