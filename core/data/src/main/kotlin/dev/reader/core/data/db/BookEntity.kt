package dev.reader.core.data.db

import androidx.room.ColumnInfo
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
    /** URL загрузки из каталога (для retry); null — книга не из каталога. */
    val downloadUrl: String?,
    /** Размер файла из каталога; DEFAULT 0 — для ALTER TABLE в миграции 2→3. */
    @ColumnInfo(defaultValue = "0") val downloadSizeBytes: Long,
    /** Избранное; DEFAULT 0 — для ALTER TABLE в миграции 3→4. */
    @ColumnInfo(defaultValue = "0") val isFavorite: Boolean,
)