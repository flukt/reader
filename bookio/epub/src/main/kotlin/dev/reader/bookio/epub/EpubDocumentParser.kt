package dev.reader.bookio.epub

import dev.reader.bookio.api.image.ImageSize
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.Span
import dev.reader.bookio.api.model.TextAlign
import org.jsoup.Jsoup
import org.jsoup.nodes.DataNode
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
 *
 * Изображения извлекаются байтами (ресурсы архива) + размеры из заголовка;
 * таблицы <table> разбираются в [Block.Table]. CSS — прагматичный сабсет
 * (ADR 0001, graceful degradation): простые селекторы (тег, .class, tag.class),
 * свойства text-align / font-size / font-weight / font-style из подключённых
 * stylesheet'ов, <style>-блоков главы и inline-style. Комбинаторы, медиа-запросы
 * и каскад по специфичности не поддерживаются. Кросс-файловые ссылки сносок — TODO.
 */
internal class EpubDocumentParser(private val archive: EpubArchive) {

    fun parse(): BookDocument {
        val (opf, opfPath) = readRootOpf()

        val title = opf.findDc("title")?.text()?.trim().orEmpty()
        val authors = opf.dcCreators()
        val manifest = opf.manifestItems()
        val spineOrder = opf.spineIdrefs()

        val opfDir = opfPath.substringBeforeLast('/', "")
        val linkedCss = collectLinkedCss(manifest, opfDir)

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
            val (chapter, chapterFootnotes) = parseChapter("ch-$index", chapterPath, html, linkedCss)
            chapters += chapter
            footnotes.putAll(chapterFootnotes)
        }

