package dev.reader.core.domain.model

/**
 * Фильтрация и сортировка библиотеки — чистые функции,
 * применяемые к списку книг (логика намеренно вне SQL, чтобы покрыть тестами без эмулятора).
 */

/** Оставляет книги, подходящие под поисковую строку (по названию и авторам, регистронезависимо). */
fun List<Book>.filteredBy(search: String): List<Book> {
    val q = search.trim().lowercase()
    if (q.isEmpty()) return this
    return filter { book ->
        book.title.lowercase().contains(q) ||
            book.authors.any { it.lowercase().contains(q) }
    }
}

/** Сортирует книги по заданному порядку. */
fun List<Book>.sortedBy(order: SortOrder): List<Book> = when (order) {
    SortOrder.AUTHOR_ASC -> sortedBy { it.primaryAuthor.lowercase() }
    SortOrder.AUTHOR_DESC -> sortedByDescending { it.primaryAuthor.lowercase() }
    SortOrder.TITLE_ASC -> sortedBy { it.title.lowercase() }
    SortOrder.TITLE_DESC -> sortedByDescending { it.title.lowercase() }
    SortOrder.ADDED_DESC -> sortedByDescending { it.addedAtEpochMs }
    SortOrder.LAST_READ_DESC -> sortedByDescending { it.lastOpenedAtEpochMs ?: 0L }
}

/** Полный конвейер запроса к библиотеке. */
fun List<Book>.apply(query: LibraryQuery): List<Book> = filteredBy(query.search).sortedBy(query.sort)