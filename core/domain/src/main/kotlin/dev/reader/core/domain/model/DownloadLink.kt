package dev.reader.core.domain.model

/** Ссылка на скачивание книги из каталога. */
data class DownloadLink(
    val url: String,
    val format: BookFormat,
    val sizeBytes: Long,
)