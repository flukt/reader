package dev.reader.core.domain.model

/**
 * Заметка к книге: цитата из текста ([quotedText]) и пользовательский комментарий ([text]).
 * Привязка — к книге и индексу главы (для перехода из списка заметок).
 */
data class Note(
    val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val quotedText: String,
    val text: String,
    val createdAtEpochMs: Long,
) {
    init {
        require(chapterIndex >= 0) { "chapterIndex must be non-negative, got $chapterIndex" }
        require(text.isNotBlank()) { "note text must not be blank" }
    }
}
