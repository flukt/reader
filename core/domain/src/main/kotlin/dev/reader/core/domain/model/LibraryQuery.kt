package dev.reader.core.domain.model

/** Запрос к библиотеке: поисковая строка + порядок сортировки. */
data class LibraryQuery(
    val search: String = "",
    val sort: SortOrder = SortOrder.ADDED_DESC,
)