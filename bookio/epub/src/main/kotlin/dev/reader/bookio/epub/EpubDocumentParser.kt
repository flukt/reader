package dev.reader.bookio.epub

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
 * Разбор EPUB: container.xml → OPF (metadata/manifest/spine) → XHTML-главы.
 *
 * Сноски поддерживаются в двух распространённых паттернах:
 *  - инлайновые <aside epub:type="footnote"> и ссылки <a epub:type="noteref" href="#id">;
 *  - endnotes-разделы с элементами epub:type="endnote"/"note".
 * Кросс-файловые ссылки сносок и полноценный CSS — TODO этапа реализации.
 */
internal class EpubDocumentParser(private val archive: EpubArchive) {

    fun parse(): BookDocument {
        val containerXml = archive.readText(CONTAINER_PATH)
            ?: error("EPUB без META-INF/container.xml — файл повреждён или не является EPUB")
        val opfPath = Jsoup.parse(containerXml, "", Parser.xmlParser())
            .getElementsByTag("rootfile")
            .firstOrNull()
            ?.attr("full-path")
            ?.ifBlank { error("container.xml: rootfile без full-path") }
            ?: error("container.xml: rootfile не найден")

        val opfXml = archive.readText(opfPath) ?: error("OPF не найден: $opfPath")
        val opf = Jsoup.parse(opfXml, "", Parser.xmlParser())

        val title = opf.findDc("title")?.text()?.trim().orEmpty()
        val manifest = opf.manifestItems()
        val spineOrder = opf.spineIdrefs()

        val opfDir = opfPath.substringBeforeLast('/', "")
        val chapters = mutableListOf<Chapter>()
        val footnotes = mutableMapOf<String, Footnote>()

        spineOrder.forEachIndexed { index, idref ->
            val item = manifest[idref] ?: return@forEachIndexed
            val mediaType = item.attr("media-type").lowercase()
            val href = item.attr("href")
            val isXhtml = mediaType.contains("xhtml") || href.endsWith(".xhtml") || href.endsWith(".html") ||
                href.endsWith(".htm")
            if (!isXhtml) return@forEachIndexed

            val chapterPath = resolveHref(opfDir, href)
            val html = archive.readText(chapterPath) ?: return@forEachIndexed
            val (chapter, chapterFootnotes) = parseChapter("ch-$index", chapterPath, html)
            chapters += chapter
            footnotes.putAll(chapterFootnotes)
        }

        return BookDocument(title = title, chapters = chapters, footnotes = footnotes)
    }

    // ---------- OPF ----------

    private fun Element.findDc(tag: String): Element? = getAllElements().firstOrNull {
        it.tagName() == tag || it.tagName().endsWith(":$tag")
    }

    private fun Element.manifestItems(): Map<String, Element> =
        getAllElements()
            .filter { it.tagName() == "item" || it.tagName().endsWith(":item") }
            .mapNotNull { item -> item.attr("id").ifBlank { null }?.let { it to item } }
            .toMap()

    private fun Element.spineIdrefs(): List<String> =
        getAllElements()
            .filter { it.tagName() == "itemref" || it.tagName().endsWith(":itemref") }
            .map { it.attr("idref") }
            .filter { it.isNotBlank() }

    // ---------- Глава ----------

    private fun parseChapter(chapterId: String, chapterPath: String, html: String): Pair<Chapter, Map<String, Footnote>> {
        val doc = Jsoup.parse(html) // HTML-парсер: EPUB-главы — XHTML, но парсятся как HTML
        val body = doc.body() ?: return Chapter(chapterId, null, emptyList()) to emptyMap()

        // Сноски главы: элементы с epub:type footnote/endnote/note и непустым id.
        val footnotes = mutableMapOf<String, Footnote>()
        body.getAllElements().forEach { el ->
            val epubType = el.attr("epub:type").lowercase()
            val id = el.attr("id")
            if (id.isNotBlank() && (epubType.contains("footnote") || epubType.contains("endnote") || epubType == "note")) {
                footnotes[id] = Footnote(id = id, blocks = blocksFrom(el, chapterPath))
            }
        }

        val blocks = blocksFrom(body, chapterPath)
        val headingText = blocks.filterIsInstance<Block.Heading>().firstOrNull()?.text
        return Chapter(chapterId, headingText, blocks) to footnotes
    }

