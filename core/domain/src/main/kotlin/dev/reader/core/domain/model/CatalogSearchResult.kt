package dev.reader.core.domain.model

/** Результат поиска в онлайн-каталоге. */
data class CatalogSearchResult(
    val sourceId: String,
    val externalId: String,
    val title: String,
    val author: String,
    val format: BookFormat,
    val sizeBytes: Long,
)