package dev.reader.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.core.domain.model.AuthorEntry
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.model.LibraryQuery
import dev.reader.core.domain.model.SortOrder
import dev.reader.core.domain.model.apply
import dev.reader.core.domain.model.authorGroups
import dev.reader.core.domain.model.sortedBy
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.DownloadManager
import dev.reader.core.domain.usecase.ImportBookUseCase
import dev.reader.core.domain.usecase.StartDownloadUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    val search: String = "",
    val sort: SortOrder = SortOrder.ADDED_DESC,
    /** Плоский список книг (поиск по названию/автору + сортировка). */
    val books: List<Book> = emptyList(),
    /** Открытый автор: null — основной список авторов, иначе — книги автора. */
    val selectedAuthor: String? = null,
    /** Строки авторов для основного списка (алфавит). */
    val authors: List<AuthorEntry> = emptyList(),
    /** Книги открытого автора (сортировка запроса). */
    val authorBooks: List<Book> = emptyList(),
    /** Избранные книги (секция наверху основного списка). */
    val favorites: List<Book> = emptyList(),
    /** Состояния загрузок по bookId (наблюдение за работами загрузки). */
    val downloadStates: Map<String, DownloadState> = emptyMap(),
    /** Книга с открытым диалогом ошибки загрузки; null — диалог закрыт. */
    val errorDialogBookId: String? = null,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val bookRepository: BookRepository,
    private val importBookUseCase: ImportBookUseCase,
    downloadManager: DownloadManager,
    private val startDownloadUseCase: StartDownloadUseCase,
) : ViewModel() {

    private val query = MutableStateFlow(LibraryQuery())
    private val errorDialogBookId = MutableStateFlow<String?>(null)
    private val selectedAuthor = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LibraryUiState> =
        combine(
            query,
            bookRepository.observeAll(),
            downloadManager.observeStates(),
            errorDialogBookId,
            selectedAuthor,
        ) { q, books, states, dialogId, author ->
            val filtered = books.apply(q)
            LibraryUiState(
                search = q.search,
                sort = q.sort,
                books = filtered,
                selectedAuthor = author,
                authors = books.authorGroups(),
                authorBooks = if (author != null) filtered.filter { author in it.authors } else emptyList(),
                favorites = books.filter { it.isFavorite }.sortedBy(q.sort),
                downloadStates = states,
                errorDialogBookId = dialogId,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = LibraryUiState(),
        )

    fun onSearchChange(value: String) {
        query.update { it.copy(search = value) }
    }

    fun onSortChange(order: SortOrder) {
        query.update { it.copy(sort = order) }
    }

    /** Тап по строке автора: список книг этого автора. */
    fun onAuthorClick(name: String) {
        selectedAuthor.value = name
    }

    /** Возврат из книг автора к списку авторов. */
    fun onBackToAuthors() {
        selectedAuthor.value = null
    }

    /** Звезда на карточке: переключение книги в избранном/из избранного. */
    fun onToggleFavorite(book: Book) {
        viewModelScope.launch { bookRepository.setFavorite(book.id, !book.isFavorite) }
    }

    fun deleteBook(id: String) {
        viewModelScope.launch { bookRepository.delete(id) }
    }

    /** Импорт книги, выбранной через SAF (внешний источник). */
    fun onImported(location: String, displayName: String) {
        viewModelScope.launch { importBookUseCase(location, displayName) }
    }

    /**
     * Кнопка загрузки на карточке: запуск/повтор загрузки по сохранённому URL.
     * Повторный запуск снимает диалог ошибки; иконка ошибки исчезает сама —
     * состояние работы меняется на RUNNING и наблюдатель отдаёт его экрану.
     */
    fun onDownloadClick(book: Book) {
        errorDialogBookId.value = null
        viewModelScope.launch { startDownloadUseCase(book.id) }
    }

    /** Тап по иконке ошибки загрузки: диалог с текстом ошибки книги. */
    fun onDownloadErrorClick(bookId: String) {
        errorDialogBookId.value = bookId
    }

    fun onDismissErrorDialog() {
        errorDialogBookId.value = null
    }
}
