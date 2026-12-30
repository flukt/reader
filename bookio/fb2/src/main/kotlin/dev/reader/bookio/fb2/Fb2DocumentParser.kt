package dev.reader.bookio.fb2

import dev.reader.bookio.api.image.ImageSize
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.Span
import java.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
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
 *
 * Изображения: <image l:href="#id"> — из <binary id> (base64); data:-URI декодируются;
 * внешние href читаются через externalImageReader (относительные пути от файла книги).
 * Таблицы <table> разбираются в [Block.Table]; colspan/rowspan не поддерживаются
 * (graceful degradation). Пустые строки (<empty-line>) контента не несут.
 */
internal object Fb2DocumentParser {

    /**
     * @param externalImageReader чтение внешних изображений по href (null — не поддерживается).
     */
    fun parse(xml: String, externalImageReader: ((String) -> ByteArray?)? = null): BookDocument {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())

        val title = doc.bookTitle()
        val authors = doc.authors()

        // Первый проход: все сноски и binary-изображения документа (могут лежать внутри секций).
        val footnotes = mutableMapOf<String, Footnote>()
        doc.getElementsByTag("footnote").forEachIndexed { index, fn ->
            val id = fn.attr("id").ifBlank { "fn-$index" }
            footnotes[id] = Footnote(id = id, blocks = blocksFrom(fn, emptyMap(), externalImageReader))
        }

        val binaries = mutableMapOf<String, ByteArray>()
        doc.getElementsByTag("binary").forEach { el ->
            val id = el.attr("id")
            if (id.isBlank()) return@forEach
            val content = runCatching { Base64.getDecoder().decode(el.wholeText().trim()) }.getOrNull()
            if (content != null) binaries[id] = content
        }

        val chapters = doc.select("body > section").mapIndexed { index, sec ->
            Chapter(
                id = "ch-$index",
                title = sec.getElementsByTag("title").firstOrNull()?.text()?.trim()?.ifBlank { null },
                blocks = blocksFrom(sec, binaries, externalImageReader),
            )
        }.ifEmpty {
            val body = doc.getElementsByTag("body").firstOrNull()
            if (body != null) listOf(Chapter(id = "ch-0", title = null, blocks = blocksFrom(body, binaries, externalImageReader)))
            else emptyList()
        }

        return BookDocument(title = title, authors = authors, chapters = chapters, footnotes = footnotes)
    }

    /**
     * Лёгкое извлечение метаданных: <description> → book-title/section-title + <author>.
     * Тело книги (секции, сноски, binary-изображения) не разбирается.
     */
    fun parseMetadata(xml: String): BookDocument {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        return BookDocument(
            title = doc.bookTitle(),
            authors = doc.authors(),
            chapters = emptyList(),
        )
    }

    /** Название книги: book-title, иначе section-title (FB2-жанры без <description>). */
    private fun Document.bookTitle(): String =
        getElementsByTag("book-title").firstOrNull()?.text()?.trim()
            ?: getElementsByTag("section-title").firstOrNull()?.text()?.trim().orEmpty()

    /**
     * Авторы из <author> в <description>: поля first/middle/last-name и nickname
     * склеиваются через пробел (пустые пропускаются); несколько <author> —
     * несколько записей. Если тегов нет — прямой текст <author> (нестандартный FB2).
     */
    private fun Document.authors(): List<String> =
        getElementsByTag("author").mapNotNull { author ->
            val parts = listOf("first-name", "middle-name", "last-name", "nickname")
                .mapNotNull { tag -> author.getElementsByTag(tag).firstOrNull()?.text()?.trim()?.ifBlank { null } }
            val fullName = if (parts.isEmpty()) author.text().trim() else parts.joinToString(" ")
            fullName.ifBlank { null }
        }

    private fun blocksFrom(
        element: Element,
        binaries: Map<String, ByteArray>,
        externalImageReader: ((String) -> ByteArray?)?,
    ): List<Block> {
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
                        val bytes = resolveImage(href, binaries, externalImageReader)
                        val size = ImageSize.parse(bytes)
                        blocks += Block.Image(
                            resourceRef = href,
                            altText = child.attr("alt").ifBlank { null },
                            bytes = bytes,
                            widthPx = size?.widthPx,
                            heightPx = size?.heightPx,
                        )
                    }
                }
                "table" -> parseTable(child)?.let { blocks += it }
                "section" -> blocks += blocksFrom(child, binaries, externalImageReader) // вложенные секции — разворачиваем
                // "footnote", "empty-line" и прочее пропускаем:
                // сноски собраны отдельно, пустые строки не несут контента.
            }
        }
        return blocks
    }

    /** Изображение по href: #id из <binary>, data:-URI (base64) или внешний файл через reader. */
    private fun resolveImage(
        href: String,
        binaries: Map<String, ByteArray>,
        externalImageReader: ((String) -> ByteArray?)?,
    ): ByteArray? {
        if (href.startsWith("#")) return binaries[href.removePrefix("#")]
        val base64Marker = ";base64,"
        if (href.startsWith("data:") && href.contains(base64Marker)) {
            return runCatching { Base64.getDecoder().decode(href.substringAfter(base64Marker)) }.getOrNull()
        }
        return externalImageReader?.invoke(href)
    }

    // ---------- Таблицы ----------

    private fun parseTable(table: Element): Block.Table? {
        val rows = mutableListOf<Block.Table.Row>()
        for (child in table.children()) {
            if (child.tagName() == "tr") rows += parseRow(child)
            // Вложенные таблицы игнорируем (graceful degradation).
        }
        return if (rows.isEmpty()) null else Block.Table(rows)
    }

    private fun parseRow(tr: Element): Block.Table.Row {
        val cells = mutableListOf<Block.Table.Cell>()
        for (child in tr.children()) {
            when (child.tagName()) {
                "td", "th" -> {
                    val spans = mutableListOf<Span>()
                    walkInline(child, bold = false, italic = false, spans = spans)
                    cells += Block.Table.Cell(spans, isHeader = child.tagName() == "th")
                }
            }
        }
        return Block.Table.Row(cells)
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
