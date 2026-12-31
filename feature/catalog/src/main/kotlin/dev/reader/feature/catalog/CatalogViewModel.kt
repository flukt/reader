package dev.reader.feature.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.usecase.AddCatalogBookUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Режим поиска: по названию книги или по авторам. */
enum class SearchMode { BOOKS, AUTHORS }

data class CatalogUiState(
    val sources: List<CatalogSource> = emptyList(),
    val selectedSourceId: String? = null,
    val query: String = "",
    val searchMode: SearchMode = SearchMode.BOOKS,
    val results: List<CatalogSearchResult> = emptyList(),
    /** Авторы, найденные в режиме [SearchMode.AUTHORS]. */
    val authors: List<CatalogAuthor> = emptyList(),
    /** Открытый автор: его книги показываются вместо результатов поиска. */
    val selectedAuthor: CatalogAuthor? = null,
    val authorBooks: List<CatalogSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val error: String? = null,
    /** Ключи уже добавленных в библиотеку результатов ("sourceId:externalId"). */
    val addedKeys: Set<String> = emptySet(),
)

fun CatalogSearchResult.libraryKey(): String = "$sourceId:$externalId"

@HiltViewModel
class CatalogViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val addCatalogBookUseCase: AddCatalogBookUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CatalogUiState())
    val uiState: StateFlow<CatalogUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val sources = runCatching { catalogRepository.sources() }.getOrNull().orEmpty()
            _uiState.update {
                it.copy(
                    sources = sources,
                    selectedSourceId = sources.firstOrNull()?.id,
                    error = if (sources.isEmpty()) "Не удалось загрузить источники каталогов" else null,
                )
            }
        }
    }

    fun onSourceSelected(id: String) {
        _uiState.update {
            it.copy(
                selectedSourceId = id,
                results = emptyList(),
                authors = emptyList(),
                selectedAuthor = null,
                authorBooks = emptyList(),
                error = null,
            )
        }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    /** Переключение режима поиска сбрасывает предыдущую выдачу. */
    fun onSearchModeChange(mode: SearchMode) {
        if (mode == _uiState.value.searchMode) return
        _uiState.update {
            it.copy(
                searchMode = mode,
                results = emptyList(),
                authors = emptyList(),
                selectedAuthor = null,
                authorBooks = emptyList(),
                error = null,
            )
        }
    }

    fun search() {
        val state = _uiState.value
        val sourceId = state.selectedSourceId ?: return
        if (state.query.isBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, error = null) }
            try {
                when (state.searchMode) {
                    SearchMode.BOOKS -> {
                        val results = catalogRepository.search(sourceId, state.query)
                        _uiState.update {
                            it.copy(
                                isSearching = false,
                                results = results,
                                authors = emptyList(),
                                selectedAuthor = null,
                                authorBooks = emptyList(),
                            )
                        }
                    }
                    SearchMode.AUTHORS -> {
                        val authors = catalogRepository.searchAuthors(sourceId, state.query)
                        _uiState.update {
                            it.copy(
                                isSearching = false,
                                results = emptyList(),
                                authors = authors,
                                selectedAuthor = null,
                                authorBooks = emptyList(),
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSearching = false, error = e.message ?: "Ошибка поиска") }
            }
        }
    }

    /** Открывает список книг автора (заменяет выдачу поиска). */
    fun openAuthor(author: CatalogAuthor) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, error = null) }
            try {
                val books = catalogRepository.authorBooks(author.sourceId, author.externalId)
                _uiState.update { it.copy(isSearching = false, selectedAuthor = author, authorBooks = books) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSearching = false, error = e.message ?: "Не удалось загрузить книги автора") }
            }
        }
    }

    /** Возврат от книг автора к выдаче поиска по авторам. */
    fun closeAuthor() {
        _uiState.update { it.copy(selectedAuthor = null, authorBooks = emptyList()) }
    }

    /** Добавляет найденную книгу в библиотеку и ставит на скачивание. */
    fun addToLibrary(result: CatalogSearchResult) {
        viewModelScope.launch {
            try {
                addCatalogBookUseCase(result)
                _uiState.update { it.copy(addedKeys = it.addedKeys + result.libraryKey()) }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "Не удалось добавить книгу") }
            }
        }
    }
}