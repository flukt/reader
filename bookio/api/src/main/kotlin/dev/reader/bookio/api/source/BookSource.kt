package dev.reader.bookio.api.source

/** Источник книги: файл на диске или content-URI (SAF). */
sealed interface BookSource {
    data class FilePath(val path: String) : BookSource
    data class ContentUri(val uri: String) : BookSource
}