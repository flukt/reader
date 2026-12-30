package dev.reader.core.domain.model

/** Формат книги. */
enum class BookFormat {
    EPUB, FB2, PDF, DJVU, UNKNOWN;

    companion object {
        /** Определяет формат по расширению файла (без учёта регистра). */
        fun fromExtension(extension: String?): BookFormat = when (extension?.lowercase()?.trimStart('.')) {
            "epub" -> EPUB
            "fb2" -> FB2
            "pdf" -> PDF
            "djvu", "djv" -> DJVU
            else -> UNKNOWN
        }
    }
}