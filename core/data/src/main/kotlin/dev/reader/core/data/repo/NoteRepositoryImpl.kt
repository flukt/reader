package dev.reader.core.data.repo

import dev.reader.core.data.db.NoteDao
import dev.reader.core.data.mapper.toDomain
import dev.reader.core.data.mapper.toEntity
import dev.reader.core.domain.model.Note
import dev.reader.core.domain.repo.NoteRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoteRepositoryImpl @Inject constructor(
    private val noteDao: NoteDao,
) : NoteRepository {

    override fun observeForBook(bookId: String): Flow<List<Note>> =
        noteDao.observeForBook(bookId).map { entities -> entities.map { it.toDomain() } }

    override suspend fun add(note: Note) = noteDao.upsert(note.toEntity())

    override suspend fun delete(id: String) = noteDao.deleteById(id)
}
