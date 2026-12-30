package dev.reader.core.domain.model

/** Порядок сортировки библиотеки. */
enum class SortOrder {
    AUTHOR_ASC,
    AUTHOR_DESC,
    TITLE_ASC,
    TITLE_DESC,
    ADDED_DESC,
    LAST_READ_DESC,
}