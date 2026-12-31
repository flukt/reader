package dev.reader.bookio.fb2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Детект кодировки FB2 (байтовые фикстуры вместо файлов — decode принимает ByteArray).
 * Сценарии — реальные файлы из каталогов: flibusta отдаёт UTF-8 с декларацией,
 * libgen/старые сборники — windows-1251; встречается и мислейбл (декларация не
 * соответствует байтам).
 */
class Fb2XmlReaderTest {

    private fun fb2Xml(encoding: String?, title: String = "Капитанская дочка"): String {
        val decl = encoding?.let { """<?xml version="1.0" encoding="$it"?>""" }.orEmpty()
        return "$decl<Fiction><description><book-title>$title</book-title></description></Fiction>"
    }

    private fun bytesOf(xml: String, charsetName: String): ByteArray =
        xml.toByteArray(java.nio.charset.Charset.forName(charsetName))

    @Test
    fun `windows-1251 with declaration decodes correctly`() {
        val xml = fb2Xml("windows-1251")
        assertEquals(xml, Fb2XmlReader.decode(bytesOf(xml, "windows-1251")))
    }

    @Test
    fun `utf-8 with declaration decodes correctly`() {
        val xml = fb2Xml("utf-8")
        assertEquals(xml, Fb2XmlReader.decode(bytesOf(xml, "UTF-8")))
    }

    @Test
    fun `koi8-r with declaration decodes correctly`() {
        val xml = fb2Xml("koi8-r")
        assertEquals(xml, Fb2XmlReader.decode(bytesOf(xml, "koi8-r")))
    }

    @Test
    fun `no declaration defaults to utf-8`() {
        val xml = fb2Xml(null)
        assertEquals(xml, Fb2XmlReader.decode(xml.toByteArray()))
    }

    @Test
    fun `no declaration with windows-1251 bytes falls back to windows-1251`() {
        // Без декларации дефолт UTF-8; строгий декод падает на кириллице win-1251,
        // срабатывает fallback.
        val xml = fb2Xml(null)
        assertEquals(xml, Fb2XmlReader.decode(bytesOf(xml, "windows-1251")))
    }

    @Test
    fun `mislabeled file declaring utf-8 but containing windows-1251 bytes`() {
        // Типичный мислейбл русских книг: декларация врёт. Строгий UTF-8 падает,
        // fallback на windows-1251 спасает текст.
        val xml = fb2Xml("utf-8")
        assertEquals(xml, Fb2XmlReader.decode(bytesOf(xml, "windows-1251")))
    }

    @Test
    fun `utf-8 BOM is stripped`() {
        val xml = fb2Xml(null)
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + xml.toByteArray()
        assertEquals(xml, Fb2XmlReader.decode(bytes))
    }

    @Test
    fun `utf-16le BOM is honoured`() {
        val xml = fb2Xml(null)
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + xml.toByteArray(Charsets.UTF_16LE)
        assertEquals(xml, Fb2XmlReader.decode(bytes))
    }

    @Test
    fun `unknown charset name in declaration falls back gracefully`() {
        // Декларация с неизвестной кодировкой — не краш, текст читается через fallback.
        val xml = fb2Xml("x-custom-charset")
        assertEquals(xml, Fb2XmlReader.decode(bytesOf(xml, "windows-1251")))
    }

    @Test
    fun `corrupted byte does not crash and keeps surrounding text`() {
        // 0x98 не определён в windows-1251: декод не должен падать, текст вокруг цел.
        // Битый байт — после декларации (декларация чистая: детект кодировки работает).
        val xml =
            """<?xml version="1.0" encoding="windows-1251"?><Fiction>""" +
                "<description><book-title>Заголовок</book-title></description>" +
                "<body><section><p>Первый</p><p>Второй</p></section></body></Fiction>"
        val bytes = xml.toByteArray(java.nio.charset.Charset.forName("windows-1251"))
        // Декларация — чистый ASCII: символьный индекс совпадает с байтовым.
        val pos = xml.indexOf("<Fiction>") + 3
        val corrupted = bytes.copyOfRange(0, pos) + byteArrayOf(0x98.toByte()) + bytes.copyOfRange(pos, bytes.size)
        val text = Fb2XmlReader.decode(corrupted)
        assertTrue("заголовок должен сохраниться: $text", text.contains("Заголовок"))
        assertTrue("текст вокруг битого байта должен сохраниться: $text", text.contains("Второй"))
    }

    @Test
    fun `empty input does not crash`() {
        assertEquals("", Fb2XmlReader.decode(ByteArray(0)))
    }
}
