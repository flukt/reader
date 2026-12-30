package dev.reader.core.data.mapper

import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class BookMappersTest {

    private val book = Book(
        id = "book-1",
        title = "Капитанская дочка",
        authors = listOf("Пушкин А.С.", ".second author"),
        format = BookFormat.FB2,
        location = "/data/user/0/files/book.fb2",
        addedAtEpochMs = 1000L,
        lastOpenedAtEpochMs = 2000L,
        progressPercent = 42,
    )

    @Test
    fun `roundtrip preserves all fields`() {
        val restored = book.toEntity().toDomain()
        assertEquals(book, restored)
    }

    @Test
    fun `authors serialize to json array`() {
        val entity = book.toEntity()
        assertEquals(listOf("Пушкин А.С.", ".second author"), parseAuthors(entity.authorsJson))
    }

    @Test
    fun `broken authors json falls back to empty list`() {
        assertEquals(emptyList<String>(), parseAuthors("not a json"))
        assertEquals(emptyList<String>(), parseAuthors(""))
    }

    @Test
    fun `unknown format string maps to UNKNOWN`() {
        val entity = book.toEntity().copy(format = "MOBI")
        assertEquals(BookFormat.UNKNOWN, entity.toDomain().format)
    }
}