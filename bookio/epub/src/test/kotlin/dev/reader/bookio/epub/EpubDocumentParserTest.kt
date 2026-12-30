package dev.reader.bookio.epub

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.TextAlign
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
            <item id="css1" href="style.css" media-type="text/css"/>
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
            <style>p.center { text-align: center; font-size: 1.5em }</style>
            <h1>Глава первая</h1>
            <p>Текст со <a epub:type="noteref" href="#fn1">[1]</a> сноской.</p>
            <aside epub:type="footnote" id="fn1"><p>Текст сноски.</p></aside>
            <p>Обычный <strong>жирный</strong> текст.</p>
            <img src="images/cover.png" alt="Обложка"/>
            <table>
              <tr><th>Автор</th><th>Год</th></tr>
              <tr><td>Толстой</td><td>1869</td></tr>
            </table>
            <p class="center">Выровненный по центру.</p>
            <p style="text-align:right">Правый абзац.</p>
            <p><span class="accent">Акцентный</span> текст.</p>
          </body>
        </html>
    """.trimIndent()

    private val linkedCss = "span.accent { font-weight: bold }"

    /** Минимальный PNG-заголовок с размерами (парсер читает только заголовок). */
    private fun pngFixture(width: Int, height: Int): ByteArray {
        fun be32(value: Int) = byteArrayOf(
            (value shr 24).toByte(), (value shr 16).toByte(), (value shr 8).toByte(), value.toByte(),
        )
        val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        return signature + be32(13) + "IHDR".toByteArray() + be32(width) + be32(height) + ByteArray(4)
    }

    private val archive = object : EpubArchive {
        private val textEntries = mapOf(
            "META-INF/container.xml" to containerXml,
            "OEBPS/content.opf" to contentOpf,
            "OEBPS/chapter1.xhtml" to chapter1,
            "OEBPS/style.css" to linkedCss,
        )
        private val binaryEntries = mapOf(
            "OEBPS/images/cover.png" to pngFixture(600, 800),
        )

        override fun readText(path: String): String? = textEntries[path]
        override fun readBytes(path: String): ByteArray? = binaryEntries[path]
    }

    private val document = EpubDocumentParser(archive).parse()

    @Test
    fun `parses title from opf metadata`() {
        assertEquals("Тестовая книга", document.title)
    }

    // ---------- метаданные (этап 6) ----------

    @Test
    fun `full parse fills authors from all dc creators`() {
        val opf = contentOpf.replace(
            "<dc:creator>Автор Т.</dc:creator>",
            "<dc:creator>Первый Автор</dc:creator>\n<dc:creator>  </dc:creator>\n<dc:creator>Второй Автор</dc:creator>",
        )
        val doc = parseWithOpf(opf)
        assertEquals(listOf("Первый Автор", "Второй Автор"), doc.authors) // пустой creator отброшен
    }

    @Test
    fun `parseMetadata extracts title and authors without reading chapters`() {
        val opf = contentOpf.replace(
            "<dc:creator>Автор Т.</dc:creator>",
            "<dc:creator>Иванов И.</dc:creator>\n<dc:creator>Петров П.</dc:creator>",
        )
        // Чтение любой главы — ошибка: parseMetadata не должен до них доходить.
        val archive = object : EpubArchive {
            override fun readText(path: String): String? = when (path) {
                "META-INF/container.xml" -> containerXml
                "OEBPS/content.opf" -> opf
                else -> error("глава не должна читаться при извлечении метаданных: $path")
            }

            override fun readBytes(path: String): ByteArray? = null
        }
        val doc = EpubDocumentParser(archive).parseMetadata()
        assertEquals("Тестовая книга", doc.title)
        assertEquals(listOf("Иванов И.", "Петров П."), doc.authors)
        assertEquals(emptyList<Chapter>(), doc.chapters)
    }

    @Test(expected = IllegalStateException::class)
    fun `parseMetadata fails on archive without container`() {
        val empty = object : EpubArchive {
            override fun readText(path: String): String? = null
            override fun readBytes(path: String): ByteArray? = null
        }
        EpubDocumentParser(empty).parseMetadata()
    }

    /** Парсит EPUB с заданным OPF (глава — минимальная). */
    private fun parseWithOpf(opf: String): BookDocument {
        val archive = object : EpubArchive {
            private val entries = mapOf(
                "META-INF/container.xml" to containerXml,
                "OEBPS/content.opf" to opf,
                "OEBPS/chapter1.xhtml" to "<html><body><p>Текст.</p></body></html>",
            )

            override fun readText(path: String): String? = entries[path]
            override fun readBytes(path: String): ByteArray? = null
        }
        return EpubDocumentParser(archive).parse()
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
            override fun readBytes(path: String): ByteArray? = null
        }
        EpubDocumentParser(empty).parse()
    }

    @Test
    fun `chapter without footnotes has empty footnote map contribution`() {
        assertNull(document.footnotes["nonexistent"])
    }

    // ---------- изображения ----------

    @Test
    fun `image block carries bytes and dimensions`() {
        val image = document.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertEquals("OEBPS/images/cover.png", image.resourceRef)
        assertEquals("Обложка", image.altText)
        assertNotNull(image.bytes)
        assertEquals(600, image.widthPx)
        assertEquals(800, image.heightPx)
    }

    @Test
    fun `missing image resource yields null bytes`() {
        val doc = parseChapterOnly("""<html><body><img src="images/absent.png" alt="x"/></body></html>""")
        val image = doc.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertNull(image.bytes)
        assertNull(image.widthPx)
    }

    // ---------- таблицы ----------

    @Test
    fun `table parsed into rows with header flags`() {
        val table = document.chapters[0].blocks.filterIsInstance<Block.Table>().single()
        assertEquals(2, table.rows.size)

        val headerRow = table.rows[0]
        assertEquals(listOf("Автор", "Год"), headerRow.cells.map { it.spans.joinToString("") { s -> s.text } })
        assertEquals(listOf(true, true), headerRow.cells.map { it.isHeader })

        val dataRow = table.rows[1]
        assertEquals(listOf("Толстой", "1869"), dataRow.cells.map { it.spans.joinToString("") { s -> s.text } })
        assertEquals(listOf(false, false), dataRow.cells.map { it.isHeader })
    }

    @Test
    fun `table inside thead tbody is flattened`() {
        val chapter = """
            <html><body>
              <table>
                <thead><tr><th>H</th></tr></thead>
                <tbody><tr><td>D</td></tr></tbody>
              </table>
            </body></html>
        """.trimIndent()
        val doc = parseChapterOnly(chapter)
        val table = doc.chapters[0].blocks.filterIsInstance<Block.Table>().single()
        assertEquals(2, table.rows.size)
        assertEquals(true, table.rows[0].cells.single().isHeader)
    }

    // ---------- CSS-сабсет ----------

    @Test
    fun `style block rule applies align and font scale`() {
        val paragraph = document.chapters[0].blocks
            .filterIsInstance<Block.Text>()
            .first { it.spans.joinToString("") { s -> s.text } == "Выровненный по центру." }
        assertEquals(TextAlign.CENTER, paragraph.align)
        assertEquals(1.5f, paragraph.fontScale!!)
    }

    @Test
    fun `inline style attribute applies align`() {
        val paragraph = document.chapters[0].blocks
            .filterIsInstance<Block.Text>()
            .first { it.spans.joinToString("") { s -> s.text } == "Правый абзац." }
        assertEquals(TextAlign.RIGHT, paragraph.align)
        assertNull(paragraph.fontScale)
    }

    @Test
    fun `linked stylesheet class rule makes span bold`() {
        val paragraph = document.chapters[0].blocks
            .filterIsInstance<Block.Text>()
            .first { it.spans.any { s -> s.text == "Акцентный" } }
        assertEquals(true, paragraph.spans.first { it.text == "Акцентный" }.bold)
    }

    @Test
    fun `px font size converts to scale relative to 16px base`() {
        val chapter = """
            <html><body>
              <style>p.big { font-size: 32px }</style>
              <p class="big">Крупно.</p>
              <p style="font-size:2em">Двойной.</p>
              <p style="font-size:150%">Полтора.</p>
            </body></html>
        """.trimIndent()
        val doc = parseChapterOnly(chapter)
        val scales = doc.chapters[0].blocks.filterIsInstance<Block.Text>().map { it.fontScale }
        assertEquals(listOf(2f, 2f, 1.5f), scales)
    }

    @Test
    fun `style element text does not leak into blocks`() {
        val allText = document.chapters[0].blocks
            .filterIsInstance<Block.Text>()
            .flatMap { block -> block.spans.map { it.text } }
            .joinToString(" ")
        assertEquals(false, allText.contains("text-align"))
    }

    /** Парсит главу с минимальным OPF без манифеста картинок/CSS. */
    private fun parseChapterOnly(chapterHtml: String): BookDocument {
        val opf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata><dc:title xmlns:dc="http://purl.org/dc/elements/1.1/">t</dc:title></metadata>
              <manifest><item id="ch1" href="chapter1.xhtml" media-type="application/xhtml+xml"/></manifest>
              <spine><itemref idref="ch1"/></spine>
            </package>
        """.trimIndent()
        val archive = object : EpubArchive {
            private val entries = mapOf(
                "META-INF/container.xml" to containerXml,
                "OEBPS/content.opf" to opf,
                "OEBPS/chapter1.xhtml" to chapterHtml,
            )

            override fun readText(path: String): String? = entries[path]
            override fun readBytes(path: String): ByteArray? = null
        }
        return EpubDocumentParser(archive).parse()
    }
}
