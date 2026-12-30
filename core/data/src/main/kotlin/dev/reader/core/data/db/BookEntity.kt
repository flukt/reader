package dev.reader.core.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Сущность книги. Авторы хранятся JSON-массивом строк — для скелета достаточно;
 * нормализация в таблицу authors с FTS-поиском — TODO этапа реализации.
 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val authorsJson: String,
    val format: String,
    val location: String?,
    val addedAtEpochMs: Long,
    val lastOpenedAtEpochMs: Long?,
    val progressPercent: Int,
)