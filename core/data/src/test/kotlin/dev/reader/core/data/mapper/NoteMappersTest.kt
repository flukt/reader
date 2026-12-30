package dev.reader.core.data.mapper

import dev.reader.core.domain.model.Note
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteMappersTest {

    private val note = Note(
        id = "note-1",
        bookId = "book-1",
        chapterIndex = 3,
        quotedText = "Выделенная цитата",
        text = "Комментарий читателя",
        createdAtEpochMs = 1700000000000L,
    )

    @Test
    fun `roundtrip preserves all fields`() {
        assertEquals(note, note.toEntity().toDomain())
    }

    @Test
    fun `entity carries fields verbatim`() {
        val entity = note.toEntity()
        assertEquals("note-1", entity.id)
        assertEquals("book-1", entity.bookId)
        assertEquals(3, entity.chapterIndex)
        assertEquals("Выделенная цитата", entity.quotedText)
        assertEquals("Комментарий читателя", entity.text)
        assertEquals(1700000000000L, entity.createdAtEpochMs)
    }
}
