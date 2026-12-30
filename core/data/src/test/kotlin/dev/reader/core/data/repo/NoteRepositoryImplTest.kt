package dev.reader.core.data.repo

import dev.reader.core.data.db.NoteDao
import dev.reader.core.data.db.NoteEntity
import dev.reader.core.domain.model.Note
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** NoteRepositoryImpl поверх фейкового DAO: маппинг и делегирование запросов. */
class NoteRepositoryImplTest {

    private class FakeNoteDao : NoteDao {
        val rows = mutableListOf<NoteEntity>()
        private val state = MutableStateFlow<List<NoteEntity>>(emptyList())
        var lastQueriedBookId: String? = null

        override fun observeForBook(bookId: String): Flow<List<NoteEntity>> {
            lastQueriedBookId = bookId
            return state.map { list -> list.filter { it.bookId == bookId }.sortedByDescending { it.createdAtEpochMs } }
        }

        override suspend fun upsert(entity: NoteEntity) {
            rows.removeAll { it.id == entity.id }
            rows += entity
            state.value = rows.toList()
        }

        override suspend fun deleteById(id: String) {
            rows.removeAll { it.id == id }
            state.value = rows.toList()
        }
    }

    private val dao = FakeNoteDao()
    private val repository = NoteRepositoryImpl(dao)

    @Test
    fun `observe maps entities to domain notes`() = runTest {
        repository.add(Note("n1", "book-1", 0, "цитата", "текст", 100L))
        repository.add(Note("n2", "book-1", 1, "другая цитата", "ещё текст", 200L))

        val notes = repository.observeForBook("book-1").first()

        assertEquals("book-1", dao.lastQueriedBookId)
        // Новые сверху.
        assertEquals(listOf("n2", "n1"), notes.map { it.id })
        assertEquals("текст", notes.last().text)
    }

    @Test
    fun `observe filters by book`() = runTest {
        repository.add(Note("n1", "book-1", 0, "q", "t", 100L))
        repository.add(Note("n2", "book-2", 0, "q", "t", 100L))

        val notes = repository.observeForBook("book-2").first()

        assertEquals(listOf("n2"), notes.map { it.id })
    }

    @Test
    fun `delete removes note`() = runTest {
        repository.add(Note("n1", "book-1", 0, "q", "t", 100L))

        repository.delete("n1")

        assertEquals(emptyList<NoteEntity>(), dao.rows)
    }
}
