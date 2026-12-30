package dev.reader.bookio.fb2

import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.Span
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

/**
 * Разбор FB2-XML в [BookDocument].
 *
 * Сноски: элементы <footnote> собираются отдельно; ссылки <a class="footnote" href="#id">
 * (или href="!ref@id") превращаются в span'ы с [Span.footnoteId] — рендер покажет
 * всплывающую подсказку по тапу, а не переход в конец книги.
 */
internal object Fb2DocumentParser {

    fun parse(xml: String): BookDocument {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())

        val title = doc.getElementsByTag("book-title").firstOrNull()?.text()?.trim()
            ?: doc.getElementsByTag("section-title").firstOrNull()?.text()?.trim().orEmpty()

        // Первый проход: все сноски документа (могут лежать внутри секций).
        val footnotes = mutableMapOf<String, Footnote>()
        doc.getElementsByTag("footnote").forEachIndexed { index, fn ->
            val id = fn.attr("id").ifBlank { "fn-$index" }
            footnotes[id] = Footnote(id = id, blocks = blocksFrom(fn))
        }

        val chapters = doc.select("body > section").mapIndexed { index, sec ->
            Chapter(
                id = "ch-$index",
                title = sec.getElementsByTag("title").firstOrNull()?.text()?.trim()?.ifBlank { null },
                blocks = blocksFrom(sec),
            )
        }.ifEmpty {
            val body = doc.getElementsByTag("body").firstOrNull()
            if (body != null) listOf(Chapter(id = "ch-0", title = null, blocks = blocksFrom(body)))
            else emptyList()
        }

        return BookDocument(title = title, chapters = chapters, footnotes = footnotes)
    }

    private fun blocksFrom(element: Element): List<Block> {
        val blocks = mutableListOf<Block>()
        for (child in element.children()) {
            when (child.tagName()) {
                "p" -> blocks += parseParagraph(child)
                "epigraph", "cite" -> {
                    val text = child.text().trim()
                    if (text.isNotEmpty()) {
                        blocks += Block.Text(listOf(Span(text, italic = true)))
                    }
                }
                "image" -> {
                    val href = child.attr("l:href").ifBlank { child.attr("href") }
                    if (href.isNotBlank()) {
                        blocks += Block.Image(resourceRef = href, altText = child.attr("alt").ifBlank { null })
                    }
                }
                "section" -> blocks += blocksFrom(child) // вложенные секции — разворачиваем
                // "footnote", "empty-line", "table" и прочее пропускаем:
                // сноски собраны отдельно, пустые строки не несут контента,
                // таблицы — TODO этапа реализации.
            }
        }
        return blocks
    }

    private fun parseParagraph(p: Element): Block {
        val spans = mutableListOf<Span>()
        walkInline(p, bold = false, italic = false, spans = spans)
        return Block.Text(spans)
    }

    private fun walkInline(node: Node, bold: Boolean, italic: Boolean, spans: MutableList<Span>) {
        for (child in node.childNodes()) {
            when {
                child is TextNode -> {
                    if (child.text().isNotEmpty()) {
                        spans += Span(text = child.text(), bold = bold, italic = italic)
                    }
                }
                child is Element -> when (child.tagName()) {
                    "a" -> {
                        val footnoteId = resolveFootnoteId(child)
                        if (footnoteId != null) {
                            // Ссылка на сноску: весь текст ссылки — один span с footnoteId.
                            spans += Span(
                                text = child.text(),
                                bold = bold,
                                italic = italic,
                                footnoteId = footnoteId,
                            )
                        } else {
                            walkInline(child, bold, italic, spans) // обычная ссылка — просто текст
                        }
                    }
                    "strong", "b" -> walkInline(child, bold = true, italic = italic, spans = spans)
                    "em", "i" -> walkInline(child, bold = bold, italic = true, spans = spans)
                    else -> walkInline(child, bold, italic, spans)
                }
            }
        }
    }

    /** Извлекает id сноски из href ссылки: "#fn1", "!ref@fn1" или просто "fn1". */
    private fun resolveFootnoteId(link: Element): String? {
        val isFootnoteRef = link.hasClass("footnote") ||
            link.attr("class").contains("footnote") ||
            link.attr("epub:type") == "noteref"
        if (!isFootnoteRef) return null

        var id = link.attr("href").trim()
        if (id.isEmpty()) return null
        id = id.removePrefix("#").removePrefix("!ref@")
        return id.ifBlank { null }
    }
}