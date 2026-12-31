package dev.reader.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CatalogAuthorTest {

    @Test
    fun `bookCount defaults to zero`() {
        val author = CatalogAuthor("flibusta", "345792", "Михаил Булгаков")
        assertEquals(0, author.bookCount)
        assertEquals("flibusta", author.sourceId)
        assertEquals("345792", author.externalId)
        assertEquals("Михаил Булгаков", author.name)
    }

    @Test
    fun `data class semantics — equality, copy, destructuring`() {
        val a = CatalogAuthor("flibusta", "345792", "Михаил Булгаков", 12)
        val same = CatalogAuthor("flibusta", "345792", "Михаил Булгаков", 12)
        assertEquals(a, same)
        assertEquals(a.hashCode(), same.hashCode())

        val copied = a.copy(bookCount = 13)
        assertEquals(13, copied.bookCount)
        assertNotEquals(a, copied)

        // Деструктурирование (componentN) используется парсером Go-слоя через bind.
        val (sourceId, externalId, name, bookCount) = a
        assertEquals("flibusta", sourceId)
        assertEquals("345792", externalId)
        assertEquals("Михаил Булгаков", name)
        assertEquals(12, bookCount)
    }
}
