package dev.reader.core.domain.usecase

import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.DownloadManager

/**
 * Запускает (или перезапускает) загрузку книги библиотеки по сохранённому URL.
 * No-op, если книга уже скачана или URL загрузки не сохранён (SAF-импорт).
 */
class StartDownloadUseCase(
    private val bookRepository: BookRepository,
    private val downloadManager: DownloadManager,
) {
    suspend operator fun invoke(bookId: String) {
        val book = bookRepository.getById(bookId) ?: return
        if (book.location != null) return // уже скачана — кнопка загрузки не показывается
        val url = book.downloadUrl?.takeIf { it.isNotBlank() } ?: return
        downloadManager.retry(DownloadLink(url, book.format, book.downloadSizeBytes), bookId)
    }
}
