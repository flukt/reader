package dev.reader.bookio.fb2

import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.parser.BookParser
import dev.reader.bookio.api.source.BookSource
import java.io.File

/** Парсер FB2 в нейтральную [BookDocument]. */
class Fb2Parser : BookParser {

    override val supportedExtensions: Set<String> = setOf("fb2")

    override fun parse(source: BookSource): BookDocument {
        return when (source) {
            is BookSource.FilePath -> {
                val file = File(source.path)
                // Внешние изображения (<image l:href="images/x.png">) читаются относительно файла книги.
                val externalImageReader: (String) -> ByteArray? = { href ->
                    if (href.startsWith("#") || href.startsWith("data:")) null
                    else runCatching { File(file.parentFile, href).readBytes() }.getOrNull()
                }
                Fb2DocumentParser.parse(Fb2XmlReader.read(file), externalImageReader)
            }
            is BookSource.ContentUri ->
                // SAF-книги приложение копирует в кэш до парсинга (ContentUriCache в app);
                // до парсера content-URI доходить не должен.
                throw UnsupportedOperationException("FB2 из content-URI: ожидается путь к файлу (кэш SAF)")
        }
    }

    override fun parseMetadata(source: BookSource): BookDocument {
        return when (source) {
            is BookSource.FilePath -> Fb2DocumentParser.parseMetadata(Fb2XmlReader.read(File(source.path)))
            is BookSource.ContentUri ->
                throw UnsupportedOperationException("FB2 из content-URI: ожидается путь к файлу (кэш SAF)")
        }
    }
}
