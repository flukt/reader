package dev.reader.bookio.api.parser

/** Выбор парсера по расширению файла. */
class ParserRegistry(private val parsers: List<BookParser>) {

    fun parserFor(fileName: String): BookParser? {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        if (extension.isEmpty()) return null
        return parsers.firstOrNull { extension in it.supportedExtensions }
    }
}