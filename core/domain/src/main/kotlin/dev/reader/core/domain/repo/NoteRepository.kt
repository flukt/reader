package dev.reader.core.domain.repo

import dev.reader.core.domain.model.Note
import kotlinx.coroutines.flow.Flow

/** Хранилище заметок к книгам. */
interface NoteRepository {

    /** Заметки книги, новые сверху. */
    fun observeForBook(bookId: String): Flow<List<Note>>

    suspend fun add(note: Note)

    suspend fun delete(id: String)
}
