package dev.reader.bookio.fb2

import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.parser.BookParser
import dev.reader.bookio.api.source.BookSource
import java.io.File

/** Парсер FB2 в нейтральную [BookDocument]. */
class Fb2Parser : BookParser {

    override val supportedExtensions: Set<String> = setOf("fb2")

    override fun parse(source: BookSource): BookDocument {
        val xml = when (source) {
            is BookSource.FilePath -> File(source.path).readText()
            is BookSource.ContentUri ->
                throw UnsupportedOperationException("FB2 из content-URI — TODO: чтение через ContentResolver")
        }
        return Fb2DocumentParser.parse(xml)
    }
}