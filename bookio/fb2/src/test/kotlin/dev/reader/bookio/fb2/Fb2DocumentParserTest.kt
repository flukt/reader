package dev.reader.bookio.fb2

import dev.reader.bookio.api.model.Block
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
}