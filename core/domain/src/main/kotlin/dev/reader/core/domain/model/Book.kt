package dev.reader.core.domain.model

/** Книга в библиотеке пользователя. */
data class Book(
    val id: String,
    val title: String,
    val authors: List<String>,
    val format: BookFormat,
    /** Путь к файлу или content-URI; null — книга ещё не скачана. */
    val location: String?,
    val addedAtEpochMs: Long,
    val lastOpenedAtEpochMs: Long? = null,
    val progressPercent: Int = 0,
    /** URL загрузки из каталога; нужен для повторной постановки загрузки (retry). */
    val downloadUrl: String? = null,
    /** Размер файла из каталога (байты); 0 — неизвестен. */
    val downloadSizeBytes: Long = 0,
    /** Книга в избранном (секция «Избранное» наверху библиотеки). */
    val isFavorite: Boolean = false,
) {
    init {
        require(progressPercent in 0..100) { "progressPercent must be in 0..100, got $progressPercent" }
    }

    /** Первое имя автора для сортировки и отображения. */
    val primaryAuthor: String
        get() = authors.firstOrNull().orEmpty()
}