package dev.reader.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Экранирование ID книги в маршруте читалки: ID из каталогов содержат «/»
 * («flibusta:/b/123») — без экранирования маршрут «reader/{bookId}» не матчится
 * и navigate падает с IllegalArgumentException.
 */
class ReaderRoutesTest {

    private fun assertRoundTrip(bookId: String) {
        val route = ReaderRoutes.routeFor(bookId)
        // Маршрут — ровно два сегмента: «reader» и экранированный ID (без «/», «?», «#»).
        assertEquals(2, route.split("/").size)
        assertFalse("ID не должен содержать сырых «?» или «#»: $route", route.contains("?") || route.contains("#"))
        val arg = route.removePrefix("reader/")
        assertEquals(bookId, ReaderRoutes.bookIdFrom(arg))
    }

    @Test
    fun `flibusta book id with slashes round-trips`() {
        assertRoundTrip("flibusta:/b/65888")
        assertRoundTrip("flibusta:/get/mirror/abc123?fb2=1")
    }

    @Test
    fun `libgen hash id round-trips unchanged`() {
        val id = "libgen:4f720103040374931add49bceaafc347"
        assertRoundTrip(id)
        // ID без спецсимволов не экранируется.
        assertEquals("reader/$id", ReaderRoutes.routeFor(id))
    }

    @Test
    fun `id with percent, question and hash round-trips`() {
        assertRoundTrip("src:a?b/c#d%e")
        assertRoundTrip("src:100%/book")
    }

    @Test
    fun `id containing literal escape sequences round-trips`() {
        // Идентичность «%2F» в исходном ID не должна ломать round-trip.
        assertRoundTrip("src:x%2Fy/z")
        assertRoundTrip("src:%25")
    }

    @Test
    fun `plain uuid id round-trips`() {
        assertRoundTrip("3f2b1c4e-8a9d-4e5f-b6c7-d8e9f0a1b2c3")
    }
}
