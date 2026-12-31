package dev.reader.core.data.repo

import dev.reader.core.data.db.BookDao
import dev.reader.core.data.mapper.toDomain
import dev.reader.core.data.mapper.toEntity
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.repo.BookRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BookRepositoryImpl @Inject constructor(
    private val bookDao: BookDao,
) : BookRepository {

    override fun observeAll(): Flow<List<Book>> =
        bookDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun getById(id: String): Book? = bookDao.getById(id)?.toDomain()

    override suspend fun upsert(book: Book) = bookDao.upsert(book.toEntity())

    override suspend fun delete(id: String) = bookDao.deleteById(id)

    override suspend fun updateProgress(id: String, percent: Int) =
        bookDao.updateProgress(id, percent.coerceIn(0, 100))

    override suspend fun markOpened(id: String, atEpochMs: Long) =
        bookDao.markOpened(id, atEpochMs)

    override suspend fun setFavorite(id: String, favorite: Boolean) =
        bookDao.setFavorite(id, favorite)
}