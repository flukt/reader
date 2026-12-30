package dev.reader.core.data.download

import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.CatalogRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Результат оркестрации [DownloadCoordinator]. */
sealed interface DownloadResult {
    /** Книга скачана на диск (файл после возможной распаковки архива). */
    data class Success(val file: File) : DownloadResult

    /** Загрузка не удалась; retryable — имеет ли смысл повторить (сеть, 5xx, 429). */
    data class Failure(val message: String, val retryable: Boolean) : DownloadResult
}

/**
 * Оркестрация скачивания книги из каталога: вызывает [BookDownloader], по успеху обновляет
 * Book.location и Book.format (по фактическому расширению файла). Если сайт вместо файла
 * отдаёт HTML-страницу (просроченный ключ libgen, страница логина zlibrary), перерешает
 * ссылку через каталог и делает одну повторную попытку.
 */
@Singleton
class DownloadCoordinator @Inject constructor(
    private val downloader: BookDownloader,
    private val bookRepository: BookRepository,
    private val catalogRepository: CatalogRepository,
) {
    /**
     * Скачивает книгу в <rootDir>/<bookId>/ и по успеху записывает путь в библиотеку.
     *
     * @param rootDir базовый каталог загрузок (filesDir/downloads).
     * @param sizeBytes размер из каталога — fallback для прогресса, если сервер не отдал длину.
     */
    suspend fun download(
        rootDir: File,
        url: String,
        bookId: String,
        sizeBytes: Long? = null,
        onProgress: suspend (bytesDone: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): DownloadResult {
        val book = bookRepository.getById(bookId)
            ?: return DownloadResult.Failure("Книга $bookId не найдена в библиотеке", retryable = false)
        val existing = book.location?.let(::File)
        if (existing != null && existing.exists()) {
            return DownloadResult.Success(existing) // уже скачана — идемпотентность
        }

        val dir = File(rootDir, BookDownloader.sanitizeFileName(bookId))
        var outcome = downloader.download(url, dir, bookId, sizeBytes, onProgress)

        // HTML вместо файла: ссылка устарела или нужен вход. Перерешаем ссылку, одна попытка.
        if (outcome is DownloadOutcome.HtmlPage) {
            val freshUrl = reResolveLink(bookId, url)
            if (freshUrl == null) {
                return DownloadResult.Failure(
                    "Каталог вернул страницу вместо файла для $url " +
                        "(нужен вход или доступ закрыт; новой ссылки каталог не дал)",
                    retryable = false,
                )
            }
            outcome = downloader.download(freshUrl, dir, bookId, sizeBytes, onProgress)
        }

        return when (outcome) {
            is DownloadOutcome.Success -> finish(outcome.file, bookId)
            is DownloadOutcome.HtmlPage -> DownloadResult.Failure(
                "Каталог вернул страницу вместо файла для $url (нужен вход или доступ закрыт)",
                retryable = false,
            )
            is DownloadOutcome.Failed -> DownloadResult.Failure(outcome.message, outcome.retryable)
        }
    }

    /**
     * Записывает путь и фактический формат в книгу. Если книгу удалили во время загрузки —
     * файл больше не нужен, удаляем его (best effort).
     */
    private suspend fun finish(file: File, bookId: String): DownloadResult {
        val current = bookRepository.getById(bookId)
        if (current == null) {
            file.delete()
            return DownloadResult.Success(file)
        }
        val actualFormat = BookFormat.fromExtension(file.name.substringAfterLast('.', ""))
        bookRepository.upsert(
            current.copy(
                location = file.absolutePath,
                format = if (actualFormat != BookFormat.UNKNOWN) actualFormat else current.format,
            ),
        )
        return DownloadResult.Success(file)
    }

    /** Просит у каталога новую ссылку для книги; bookId имеет вид "sourceId:externalId". */
    private suspend fun reResolveLink(bookId: String, oldUrl: String): String? {
        val sourceId = bookId.substringBefore(':', "")
        val externalId = bookId.substringAfter(':', "")
        if (sourceId.isEmpty() || externalId.isEmpty()) return null
        val links = runCatching { catalogRepository.downloadLinks(sourceId, externalId) }.getOrNull()
        return links?.firstOrNull { it.url.isNotBlank() && it.url != oldUrl }?.url
    }
}
