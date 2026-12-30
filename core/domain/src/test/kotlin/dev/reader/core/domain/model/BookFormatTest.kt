package dev.reader.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class BookFormatTest {

    @Test
    fun `fromExtension recognizes supported formats`() {
        assertEquals(BookFormat.EPUB, BookFormat.fromExtension("epub"))
        assertEquals(BookFormat.EPUB, BookFormat.fromExtension(".EPUB"))
        assertEquals(BookFormat.FB2, BookFormat.fromExtension("fb2"))
        assertEquals(BookFormat.PDF, BookFormat.fromExtension("pdf"))
        assertEquals(BookFormat.DJVU, BookFormat.fromExtension("djvu"))
        assertEquals(BookFormat.DJVU, BookFormat.fromExtension("djv"))
    }

    @Test
    fun `fromExtension falls back to UNKNOWN`() {
        assertEquals(BookFormat.UNKNOWN, BookFormat.fromExtension("txt"))
        assertEquals(BookFormat.UNKNOWN, BookFormat.fromExtension(null))
        assertEquals(BookFormat.UNKNOWN, BookFormat.fromExtension(""))
    }
}