package dev.reader.bookio.api.model

/**
 * Нейтральная модель книги (результат парсинга EPUB/FB2).
 * Рендеринг строится поверх [BookDocument], что даёт полный контроль над
 * шрифтами, темами и всплывающими сносками (см. docs/adr/0001-rendering-engine.md).
 */
data class BookDocument(
    val title: String,
    val chapters: List<Chapter>,
    /** Сноски книги по идентификаторам; span'ы ссылаются сюда через [Span.footnoteId]. */
    val footnotes: Map<String, Footnote> = emptyMap(),
)

data class Chapter(
    val id: String,
    val title: String?,
    val blocks: List<Block>,
)

sealed interface Block {
    data class Text(val spans: List<Span>) : Block

    data class Heading(val level: Int, val text: String) : Block

    /** Изображение; resourceRef — путь внутри архива книги или URI. Рендеринг — TODO. */
    data class Image(val resourceRef: String, val altText: String? = null) : Block
}

data class Span(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    /** Идентификатор сноски в [BookDocument.footnotes]; у span'а-ссылки на сноску. */
    val footnoteId: String? = null,
)

data class Footnote(
    val id: String,
    val blocks: List<Block>,
)

/** Плоский текст блока (для измерений и хит-тестов тапов). */
fun Block.plainText(): String = when (this) {
    is Block.Text -> spans.joinToString("") { it.text }
    is Block.Heading -> text
    is Block.Image -> altText.orEmpty()
}