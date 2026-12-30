package dev.reader.core.domain.metadata

/** Метаданные книги, извлечённые из файла при импорте (название/авторы). */
data class BookMetadata(
    val title: String,
    val authors: List<String> = emptyList(),
)