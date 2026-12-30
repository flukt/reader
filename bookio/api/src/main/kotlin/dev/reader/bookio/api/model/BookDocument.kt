package dev.reader.bookio.api.model

/** Выравнивание абзаца (минимальный CSS-сабсет: text-align). */
enum class TextAlign { LEFT, CENTER, RIGHT, JUSTIFY }

/**
 * Нейтральная модель книги (результат парсинга EPUB/FB2).
 * Рендеринг строится поверх [BookDocument], что даёт полный контроль над
 * шрифтами, темами и всплывающими сносками (см. docs/adr/0001-rendering-engine.md).
 */
data class BookDocument(
    val title: String,
    /** Авторы книги (EPUB dc:creator / FB2 <author>); пустой список — если не извлечены. */
    val authors: List<String> = emptyList(),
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
    data class Text(
        val spans: List<Span>,
        /** Выравнивание абзаца из CSS (inline-style или простое правило); null — по умолчанию. */
        val align: TextAlign? = null,
        /** Множитель размера шрифта относительно размера страницы (CSS font-size subset). */
        val fontScale: Float? = null,
    ) : Block

    data class Heading(val level: Int, val text: String) : Block

    /**
     * Изображение. resourceRef — путь внутри архива книги или URI; bytes — данные
     * изображения (ресурс EPUB / <binary> FB2), если парсер их извлёк; widthPx/heightPx —
     * размеры из заголовка изображения (для пропорций в пагинации). Рендеринг — TODO.
     */
    data class Image(
        val resourceRef: String,
        val altText: String? = null,
        val bytes: ByteArray? = null,
        val widthPx: Int? = null,
        val heightPx: Int? = null,
    ) : Block {
        // Data class с ByteArray сравнивает по ссылке — переопределяем по содержимому.
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Image) return false
            return resourceRef == other.resourceRef &&
                altText == other.altText &&
                bytes.contentEquals(other.bytes) &&
                widthPx == other.widthPx &&
                heightPx == other.heightPx
        }

        override fun hashCode(): Int {
            var result = resourceRef.hashCode()
            result = 31 * result + (altText?.hashCode() ?: 0)
            result = 31 * result + (bytes?.contentHashCode() ?: 0)
            result = 31 * result + (widthPx ?: 0)
            result = 31 * result + (heightPx ?: 0)
            return result
        }
    }

    /** Таблица (FB2 <table>, EPUB <table>): строки ячеек со span'ами. */
    data class Table(val rows: List<Row>) : Block {
        data class Row(val cells: List<Cell>)
        data class Cell(val spans: List<Span>, val isHeader: Boolean = false)
    }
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
    is Block.Table -> rows.joinToString(" ") { row ->
        row.cells.joinToString(" ") { cell -> cell.spans.joinToString("") { it.text } }
    }
}
