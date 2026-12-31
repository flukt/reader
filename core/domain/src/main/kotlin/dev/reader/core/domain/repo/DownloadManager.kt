package dev.reader.core.domain.repo

import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.DownloadState
import kotlinx.coroutines.flow.Flow

/** Порт менеджера загрузок (реализация — WorkManager в core:data). */
interface DownloadManager {
    /** Ставит книгу в очередь на скачивание. */
    fun enqueue(link: DownloadLink, bookId: String)

    /**
     * Повторная постановка загрузки книги: заменяет предыдущую работу (в том числе
     * проваленную), поэтому используется и для кнопки «скачать», и для retry после ошибки.
     */
    fun retry(link: DownloadLink, bookId: String)

    /** Состояния загрузок по bookId; книга без работы загрузку не отображает. */
    fun observeStates(): Flow<Map<String, DownloadState>>
}
