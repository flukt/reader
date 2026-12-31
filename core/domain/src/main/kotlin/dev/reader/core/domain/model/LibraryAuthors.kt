package dev.reader.core.domain.model

/** Строка авторов в библиотеке: имя и число книг этого автора. */
data class AuthorEntry(val name: String, val bookCount: Int)

/**
 * Группировка книг по авторам для списка «Авторы»: книга с несколькими авторами
 * попадает под каждого; счётчик — число книг автора. Сортировка по алфавиту
 * (регистронезависимо); книги без авторов в список не попадают.
 */
fun List<Book>.authorGroups(): List<AuthorEntry> =
    flatMap { book -> book.authors.map { author -> author to book.id } }
        .distinct()
        .groupBy({ (name, _) -> name }, { (_, id) -> id })
        .map { (name, ids) -> AuthorEntry(name, ids.size) }
        .sortedBy { it.name.lowercase() }