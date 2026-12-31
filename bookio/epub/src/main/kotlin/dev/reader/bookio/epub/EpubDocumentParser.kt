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
 * Границы глав берутся из оглавления книги: EPUB 3 — nav-документ манифеста
 * (properties="nav"), EPUB 2 — NCX из атрибута toc у <spine>; записи TOC
 * разрешаются в (spine-файл, блок) и режут поток глав. Нет TOC или не больше
 * одной валидной границы — fallback: одна глава на spine-элемент.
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

        // Границы глав из оглавления; якоря (#fragment) собираем по файлам для обхода блоков.
        val toc = parseToc(opf, manifest, opfDir)
        val anchorsByPath = mutableMapOf<String, MutableSet<String>>()
        toc.forEach { entry ->
            val fragment = entry.href.substringAfter('#', "")
            if (fragment.isNotBlank()) {
                anchorsByPath.getOrPut(resolveHref(opfDir, entry.href)) { mutableSetOf() } += fragment
            }
        }

        val files = mutableListOf<SpineFile>()
        spineOrder.forEach { idref ->
            val item = manifest[idref] ?: return@forEach
            val mediaType = item.attr("media-type").lowercase()
            val href = item.attr("href")
            val isXhtml = mediaType.contains("xhtml") || href.endsWith(".xhtml") || href.endsWith(".html") ||
                href.endsWith(".htm")
            if (!isXhtml) return@forEach

            val chapterPath = resolveHref(opfDir, href)
            val html = archive.readText(chapterPath) ?: return@forEach
            files += parseSpineFile(chapterPath, html, linkedCss, anchorsByPath[chapterPath] ?: emptySet())
        }

        val chapters = splitChapters(files, toc, opfDir)
        val footnotes = mutableMapOf<String, Footnote>()
        files.forEach { footnotes.putAll(it.footnotes) }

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

    private fun parseSpineFile(
        chapterPath: String,
        html: String,
        linkedCss: CssRules,
        anchors: Set<String>,
    ): SpineFile {
        val doc = Jsoup.parse(html) // HTML-парсер: EPUB-главы — XHTML, но парсятся как HTML
        val body = doc.body() ?: return SpineFile(chapterPath, emptyList(), emptyMap(), emptyMap())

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
                footnotes[id] = Footnote(id = id, blocks = blocksFrom(el, chapterPath, css, emptySet()).first)
            }
        }

        val (blocks, anchorIndex) = blocksFrom(body, chapterPath, css, anchors)
        return SpineFile(chapterPath, blocks, anchorIndex, footnotes)
    }

    private fun blocksFrom(
        root: Element,
        chapterPath: String,
        css: CssRules,
        anchors: Set<String>,
    ): Pair<List<Block>, Map<String, Int>> {
        val chapterDir = chapterPath.substringBeforeLast('/', "")
        val blocks = mutableListOf<Block>()
        val anchorIndex = mutableMapOf<String, Int>()

        fun walk(el: Element) {
            for (child in el.children()) {
                // Якорь TOC: глава начинается с первого блока этого элемента.
                val id = child.attr("id")
                if (id.isNotBlank() && id in anchors && !anchorIndex.containsKey(id)) {
                    anchorIndex[id] = blocks.size
                }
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
        return blocks to anchorIndex
    }

    // ---------- Оглавление (nav/NCX) и границы глав ----------

    /** Запись оглавления: заголовок и href (может содержать #фрагмент). */
    private data class TocEntry(val title: String, val href: String)

    /** Разобранный spine-файл: блоки + позиции якорей TOC-фрагментов. */
    private data class SpineFile(
        val path: String,
        val blocks: List<Block>,
        val anchors: Map<String, Int>,
        val footnotes: Map<String, Footnote>,
    )

    /**
     * Оглавление плоским списком в порядке документа. EPUB 3 — nav-документ манифеста
     * (properties="nav"); EPUB 2 — NCX из атрибута toc у <spine>. Пустой список, если нет.
     */
    private fun parseToc(opf: Element, manifest: Map<String, Element>, opfDir: String): List<TocEntry> {
        val navItem = manifest.values.firstOrNull { item ->
            item.attr("properties").split(WHITESPACE_RE).contains("nav")
        }
        if (navItem != null) {
            archive.readText(resolveHref(opfDir, navItem.attr("href")))?.let { html ->
                val entries = parseNavDocument(html)
                if (entries.isNotEmpty()) return entries
            }
        }
        val ncxId = opf.getAllElements()
            .firstOrNull { it.tagName() == "spine" || it.tagName().endsWith(":spine") }
            ?.attr("toc")
        if (!ncxId.isNullOrBlank()) {
            val item = manifest[ncxId]
            if (item != null) {
                archive.readText(resolveHref(opfDir, item.attr("href")))?.let { xml ->
                    val entries = parseNcx(xml)
                    if (entries.isNotEmpty()) return entries
                }
            }
        }
        return emptyList()
    }

    private fun parseNavDocument(html: String): List<TocEntry> {
        val doc = Jsoup.parse(html)
        val nav = doc.getAllElements().firstOrNull { el ->
            el.tagName().equals("nav", true) && el.attr("epub:type").contains("toc")
        } ?: doc.getAllElements().firstOrNull { it.tagName().equals("nav", true) } ?: return emptyList()
        val entries = mutableListOf<TocEntry>()
        nav.children().filter { it.tagName().equals("ol", true) }.forEach { collectNavEntries(it, entries) }
        return entries
    }

    /** Pre-order обход <li> в <ol>: своя ссылка, затем вложенный список. */
    private fun collectNavEntries(ol: Element, out: MutableList<TocEntry>) {
        ol.children().filter { it.tagName().equals("li", true) }.forEach { li ->
            val link = li.getAllElements().firstOrNull { it.tagName().equals("a", true) }
            if (link != null) out += TocEntry(link.text().trim(), link.attr("href"))
            li.children().filter { it.tagName().equals("ol", true) }.forEach { collectNavEntries(it, out) }
        }
    }

    private fun parseNcx(xml: String): List<TocEntry> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val navMap = doc.getAllElements().firstOrNull { it.tagName().equals("navmap", true) } ?: return emptyList()
        val entries = mutableListOf<TocEntry>()
        collectNcxPoints(navMap.children().filter { it.tagName().equals("navpoint", true) }, entries)
        return entries
    }

    private fun collectNcxPoints(points: List<Element>, out: MutableList<TocEntry>) {
        points.forEach { point ->
            val label = point.children().firstOrNull { it.tagName().equals("navlabel", true) }
                ?.children()?.firstOrNull { it.tagName().equals("text", true) }
            val content = point.children().firstOrNull { it.tagName().equals("content", true) }
            if (content != null) out += TocEntry(label?.text()?.trim().orEmpty(), content.attr("src"))
            collectNcxPoints(point.children().filter { it.tagName().equals("navpoint", true) }, out)
        }
    }

    /**
     * Главы по границам TOC: записи разрешаются в (spine-файл, индекс блока) и сортируются
     * по позиции; глава — сегмент между соседними границами. Записи с неразрешённым
     * фрагментом пропускаются; валидных границ нет — fallback на spine.
     */
    private fun splitChapters(files: List<SpineFile>, toc: List<TocEntry>, opfDir: String): List<Chapter> {
        if (toc.isEmpty()) return spineChapters(files)
        val pathIndex = files.withIndex().associate { (index, file) -> file.path to index }

        data class Boundary(val fileIndex: Int, val blockIndex: Int, val title: String?)

        val boundaries = mutableListOf<Boundary>()
        val seen = mutableSetOf<Pair<Int, Int>>()
        toc.forEach { entry ->
            val fileIndex = pathIndex[resolveHref(opfDir, entry.href)] ?: return@forEach
            val fragment = entry.href.substringAfter('#', "")
            val blockIndex = if (fragment.isBlank()) 0 else files[fileIndex].anchors[fragment] ?: return@forEach
            if (seen.add(fileIndex to blockIndex)) {
                boundaries += Boundary(fileIndex, blockIndex, entry.title.ifBlank { null })
            }
        }
        // TOC даёт не больше одной границы — дробление бессмысленно (вся книга в одну
        // главу), fallback на spine: так для книг с бедным оглавлением сохраняется
        // навигация по файлам.
        if (boundaries.size <= 1) return spineChapters(files)
        boundaries.sortWith(compareBy({ it.fileIndex }, { it.blockIndex }))

        val chapters = mutableListOf<Chapter>()
        var cursorFile = 0
        var cursorBlock = 0
        var cursorTitle: String? = null
        fun addSegment(title: String?, blocks: List<Block>) {
            // Пустые сегменты (граница в начале файла) главами не считаем.
            if (blocks.isEmpty()) return
            chapters += Chapter("ch-${chapters.size}", title ?: headingOf(blocks), blocks)
        }
        boundaries.forEach { boundary ->
            addSegment(cursorTitle, collectBlocks(files, cursorFile, cursorBlock, boundary.fileIndex, boundary.blockIndex))
            cursorFile = boundary.fileIndex
            cursorBlock = boundary.blockIndex
            cursorTitle = boundary.title
        }
        // Хвост: от курсора до конца последнего файла.
        val last = files.lastIndex
        addSegment(cursorTitle, collectBlocks(files, cursorFile, cursorBlock, last, files[last].blocks.size))
        return chapters.ifEmpty { spineChapters(files) }
    }

    /** Склейка блоков из [fromFile, fromBlock) в [toFile, toBlock). */
    private fun collectBlocks(
        files: List<SpineFile>,
        fromFile: Int,
        fromBlock: Int,
        toFile: Int,
        toBlock: Int,
    ): List<Block> {
        val result = mutableListOf<Block>()
        for (i in fromFile..toFile) {
            val blocks = files[i].blocks
            val start = if (i == fromFile) fromBlock else 0
            val end = if (i == toFile) toBlock else blocks.size
            if (start < end) result += blocks.subList(start, end.coerceAtMost(blocks.size))
        }
        return result
    }

    /** Fallback: одна глава на spine-файл, заголовок — из первого heading. */
    private fun spineChapters(files: List<SpineFile>): List<Chapter> =
        files.mapIndexed { index, file -> Chapter("ch-$index", headingOf(file.blocks), file.blocks) }

    private fun headingOf(blocks: List<Block>): String? = blocks.filterIsInstance<Block.Heading>().firstOrNull()?.text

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

        /** Разделитель значений атрибутов OPF (properties и т.п.). */
        private val WHITESPACE_RE = Regex("\\s+")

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
