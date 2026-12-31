package dev.reader.core.domain.usecase

import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.DownloadManager

/**
 * Добавляет найденную в каталоге книгу в библиотеку и ставит её на скачивание.
 */
class AddCatalogBookUseCase(
    private val catalogRepository: CatalogRepository,
    private val bookRepository: BookRepository,
    private val downloadManager: DownloadManager,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    suspend operator fun invoke(result: CatalogSearchResult): Book {
        val links = catalogRepository.downloadLinks(result.sourceId, result.externalId)
        val link = links.firstOrNull()
            ?: error("Каталог ${result.sourceId} не вернул ссылки скачивания для ${result.externalId}")

        val book = Book(
            id = "${result.sourceId}:${result.externalId}",
            title = result.title,
            authors = listOf(result.author).filter { it.isNotBlank() },
            format = if (result.format == BookFormat.UNKNOWN) link.format else result.format,
            location = null, // будет заполнен после завершения загрузки
            addedAtEpochMs = nowMillis(),
            // URL и размер сохраняются для повторной постановки загрузки (retry из библиотеки).
            downloadUrl = link.url,
            downloadSizeBytes = link.sizeBytes,
        )
        bookRepository.upsert(book)
        downloadManager.enqueue(link, book.id)
        return book
    }
}