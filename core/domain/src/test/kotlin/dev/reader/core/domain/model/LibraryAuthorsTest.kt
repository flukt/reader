package dev.reader.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** Группировка книг по авторам для списка «Авторы» в библиотеке. */
class LibraryAuthorsTest {

    private fun book(id: String, vararg authors: String) = Book(
        id = id,
        title = "Книга $id",
        authors = authors.toList(),
        format = BookFormat.EPUB,
        location = "/tmp/$id.epub",
        addedAtEpochMs = 0,
    )

    @Test
    fun `groups books by author with counts`() {
        val books = listOf(
            book("1", "Толстой"),
            book("2", "Толстой"),
            book("3", "Пушкин"),
        )

        // По алфавиту: Пушкин (1), Толстой (2).
        assertEquals(
            listOf(AuthorEntry("Пушкин", 1), AuthorEntry("Толстой", 2)),
            books.authorGroups(),
        )
    }

    @Test
    fun `multi-author book appears under each author`() {
        val books = listOf(book("1", "Лесков", "Достоевский"))

        assertEquals(
            listOf(AuthorEntry("Достоевский", 1), AuthorEntry("Лесков", 1)),
            books.authorGroups(),
        )
    }

    @Test
    fun `books without authors are not listed`() {
        val books = listOf(book("1"), book("2", "Толстой"))

        assertEquals(listOf(AuthorEntry("Толстой", 1)), books.authorGroups())
    }
}