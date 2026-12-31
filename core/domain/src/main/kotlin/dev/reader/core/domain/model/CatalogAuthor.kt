package dev.reader.core.domain.model

/**
 * Автор каталога — результат поиска по авторам. Поддерживается не всеми источниками
 * (поиск по авторам есть у Flibusta); неподдерживаемый источник даёт ошибку поиска.
 */
data class CatalogAuthor(
    val sourceId: String,
    val externalId: String,
    val name: String,
    /** Количество книг автора; 0 если не указано в выдаче. */
    val bookCount: Int = 0,
)
