package dev.reader.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySortingTest {

    private fun book(
        id: String,
        title: String,
        author: String,
        addedAt: Long = 0L,
        lastRead: Long? = null,
    ) = Book(
        id = id,
        title = title,
        authors = listOf(author),
        format = BookFormat.EPUB,
        location = "/tmp/$id.epub",
        addedAtEpochMs = addedAt,
        lastOpenedAtEpochMs = lastRead,
    )

    private val books = listOf(
        book("1", "Война и мир", "Толстой", addedAt = 300, lastRead = 100),
        book("2", "Капитанская дочка", "Пушкин", addedAt = 100, lastRead = 300),
        book("3", "Гарри Поттер", "Роулинг", addedAt = 200, lastRead = null),
    )

    @Test
    fun `empty search returns all books`() {
        assertEquals(books, books.filteredBy(""))
        assertEquals(books, books.filteredBy("   "))
    }

    @Test
    fun `search matches title case-insensitively`() {
        val result = books.filteredBy("гарри")
        assertEquals(listOf("3"), result.map { it.id })
    }

    @Test
    fun `search matches author`() {
        val result = books.filteredBy("толстой")
        assertEquals(listOf("1"), result.map { it.id })
    }

    @Test
    fun `search with no matches returns empty`() {
        assertTrue(books.filteredBy("zzz").isEmpty())
    }

    @Test
    fun `sort by author ascending`() {
        val ids = books.sortedBy(SortOrder.AUTHOR_ASC).map { it.id }
        assertEquals(listOf("2", "3", "1"), ids) // Пушкин, Роулинг, Толстой — по алфавиту
    }

    @Test
    fun `sort by author descending`() {
        val ids = books.sortedBy(SortOrder.AUTHOR_DESC).map { it.id }
        assertEquals(listOf("1", "3", "2"), ids) // Толстой, Роулинг, Пушкин
    }

    @Test
    fun `sort by title ascending`() {
        val ids = books.sortedBy(SortOrder.TITLE_ASC).map { it.id }
        assertEquals(listOf("1", "3", "2"), ids) // Война, Гарри, Капитанская
    }

    @Test
    fun `sort by added descending`() {
        val ids = books.sortedBy(SortOrder.ADDED_DESC).map { it.id }
        assertEquals(listOf("1", "3", "2"), ids)
    }

    @Test
    fun `sort by last read descending puts never-read books last`() {
        val ids = books.sortedBy(SortOrder.LAST_READ_DESC).map { it.id }
        assertEquals(listOf("2", "1", "3"), ids)
    }

    @Test
    fun `apply combines filter and sort`() {
        // Фильтр по «у» находит Пушкина и Роулинг (в заголовках «у» нет),
        // затем сортировка по автору: Пушкин < Роулинг.
        val result = books.apply(LibraryQuery(search = "у", sort = SortOrder.AUTHOR_ASC))
        assertEquals(listOf("2", "3"), result.map { it.id })
    }
}