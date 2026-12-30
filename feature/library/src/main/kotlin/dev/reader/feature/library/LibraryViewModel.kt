package dev.reader.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.LibraryQuery
import dev.reader.core.domain.model.SortOrder
import dev.reader.core.domain.model.apply
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.usecase.ImportBookUseCase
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
    val books: List<Book> = emptyList(),
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val bookRepository: BookRepository,
    private val importBookUseCase: ImportBookUseCase,
) : ViewModel() {

    private val query = MutableStateFlow(LibraryQuery())

    val uiState: StateFlow<LibraryUiState> =
        combine(query, bookRepository.observeAll()) { q, books ->
            LibraryUiState(search = q.search, sort = q.sort, books = books.apply(q))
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

    fun deleteBook(id: String) {
        viewModelScope.launch { bookRepository.delete(id) }
    }

    /** Импорт книги, выбранной через SAF (внешний источник). */
    fun onImported(location: String, displayName: String) {
        viewModelScope.launch { importBookUseCase(location, displayName) }
    }
}