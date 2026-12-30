package dev.reader.bookio.api.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParserRegistryTest {

    private class FakeParser(override val supportedExtensions: Set<String>) : BookParser {
        override fun parse(source: dev.reader.bookio.api.source.BookSource) =
            throw UnsupportedOperationException()
    }

    private val registry = ParserRegistry(
        listOf(
            FakeParser(setOf("epub")),
            FakeParser(setOf("fb2")),
            FakeParser(setOf("pdf", "djvu")),
        ),
    )

    @Test
    fun `finds parser by extension`() {
        assertEquals("epub", registry.parserFor("book.epub")?.supportedExtensions?.first())
        assertEquals("fb2", registry.parserFor("BOOK.FB2")?.supportedExtensions?.first())
        assertEquals("pdf", registry.parserFor("/path/to/file.pdf")?.supportedExtensions?.first())
    }

    @Test
    fun `returns null for unsupported extension`() {
        assertNull(registry.parserFor("book.txt"))
        assertNull(registry.parserFor("noextension"))
    }
}