        return BookDocument(title = title, authors = authors, chapters = chapters, footnotes = footnotes)
    }

    /**
     * Лёгкое извлечение метаданных: container.xml → OPF → dc:title + все dc:creator.
     * Тело книги (главы, CSS, ресурсы) не читается.
     */
    fun parseMetadata(): BookDocument {
        val (opf, _) = readRootOpf()
        return BookDocument(
            title = opf.findDc("title")?.text()?.trim().orEmpty(),
            authors = opf.dcCreators(),
            chapters = emptyList(),
        )
    }

    // ---------- OPF ----------

    /** container.xml → путь к rootfile → OPF-элемент; бросает исключение на повреждённом EPUB. */
    private fun readRootOpf(): Pair<Element, String> {
        val containerXml = archive.readText(CONTAINER_PATH)
            ?: error("EPUB без META-INF/container.xml — файл повреждён или не является EPUB")
        val opfPath = Jsoup.parse(containerXml, "", Parser.xmlParser())
            .getElementsByTag("rootfile")
            .firstOrNull()
            ?.attr("full-path")
            ?.ifBlank { error("container.xml: rootfile без full-path") }
            ?: error("container.xml: rootfile не найден")

        val opfXml = archive.readText(opfPath) ?: error("OPF не найден: $opfPath")
        return Jsoup.parse(opfXml, "", Parser.xmlParser()) to opfPath
    }

    private fun Element.findDc(tag: String): Element? = getAllElements().firstOrNull {
        it.tagName() == tag || it.tagName().endsWith(":$tag")
    }

    /** Все dc:creator (несколько авторов); пустые записи отбрасываются. */
    private fun Element.dcCreators(): List<String> = getAllElements()
        .filter { it.tagName() == "creator" || it.tagName().endsWith(":creator") }
        .map { it.text().trim() }
        .filter { it.isNotEmpty() }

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

    /** Подключённые stylesheet'ы из манифеста (media-type text/css). */
    private fun collectLinkedCss(manifest: Map<String, Element>, opfDir: String): CssRules {
        val css = CssRules()
        manifest.values.forEach { item ->
            if (item.attr("media-type").lowercase() != "text/css") return@forEach
            val href = item.attr("href")
            if (href.isBlank()) return@forEach
            archive.readText(resolveHref(opfDir, href))?.let(css::addBlock)
        }
        return css
    }

    // ---------- Глава ----------

    private fun parseChapter(
        chapterId: String,
        chapterPath: String,
        html: String,
        linkedCss: CssRules,
    ): Pair<Chapter, Map<String, Footnote>> {
        val doc = Jsoup.parse(html) // HTML-парсер: EPUB-главы — XHTML, но парсятся как HTML
        val body = doc.body() ?: return Chapter(chapterId, null, emptyList()) to emptyMap()

        // Каскад главы: подключённые stylesheet'ы, затем <style>-блоки главы (переопределяют).
        val css = CssRules().apply {
            addAll(linkedCss)
            doc.getAllElements().filter { it.tagName() == "style" }.forEach { addBlock(it.styleText()) }
        }

        // Сноски главы: элементы с epub:type footnote/endnote/note и непустым id.
        val footnotes = mutableMapOf<String, Footnote>()
        body.getAllElements().forEach { el ->
            val epubType = el.attr("epub:type").lowercase()
            val id = el.attr("id")
            if (id.isNotBlank() && (epubType.contains("footnote") || epubType.contains("endnote") || epubType == "note")) {
                footnotes[id] = Footnote(id = id, blocks = blocksFrom(el, chapterPath, css))
            }
        }

        val blocks = blocksFrom(body, chapterPath, css)
        val headingText = blocks.filterIsInstance<Block.Heading>().firstOrNull()?.text
        return Chapter(chapterId, headingText, blocks) to footnotes
    }

    private fun blocksFrom(root: Element, chapterPath: String, css: CssRules): List<Block> {
        val chapterDir = chapterPath.substringBeforeLast('/', "")
        val blocks = mutableListOf<Block>()

        fun walk(el: Element) {
            for (child in el.children()) {
                when (child.tagName().lowercase()) {
                    "p" -> parseParagraph(child, css)?.let { blocks += it }
                    "h1", "h2", "h3", "h4", "h5", "h6" -> {
                        val text = child.text().trim()
                        if (text.isNotEmpty()) {
                            blocks += Block.Heading(level = child.tagName().last().digitToInt(), text = text)
                        }
                    }
                    "img" -> {
                        val src = child.attr("src")
                        if (src.isNotBlank()) {
                            val ref = resolveHref(chapterDir, src)
                            val bytes = archive.readBytes(ref)
                            val size = ImageSize.parse(bytes)
                            blocks += Block.Image(
                                resourceRef = ref,
                                altText = child.attr("alt").ifBlank { null },
                                bytes = bytes,
                                widthPx = size?.widthPx,
                                heightPx = size?.heightPx,
                            )
                        }
                    }
                    "table" -> parseTable(child, css)?.let { blocks += it }
                    "style", "script", "head" -> Unit // служебное — в поток не включаем
                    "aside", "footer" -> {
                        // Инлайновые сноски уже собраны отдельно — в поток не включаем.
                        val epubType = child.attr("epub:type").lowercase()
                        if (!epubType.contains("footnote") && !epubType.contains("endnote")) {
                            walk(child)
                        }
                    }
                    "div", "section", "article", "header", "main", "figure",
                    "blockquote", "ul", "ol",
                    -> walk(child)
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

    // ---------- Таблицы ----------

    private fun parseTable(table: Element, css: CssRules): Block.Table? {
        val rows = mutableListOf<Block.Table.Row>()

        fun collectRows(el: Element) {
            for (child in el.children()) {
                when (child.tagName().lowercase()) {
                    "tr" -> rows += parseRow(child, css)
                    // Вложенные таблицы игнорируем (graceful degradation).
                    "thead", "tbody", "tfoot" -> collectRows(child)
                }
            }
        }
        collectRows(table)
        return if (rows.isEmpty()) null else Block.Table(rows)
    }

    private fun parseRow(tr: Element, css: CssRules): Block.Table.Row {
        val cells = mutableListOf<Block.Table.Cell>()
        for (child in tr.children()) {
            val tag = child.tagName().lowercase()
            if (tag == "td" || tag == "th") {
                val spans = mutableListOf<Span>()
                walkInline(child, bold = false, italic = false, spans = spans, css = css)
                cells += Block.Table.Cell(spans, isHeader = tag == "th")
            }
        }
        return Block.Table.Row(cells)
    }

    // ---------- Абзацы и inline-содержимое ----------

    private fun parseParagraph(p: Element, css: CssRules): Block? {
        val style = css.match(p) + css.parseInlineStyle(p.attr("style")) // inline переопределяет правила
        val spans = mutableListOf<Span>()
        walkInline(p, bold = isBold(style), italic = isItalic(style), spans = spans, css = css)
        if (spans.isEmpty()) return null
        return Block.Text(
            spans = spans,
            align = parseAlign(style["text-align"]),
            fontScale = parseFontScale(style["font-size"]),
        )
    }

    private fun walkInline(node: Node, bold: Boolean, italic: Boolean, spans: MutableList<Span>, css: CssRules) {
        for (child in node.childNodes()) {
            when {
                child is TextNode -> {
                    if (child.text().isNotEmpty()) {
                        spans += Span(text = child.text(), bold = bold, italic = italic)
                    }
                }
                child is Element -> {
                    val tag = child.tagName().lowercase()
                    // CSS-Declaration элемента переопределяют наследуемые флаги.
                    val style = css.match(child) + css.parseInlineStyle(child.attr("style"))
                    val nextBold = when {
                        tag == "strong" || tag == "b" -> if (style.containsKey("font-weight")) isBold(style) else true
                        style.containsKey("font-weight") -> isBold(style)
                        else -> bold
                    }
                    val nextItalic = when {
                        tag == "em" || tag == "i" -> if (style.containsKey("font-style")) isItalic(style) else true
                        style.containsKey("font-style") -> isItalic(style)
                        else -> italic
                    }
                    when (tag) {
                        "a" -> {
                            val footnoteId = resolveFootnoteId(child)
                            if (footnoteId != null) {
                                spans += Span(text = child.text(), bold = nextBold, italic = nextItalic, footnoteId = footnoteId)
                            } else {
                                walkInline(child, nextBold, nextItalic, spans, css)
                            }
                        }
                        else -> walkInline(child, nextBold, nextItalic, spans, css)
                    }
                }
            }
        }
    }

    /**
     * Текст <style>-блока: jsoup хранит содержимое style/script как DataNode
     * (не TextNode), поэтому wholeText()/text() пусты — читаем wholeData напрямую.
     */
    private fun Element.styleText(): String = childNodes().joinToString("") { node ->
        when (node) {
            is DataNode -> node.wholeData // у DataNode данные доступны через getWholeData()
            is TextNode -> node.text()
            else -> ""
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

    // ---------- CSS-сабсет ----------

    private fun isBold(style: Map<String, String>): Boolean {
        val weight = style["font-weight"]?.trim()?.lowercase() ?: return false
        if (weight.contains("bold")) return true
        return (weight.toIntOrNull() ?: 400) >= 600
    }

    private fun isItalic(style: Map<String, String>): Boolean {
        val value = style["font-style"]?.trim()?.lowercase() ?: return false
        return value == "italic" || value == "oblique"
    }

    private fun parseAlign(value: String?): TextAlign? = when (value?.trim()?.lowercase()) {
        "left" -> TextAlign.LEFT
        "center" -> TextAlign.CENTER
        "right" -> TextAlign.RIGHT
        "justify" -> TextAlign.JUSTIFY
        else -> null
    }

    /**
     * font-size → множитель относительно размера страницы: em/% — напрямую,
     * px — относительно базового 16px (дефолт браузера). Нераспознанные значения — null.
     */
    private fun parseFontScale(value: String?): Float? {
        val v = value?.trim()?.lowercase() ?: return null
        return when {
            v.endsWith("em") -> v.removeSuffix("em").trim().toFloatOrNull()?.takeIf { it > 0f }
            v.endsWith("%") -> v.removeSuffix("%").trim().toFloatOrNull()?.takeIf { it > 0f }?.let { it / 100f }
            v.endsWith("px") -> v.removeSuffix("px").trim().toFloatOrNull()?.takeIf { it > 0f }?.let { it / CSS_BASE_FONT_SIZE_PX }
            else -> null
        }
    }

    companion object {
        const val CONTAINER_PATH = "META-INF/container.xml"

        /** Базовый размер шрифта для px-значений CSS (дефолт браузера). */
        const val CSS_BASE_FONT_SIZE_PX = 16f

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

/**
 * Простой CSS-сабсет: список правил «селектор → объявления». Селектор — один токен
 * (тег, .class, tag.class); комбинаторы (потомки, дети, запятые) не поддерживаются —
 * graceful degradation по ADR 0001. Поздние правила переопределяют ранние.
 */
internal class CssRules {

    private val rules = mutableListOf<Pair<String, Map<String, String>>>()

    fun addBlock(cssText: String) {
        // Удаление блочных комментариев /* ... */ (в т.ч. многострочных).
        val cleaned = cssText.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        RULE_RE.findAll(cleaned).forEach { match ->
            val selector = match.groupValues[1].trim()
            val declarations = parseDeclarations(match.groupValues[2])
            if (selector.isNotEmpty() && declarations.isNotEmpty()) {
                rules += selector to declarations
            }
        }
    }

    fun addAll(other: CssRules) {
        rules += other.rules
    }

    fun parseInlineStyle(style: String): Map<String, String> = parseDeclarations(style)

    /** Объединённые объявления всех подходящих правил (поздние переопределяют ранние). */
    fun match(element: Element): Map<String, String> {
        var result = emptyMap<String, String>()
        for ((selector, declarations) in rules) {
            if (matches(selector, element)) result += declarations
        }
        return result
    }

    private fun matches(selector: String, el: Element): Boolean {
        val sel = selector.trim().lowercase()
        if (sel.isEmpty() || sel.any { it in " ,>+" }) return false // комбинаторы не поддерживаются
        val parts = sel.split('.')
        val tag = parts.first()
        if (tag.isNotEmpty() && tag != el.tagName().lowercase()) return false
        val requiredClasses = parts.drop(1).filter { it.isNotEmpty() }
        if (requiredClasses.isEmpty()) return tag.isNotEmpty()
        val classes = el.classNames().mapTo(mutableSetOf()) { it.lowercase() }
        return requiredClasses.all { it in classes }
    }

    internal companion object {
        // Закрывающая «}» экранирована: строгий движок ICU (Android 14+) не принимает
        // одиночную «}» вне символьного класса (PatternSyntaxException), legacy-движок
        // JVM — терпит, поэтому юнит-тесты на JVM краш не ловили.
        private val RULE_RE = Regex("""([^{}]+)\{([^{}]*)\}""")

        fun parseDeclarations(text: String): Map<String, String> =
            text.split(';').mapNotNull { declaration ->
                val colon = declaration.indexOf(':')
                if (colon <= 0) null
                else declaration.substring(0, colon).trim().lowercase() to declaration.substring(colon + 1).trim()
            }.toMap()
    }
}
