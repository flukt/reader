package dev.reader.core.domain.repo

import dev.reader.core.domain.model.DownloadLink

/** Порт менеджера загрузок (реализация — WorkManager в core:data). */
interface DownloadManager {
    /** Ставит книгу в очередь на скачивание. */
    fun enqueue(link: DownloadLink, bookId: String)
}