package dev.reader.core.data.repo

import androidx.room.Room
import dev.reader.core.data.db.ReaderDatabase
import dev.reader.core.domain.model.Note
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Тесты репозитория заметок на настоящем SQLite (Robolectric, JVM — внутри Docker-гейта):
 * DAO-запросы Room (сортировка, удаление) + мапперы доменной модели.
 */
@RunWith(RobolectricTestRunner::class)
class NoteRepositoryRoomTest {

    private lateinit var db: ReaderDatabase
    private lateinit var repository: NoteRepositoryImpl

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, ReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NoteRepositoryImpl(db.noteDao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `add persists note and observe returns it`() = runBlocking {
        repository.add(note("1", "book-1", createdAtEpochMs = 100))

        val notes = repository.observeForBook("book-1").first()
        assertEquals(1, notes.size)
        assertEquals("цитата", notes.single().quotedText)
        assertEquals("текст заметки", notes.single().text)
    }

    @Test
    fun `observe sorts notes by createdAt descending`() = runBlocking {
        repository.add(note("1", "book-1", createdAtEpochMs = 100))
        repository.add(note("2", "book-1", createdAtEpochMs = 300))
        repository.add(note("3", "book-1", createdAtEpochMs = 200))

        val notes = repository.observeForBook("book-1").first()
        assertEquals(listOf("2", "3", "1"), notes.map { it.id })
    }

    @Test
    fun `observe isolates notes of different books`() = runBlocking {
        repository.add(note("1", "book-1"))
        repository.add(note("2", "book-2"))

        assertEquals(listOf("1"), repository.observeForBook("book-1").first().map { it.id })
        assertEquals(listOf("2"), repository.observeForBook("book-2").first().map { it.id })
    }

    @Test
    fun `delete removes note by id`() = runBlocking {
        repository.add(note("1", "book-1"))
        repository.add(note("2", "book-1"))

        repository.delete("1")

        // После удаления остаётся только заметка "2".
        assertEquals(listOf("2"), repository.observeForBook("book-1").first().map { it.id })
    }

    @Test
    fun `upsert with same id replaces note`() = runBlocking {
        repository.add(note("1", "book-1", text = "первая версия"))
        repository.add(note("1", "book-1", text = "вторая версия"))

        val notes = repository.observeForBook("book-1").first()
        assertEquals(1, notes.size)
        assertEquals("вторая версия", notes.single().text)
    }

    private fun note(
        id: String,
        bookId: String,
        createdAtEpochMs: Long = 0,
        text: String = "текст заметки",
    ) = Note(
        id = id,
        bookId = bookId,
        chapterIndex = 0,
        quotedText = "цитата",
        text = text,
        createdAtEpochMs = createdAtEpochMs,
    )
}