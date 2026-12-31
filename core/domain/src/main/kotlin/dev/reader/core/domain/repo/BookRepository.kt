package dev.reader.core.domain.repo

import dev.reader.core.domain.model.Book
import kotlinx.coroutines.flow.Flow

/** Репозиторий библиотеки пользователя. */
interface BookRepository {
    /** Все книги; фильтрация/сортировка — через [dev.reader.core.domain.model.apply]. */
    fun observeAll(): Flow<List<Book>>

    suspend fun getById(id: String): Book?

    suspend fun upsert(book: Book)

    suspend fun delete(id: String)

    suspend fun updateProgress(id: String, percent: Int)

    suspend fun markOpened(id: String, atEpochMs: Long)

    /** Переключение книги в избранном/из избранного. */
    suspend fun setFavorite(id: String, favorite: Boolean)
}