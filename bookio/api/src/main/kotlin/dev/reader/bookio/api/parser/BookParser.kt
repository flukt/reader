package dev.reader.bookio.api.parser

import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.source.BookSource

/** Парсер рефлоу-форматов (EPUB, FB2) в нейтральную [BookDocument]. */
interface BookParser {
    /** Поддерживаемые расширения файлов без точки, в нижнем регистре. */
    val supportedExtensions: Set<String>

    fun parse(source: BookSource): BookDocument
}