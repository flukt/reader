package dev.reader.bookio.api.parser

import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.source.BookSource

/** Парсер рефлоу-форматов (EPUB, FB2) в нейтральную [BookDocument]. */
interface BookParser {
    /** Поддерживаемые расширения файлов без точки, в нижнем регистре. */
    val supportedExtensions: Set<String>

    fun parse(source: BookSource): BookDocument

    /**
     * Лёгкое извлечение метаданных (title/authors) без разбора тела книги:
     * EPUB — только container.xml + OPF, FB2 — только <description>.
     * По умолчанию — полный [parse] (для парсеров без лёгкого пути).
     */
    fun parseMetadata(source: BookSource): BookDocument = parse(source)
}