    private fun blocksFrom(root: Element, chapterPath: String): List<Block> {
        val chapterDir = chapterPath.substringBeforeLast('/', "")
        val blocks = mutableListOf<Block>()

        fun walk(el: Element) {
            for (child in el.children()) {
                when (child.tagName().lowercase()) {
                    "p" -> parseParagraph(child, chapterDir)?.let { blocks += it }
                    "h1", "h2", "h3", "h4", "h5", "h6" -> {
                        val text = child.text().trim()
                        if (text.isNotEmpty()) {
                            blocks += Block.Heading(level = child.tagName().last().digitToInt(), text = text)
                        }
                    }
                    "img" -> {
                        val src = child.attr("src")
                        if (src.isNotBlank()) {
                            blocks += Block.Image(
                                resourceRef = resolveHref(chapterDir, src),
                                altText = child.attr("alt").ifBlank { null },
                            )
                        }
                    }
                    "aside", "footer" -> {
                        // Инлайновые сноски уже собраны отдельно — в поток не включаем.
                        val epubType = child.attr("epub:type").lowercase()
                        if (!epubType.contains("footnote") && !epubType.contains("endnote")) {
                            walk(child)
                        }
                    }
                    "div", "section", "article", "header" -> walk(child)
                    else -> {
                        val text = child.text().trim()
                        if (text.isNotEmpty()) blocks += Block.Text(listOf(Span(text)))
                    }
                }
            }
        }
        walk(root)
        return blocks
    }

    private fun parseParagraph(p: Element, chapterDir: String): Block? {
        val spans = mutableListOf<Span>()
        walkInline(p, bold = false, italic = false, spans = spans)
        return if (spans.isEmpty()) null else Block.Text(spans)
    }

    private fun walkInline(node: Node, bold: Boolean, italic: Boolean, spans: MutableList<Span>) {
        for (child in node.childNodes()) {
            when {
                child is TextNode -> {
                    if (child.text().isNotEmpty()) {
                        spans += Span(text = child.text(), bold = bold, italic = italic)
                    }
                }
                child is Element -> when (child.tagName().lowercase()) {
                    "a" -> {
                        val footnoteId = resolveFootnoteId(child)
                        if (footnoteId != null) {
                            spans += Span(text = child.text(), bold = bold, italic = italic, footnoteId = footnoteId)
                        } else {
                            walkInline(child, bold, italic, spans)
                        }
                    }
                    "strong", "b" -> walkInline(child, bold = true, italic = italic, spans = spans)
                    "em", "i" -> walkInline(child, bold = bold, italic = true, spans = spans)
                    else -> walkInline(child, bold, italic, spans)
                }
            }
        }
    }

    /** Ссылка на сноску: <a epub:type="noteref" href="#fn1"> или класс footnote. */
    private fun resolveFootnoteId(link: Element): String? {
        val isFootnoteRef = link.attr("epub:type").contains("noteref") ||
            link.hasClass("footnote") ||
            link.attr("class").contains("footnote")
        if (!isFootnoteRef) return null
        val id = link.attr("href").trim().removePrefix("#")
        return id.ifBlank { null }
    }

    companion object {
        const val CONTAINER_PATH = "META-INF/container.xml"

        /** Разрешает href относительно директории (нормализация ../ — упрощённая). */
        internal fun resolveHref(baseDir: String, href: String): String {
            val clean = href.substringBefore('#').trim()
            if (clean.startsWith("/")) return clean.trimStart('/')
            val parts = mutableListOf<String>()
            val combined = if (baseDir.isBlank()) clean else "$baseDir/$clean"
            for (segment in combined.split('/')) {
                when (segment) {
                    "", "." -> Unit
                    ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                    else -> parts += segment
                }
            }
            return parts.joinToString("/")
        }
    }
}