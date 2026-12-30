package dev.reader.core.domain.model

/** Источник онлайн-каталога (flibusta, z-library, libgen). */
data class CatalogSource(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
)