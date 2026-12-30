package dev.reader.bookio.epub

import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.parser.BookParser
import dev.reader.bookio.api.source.BookSource
import java.io.File
import java.util.zip.ZipFile

/** Парсер EPUB в нейтральную [BookDocument]. */
class EpubParser : BookParser {

    override val supportedExtensions: Set<String> = setOf("epub")

    override fun parse(source: BookSource): BookDocument {
        return when (source) {
            is BookSource.FilePath ->
                ZipFileEpubArchive(File(source.path)).use { archive ->
                    EpubDocumentParser(archive).parse()
                }
            is BookSource.ContentUri ->
                throw UnsupportedOperationException("EPUB из content-URI — TODO: чтение через ContentResolver")
        }
    }
}