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
                // SAF-книги приложение копирует в кэш до парсинга (ContentUriCache в app);
                // до парсера content-URI доходить не должен.
                throw UnsupportedOperationException("EPUB из content-URI: ожидается путь к файлу (кэш SAF)")
        }
    }

    override fun parseMetadata(source: BookSource): BookDocument {
        return when (source) {
            is BookSource.FilePath ->
                ZipFileEpubArchive(File(source.path)).use { archive ->
                    EpubDocumentParser(archive).parseMetadata()
                }
            is BookSource.ContentUri ->
                throw UnsupportedOperationException("EPUB из content-URI: ожидается путь к файлу (кэш SAF)")
        }
    }
}
