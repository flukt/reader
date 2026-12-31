package dev.reader.core.domain.model

/**
 * Состояние загрузки книги в библиотеку: проекция работ загрузки (WorkManager)
 * на доменный язык — наблюдает [dev.reader.core.domain.repo.DownloadManager].
 */
sealed interface DownloadState {
    /** Работы нет: книга не скачана и загрузка не ставилась. */
    data object NotStarted : DownloadState

    /** Загрузка идёт; percent — процент байтов, null — общий размер неизвестен. */
    data class InProgress(val percent: Int?) : DownloadState

    /** Загрузка провалилась; message — текст для диалога ошибки. */
    data class Failed(val message: String) : DownloadState
}
