package dev.reader.bookio.fb2

import dev.reader.bookio.api.source.BookSource
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Fb2Parser через BookSource.FilePath: чтение с диска с определением кодировки
 * (реальные файлы из каталогов — windows-1251 от libgen, UTF-8 от flibusta).
 */
class Fb2ParserTest {

    private val win1251Xml =
        """<?xml version="1.0" encoding="windows-1251"?>""" +
            "<Fiction><description>" +
            "<book-title>Жидовская кувырколлегия</book-title>" +
            "<author><last-name>Лесков</last-name></author>" +
            "</description><body><section><p>Текст рассказа.</p></section></body></Fiction>"

    private fun withTempFile(xml: String, charsetName: String, block: (File) -> Unit) {
        val file = File.createTempFile("fb2-test", ".fb2")
        try {
            file.writeBytes(xml.toByteArray(java.nio.charset.Charset.forName(charsetName)))
            block(file)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `parses windows-1251 file from disk`() {
        withTempFile(win1251Xml, "windows-1251") { file ->
            val doc = Fb2Parser().parse(BookSource.FilePath(file.absolutePath))
            assertEquals("Жидовская кувырколлегия", doc.title)
            assertEquals(listOf("Лесков"), doc.authors)
        }
    }

    @Test
    fun `parses metadata of windows-1251 file`() {
        withTempFile(win1251Xml, "windows-1251") { file ->
            val doc = Fb2Parser().parseMetadata(BookSource.FilePath(file.absolutePath))
            assertEquals("Жидовская кувырколлегия", doc.title)
            assertEquals(listOf("Лесков"), doc.authors)
        }
    }

    @Test
    fun `parses utf-8 file from disk`() {
        val xml = win1251Xml.replace("windows-1251", "utf-8")
        withTempFile(xml, "UTF-8") { file ->
            val doc = Fb2Parser().parse(BookSource.FilePath(file.absolutePath))
            assertEquals("Жидовская кувырколлегия", doc.title)
        }
    }
}
