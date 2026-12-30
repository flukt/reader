package dev.reader.bookio.fb2

import dev.reader.bookio.api.model.Block
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Fb2DocumentParserTest {

    private val fixture = """
        <?xml version="1.0" encoding="utf-8"?>
        <Fiction>
          <description>
            <book-title>Капитанская дочка</book-title>
          </description>
          <body>
            <section>
              <title><p>Глава I</p></title>
              <p>Я был <strong>юношей</strong>, и матушка...<a class="footnote" href="#fn1">[1]</a></p>
              <footnote id="fn1"><p>Примечание автора.</p></footnote>
              <p>Обыкновенное <em>издание</em>.</p>
              <image l:href="#img1" alt="Обложка"/>
            </section>
            <section>
              <title><p>Глава II</p></title>
              <p>Без сносок и с <a href="#somewhere">обычной ссылкой</a>.</p>
            </section>
          </body>
        </Fiction>
    """.trimIndent()

    private val document = Fb2DocumentParser.parse(fixture)

    @Test
    fun `parses title`() {
        assertEquals("Капитанская дочка", document.title)
    }

    // ---------- метаданные: авторы (этап 6) ----------

    @Test
    fun `author name fields joined in document order`() {
        val doc = Fb2DocumentParser.parse(
            """
            <Fiction>
              <description>
                <book-title>Книга</book-title>
                <author>
                  <first-name>Иван</first-name>
                  <middle-name>Сергеевич</middle-name>
                  <last-name>Пушкин</last-name>
                  <nickname>Дурак</nickname>
                </author>
              </description>
              <body><section><p>Текст.</p></section></body>
            </Fiction>
            """.trimIndent(),
        )
        assertEquals(listOf("Иван Сергеевич Пушкин Дурак"), doc.authors)
    }

    @Test
    fun `partial author fields and multiple authors`() {
        val doc = Fb2DocumentParser.parse(
            """
            <Fiction>
              <description>
                <book-title>Книга</book-title>
                <author><last-name>Толстой</last-name></author>
                <author><first-name>Лев</first-name><middle-name>  </middle-name><last-name>Толстой</last-name></author>
              </description>
              <body><section><p>Текст.</p></section></body>
            </Fiction>
            """.trimIndent(),
        )
        assertEquals(listOf("Толстой", "Лев Толстой"), doc.authors) // пустое поле пропущено
    }

    @Test
    fun `author without name tags falls back to direct text`() {
        val doc = Fb2DocumentParser.parse(
            """
            <Fiction>
              <description><book-title>Книга</book-title><author>Нестандартный Автор</author></description>
              <body><section><p>Текст.</p></section></body>
            </Fiction>
            """.trimIndent(),
        )
        assertEquals(listOf("Нестандартный Автор"), doc.authors)
    }

    @Test
    fun `parseMetadata returns only metadata without body`() {
        // Тело с секциями и сносками: parseMetadata не должен их разбирать.
        val doc = Fb2DocumentParser.parseMetadata(
            """
            <Fiction>
              <description>
                <book-title>Капитанская дочка</book-title>
                <author><first-name>А.</first-name><last-name>Б.</last-name></author>
              </description>
              <body>
                <section><title><p>Глава</p></title><p>Текст</p></section>
                <footnote id="fn1"><p>Сноска</p></footnote>
              </body>
            </Fiction>
            """.trimIndent(),
        )
        assertEquals("Капитанская дочка", doc.title)
        assertEquals(listOf("А. Б."), doc.authors)
        assertEquals(0, doc.chapters.size)
        assertEquals(0, doc.footnotes.size)
    }

    @Test
    fun `parseMetadata falls back to section title`() {
        val doc = Fb2DocumentParser.parseMetadata(
            """<Fiction><description><section-title>Жанр</section-title></description></Fiction>"""
        )
        assertEquals("Жанр", doc.title)
    }

    @Test
    fun `parses chapters with titles`() {
        assertEquals(2, document.chapters.size)
        assertEquals("Глава I", document.chapters[0].title)
        assertEquals("Глава II", document.chapters[1].title)
    }

    @Test
    fun `paragraph keeps bold and italic spans`() {
        val firstParagraph = document.chapters[0].blocks.filterIsInstance<Block.Text>().first()
        val texts = firstParagraph.spans.map { it.text }
        assertEquals(listOf("Я был ", "юношей", ", и матушка...", "[1]"), texts)

        val boldSpan = firstParagraph.spans.first { it.bold }
        assertEquals("юношей", boldSpan.text)

        val secondParagraph = document.chapters[0].blocks.filterIsInstance<Block.Text>().elementAt(1)
        // «Обыкновенное издание.»: курсив — только слово «издание», не точка после </em>.
        val italicSpan = secondParagraph.spans.first { it.italic }
        assertEquals("издание", italicSpan.text)
    }

    @Test
    fun `footnote reference becomes span with footnoteId`() {
        val firstParagraph = document.chapters[0].blocks.filterIsInstance<Block.Text>().first()
        val footnoteSpan = firstParagraph.spans.firstOrNull { it.footnoteId != null }
        assertNotNull("ожидался span со ссылкой на сноску", footnoteSpan)
        assertEquals("[1]", footnoteSpan!!.text)
        assertEquals("fn1", footnoteSpan.footnoteId)
    }

    @Test
    fun `footnote content collected separately`() {
        val footnote = document.footnotes["fn1"]
        assertNotNull(footnote)
        val text = footnote!!.blocks.filterIsInstance<Block.Text>().first().spans.joinToString("") { it.text }
        assertEquals("Примечание автора.", text)
    }

    @Test
    fun `image block extracted`() {
        val image = document.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertEquals("#img1", image.resourceRef)
        assertEquals("Обложка", image.altText)
    }

    @Test
    fun `regular link stays plain text without footnoteId`() {
        val paragraph = document.chapters[1].blocks.filterIsInstance<Block.Text>().first()
        assertTrueAllSpansWithoutFootnote(paragraph)
        // Обычная ссылка разворачивается в текст: «Без сносок и с » + «обычной ссылкой» + «.»
        assertEquals(listOf("Без сносок и с ", "обычной ссылкой", "."), paragraph.spans.map { it.text })
    }

    private fun assertTrueAllSpansWithoutFootnote(paragraph: Block.Text) {
        paragraph.spans.forEach { assertNull(it.footnoteId) }
    }

    @Test
    fun `body without sections falls back to single chapter`() {
        val doc = Fb2DocumentParser.parse(
            """<Fiction><body><p>Просто абзац.</p></body></Fiction>"""
        )
        assertEquals(1, doc.chapters.size)
        assertNull(doc.chapters[0].title)
    }

    // ---------- изображения: binary / data-URI / внешние ----------

    /** Base64 от байтов «PNGDATA» (данные фиктивные, важен только путь декодирования). */
    private val pngBase64 = "UE5HREFUQQ=="
    private val expectedBytes = "PNGDATA".toByteArray()

    @Test
    fun `binary image bytes decoded from base64`() {
        val doc = Fb2DocumentParser.parse(
            """
            <Fiction><body><section>
              <image l:href="#img1" alt="Обложка"/>
              <binary id="img1" content-type="image/png">$pngBase64</binary>
            </section></body></Fiction>
            """.trimIndent(),
        )
        val image = doc.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertEquals("#img1", image.resourceRef)
        assertArrayEquals(expectedBytes, image.bytes)
    }

    @Test
    fun `image without matching binary yields null bytes`() {
        val doc = Fb2DocumentParser.parse(
            """<Fiction><body><section><image l:href="#absent"/></section></body></Fiction>"""
        )
        val image = doc.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertNull(image.bytes)
    }

    @Test
    fun `data uri image decoded`() {
        val doc = Fb2DocumentParser.parse(
            """<Fiction><body><section><image l:href="data:image/png;base64,$pngBase64"/></section></body></Fiction>"""
        )
        val image = doc.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertArrayEquals(expectedBytes, image.bytes)
    }

    @Test
    fun `external image read via reader callback`() {
        var requestedHref: String? = null
        val doc = Fb2DocumentParser.parse(
            """<Fiction><body><section><image l:href="images/cover.png"/></section></body></Fiction>"""
        ) { href ->
            requestedHref = href
            if (href == "images/cover.png") expectedBytes else null
        }
        assertEquals("images/cover.png", requestedHref)
        val image = doc.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertArrayEquals(expectedBytes, image.bytes)
    }

    @Test
    fun `external image missing from reader yields null bytes`() {
        val doc = Fb2DocumentParser.parse(
            """<Fiction><body><section><image l:href="images/absent.png"/></section></body></Fiction>""",
            externalImageReader = { null },
        )
        val image = doc.chapters[0].blocks.filterIsInstance<Block.Image>().single()
        assertNull(image.bytes)
    }

    // ---------- таблицы ----------

    @Test
    fun `table parsed with header flags and spans`() {
        val doc = Fb2DocumentParser.parse(
            """
            <Fiction><body><section>
              <table>
                <tr><th><p>Автор</p></th><th>Год</th></tr>
                <tr><td>Пушкин</td><td>1836</td></tr>
              </table>
            </section></body></Fiction>
            """.trimIndent(),
        )
        val table = doc.chapters[0].blocks.filterIsInstance<Block.Table>().single()
        assertEquals(2, table.rows.size)

        assertEquals(listOf(true, true), table.rows[0].cells.map { it.isHeader })
        assertEquals(listOf("Автор", "Год"), table.rows[0].cells.map { cellText(it) })
        assertEquals(listOf(false, false), table.rows[1].cells.map { it.isHeader })
        assertEquals(listOf("Пушкин", "1836"), table.rows[1].cells.map { cellText(it) })
    }

    @Test
    fun `table inside footnote is parsed too`() {
        val doc = Fb2DocumentParser.parse(
            """
            <Fiction><body>
              <p>Текст<a class="footnote" href="#fn1">[1]</a></p>
              <footnote id="fn1"><table><tr><td>Ячейка сноски</td></tr></table></footnote>
            </body></Fiction>
            """.trimIndent(),
        )
        val footnote = doc.footnotes["fn1"]!!
        val table = footnote.blocks.filterIsInstance<Block.Table>().single()
        assertEquals("Ячейка сноски", cellText(table.rows[0].cells.single()))
    }

    private fun cellText(cell: Block.Table.Cell): String =
        cell.spans.joinToString("") { it.text }
}