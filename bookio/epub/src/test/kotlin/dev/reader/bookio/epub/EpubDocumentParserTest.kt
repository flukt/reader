package dev.reader.bookio.epub

import dev.reader.bookio.api.model.Block
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EpubDocumentParserTest {

    private val containerXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
    """.trimIndent()

    private val contentOpf = """
        <?xml version="1.0" encoding="UTF-8"?>
        <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
          <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
            <dc:title>Тестовая книга</dc:title>
            <dc:creator>Автор Т.</dc:creator>
          </metadata>
          <manifest>
            <item id="ch1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
            <item id="img1" href="images/cover.png" media-type="image/png"/>
          </manifest>
          <spine>
            <itemref idref="ch1"/>
          </spine>
        </package>
    """.trimIndent()

    private val chapter1 = """
        <?xml version="1.0" encoding="UTF-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
          <body>
            <h1>Глава первая</h1>
            <p>Текст со <a epub:type="noteref" href="#fn1">[1]</a> сноской.</p>
            <aside epub:type="footnote" id="fn1"><p>Текст сноски.</p></aside>
            <p>Обычный <strong>жирный</strong> текст.</p>
          </body>
        </html>
    """.trimIndent()

    private val archive = object : EpubArchive {
        private val entries = mapOf(
            "META-INF/container.xml" to containerXml,
            "OEBPS/content.opf" to contentOpf,
            "OEBPS/chapter1.xhtml" to chapter1,
        )

        override fun readText(path: String): String? = entries[path]
    }

    private val document = EpubDocumentParser(archive).parse()

    @Test
    fun `parses title from opf metadata`() {
        assertEquals("Тестовая книга", document.title)
    }

    @Test
    fun `parses spine chapter with heading`() {
        assertEquals(1, document.chapters.size)
        val chapter = document.chapters[0]
        assertEquals("Глава первая", chapter.title)
        val heading = chapter.blocks.filterIsInstance<Block.Heading>().single()
        assertEquals(1, heading.level)
    }

    @Test
    fun `noteref link becomes span with footnoteId`() {
        val paragraph = document.chapters[0].blocks
            .filterIsInstance<Block.Text>()
            .first { it.spans.any { span -> span.footnoteId != null } }
        val span = paragraph.spans.first { it.footnoteId != null }
        assertEquals("[1]", span.text)
        assertEquals("fn1", span.footnoteId)
    }

    @Test
    fun `inline footnote aside collected into footnotes map`() {
        val footnote = document.footnotes["fn1"]
        assertNotNull(footnote)
        val text = footnote!!.blocks.filterIsInstance<Block.Text>().first().spans.joinToString("") { it.text }
        assertEquals("Текст сноски.", text)
    }

    @Test
    fun `inline aside footnote not duplicated in chapter flow`() {
        // В потоке главы не должно быть отдельного блока с текстом сноски.
        val allText = document.chapters[0].blocks
            .filterIsInstance<Block.Text>()
            .flatMap { block -> block.spans.map { it.text } }
            .joinToString(" ")
        assertEquals(false, allText.contains("Текст сноски."))
    }

    @Test
    fun `bold spans preserved`() {
        val paragraph = document.chapters[0].blocks
            .filterIsInstance<Block.Text>()
            .first { it.spans.any { span -> span.bold } }
        assertEquals("жирный", paragraph.spans.first { it.bold }.text)
    }

    @Test
    fun `resolveHref normalizes paths`() {
        assertEquals("OEBPS/chapter1.xhtml", EpubDocumentParser.resolveHref("OEBPS", "chapter1.xhtml"))
        assertEquals("OEBPS/images/cover.png", EpubDocumentParser.resolveHref("OEBPS", "../OEBPS/images/cover.png"))
        assertEquals("images/a.png", EpubDocumentParser.resolveHref("", "images/a.png"))
        assertEquals("abs/path.png", EpubDocumentParser.resolveHref("OEBPS", "/abs/path.png"))
    }

    @Test(expected = IllegalStateException::class)
    fun `fails on archive without container`() {
        val empty = object : EpubArchive {
            override fun readText(path: String): String? = null
        }
        EpubDocumentParser(empty).parse()
    }

    @Test
    fun `chapter without footnotes has empty footnote map contribution`() {
        assertNull(document.footnotes["nonexistent"])
    }
}