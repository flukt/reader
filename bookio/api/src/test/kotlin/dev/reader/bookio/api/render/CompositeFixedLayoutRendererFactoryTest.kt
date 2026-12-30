package dev.reader.bookio.api.render

import dev.reader.bookio.api.source.BookSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeFixedLayoutRendererFactoryTest {

    /** Фейк-рендерер: pageCount фиксирован, renderPage не вызывается в тестах. */
    private class FakeRenderer : FixedLayoutRenderer {
        override val pageCount: Int = 7
        override fun renderPage(index: Int, widthPx: Int, heightPx: Int) =
            throw UnsupportedOperationException("bitmap недоступен в unit-тестах")
        override fun close() = Unit
    }

    private class FakeFactory(private val extensions: Set<String>) : FixedLayoutRendererFactory {
        var openedSource: BookSource? = null
        val renderer = FakeRenderer()

        override fun supportsExtension(extension: String) = extension.lowercase() in extensions

        override fun open(source: BookSource, extension: String): FixedLayoutRenderer {
            openedSource = source
            return renderer
        }
    }

    private val pdfFactory = FakeFactory(setOf("pdf"))
    private val djvuFactory = FakeFactory(setOf("djvu", "djv"))
    private val composite = CompositeFixedLayoutRendererFactory(listOf(pdfFactory, djvuFactory))

    @Test
    fun `supports extension of any registered factory`() {
        assertTrue(composite.supportsExtension("pdf"))
        assertTrue(composite.supportsExtension("DJVU")) // регистр не важен
        assertTrue(composite.supportsExtension("djv"))
        assertFalse(composite.supportsExtension("epub"))
        assertFalse(composite.supportsExtension(""))
    }

    @Test
    fun `open dispatches to factory by extension`() {
        val source = BookSource.FilePath("/books/book.pdf")

        val renderer = composite.open(source, "pdf")

        assertSame(pdfFactory.renderer, renderer)
        assertEquals(source, pdfFactory.openedSource)
        assertEquals(7, renderer.pageCount)
    }

    @Test
    fun `open rejects unknown extension`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            composite.open(BookSource.FilePath("/books/book.epub"), "epub")
        }
        assertTrue(error.message!!.contains("epub"))
    }

    @Test
    fun `empty composite supports nothing`() {
        val empty = CompositeFixedLayoutRendererFactory(emptyList())
        assertFalse(empty.supportsExtension("pdf"))
        assertThrows(IllegalArgumentException::class.java) {
            empty.open(BookSource.FilePath("/x.pdf"), "pdf")
        }
    }
}
