package dev.reader.core.domain.repo

import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.DownloadLink

/**
 * Порт поиска по онлайн-каталогам (flibusta, z-library, libgen).
 * Реализация — Go-слой через gomobile (см. catalog-go и docs/adr/0002-go-integration.md).
 */
interface CatalogRepository {
    /** Доступные источники каталогов. */
    suspend fun sources(): List<CatalogSource>

    /** Поиск по источнику; бросает исключение при сетевой ошибке. */
    suspend fun search(sourceId: String, query: String): List<CatalogSearchResult>

    /**
     * Поиск по авторам источника; бросает исключение при сетевой ошибке или если
     * источник не поддерживает поиск по авторам (например, zlibrary/libgen).
     */
    suspend fun searchAuthors(sourceId: String, query: String): List<CatalogAuthor>

    /** Список книг автора (парный к [searchAuthors]). */
    suspend fun authorBooks(sourceId: String, authorId: String): List<CatalogSearchResult>

    /** Ссылки скачивания для результата поиска. */
    suspend fun downloadLinks(sourceId: String, externalId: String): List<DownloadLink>
}