package dev.reader.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Сущность заметки к книге; индекс по bookId — выборка списка заметок книги. */
@Entity(tableName = "notes", indices = [Index(value = ["bookId"])])
data class NoteEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val quotedText: String,
    val text: String,
    val createdAtEpochMs: Long,
)
