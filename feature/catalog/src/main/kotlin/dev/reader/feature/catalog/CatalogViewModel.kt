package dev.reader.feature.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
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

data class CatalogUiState(
    val sources: List<CatalogSource> = emptyList(),
    val selectedSourceId: String? = null,
    val query: String = "",
    val results: List<CatalogSearchResult> = emptyList(),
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
        _uiState.update { it.copy(selectedSourceId = id, results = emptyList(), error = null) }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun search() {
        val state = _uiState.value
        val sourceId = state.selectedSourceId ?: return
        if (state.query.isBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, error = null) }
            try {
                val results = catalogRepository.search(sourceId, state.query)
                _uiState.update { it.copy(isSearching = false, results = results) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSearching = false, error = e.message ?: "Ошибка поиска") }
            }
        }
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