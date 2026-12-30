package dev.reader.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.core.designsystem.theme.ReaderThemeId
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: ReaderSettings = ReaderSettings(),
    /** Источники каталогов (для секции «Каталоги»: id + дефолтный URL). */
    val catalogSources: List<CatalogSource> = emptyList(),
    val isLoadingSources: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val catalogRepository: CatalogRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        loadCatalogSources()
    }

    private fun loadCatalogSources() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSources = true, error = null) }
            try {
                val sources = catalogRepository.sources()
                _uiState.update { it.copy(catalogSources = sources, isLoadingSources = false) }
            } catch (e: Exception) {
                // Ошибка каталога не роняет экран настроек — показываем сообщение.
                _uiState.update {
                    it.copy(isLoadingSources = false, error = e.message ?: "Не удалось загрузить источники каталогов")
                }
            }
        }
    }

    fun onThemeChange(themeId: ReaderThemeId) {
        updateSettings { it.copy(themeId = themeId.storageKey) }
    }

    fun onFontChange(fontFamilyId: String) {
        updateSettings { it.copy(fontFamilyId = fontFamilyId) }
    }

    fun onFontScaleChange(scale: Float) {
        if (scale > 0f) updateSettings { it.copy(fontScale = scale) }
    }

    /** Переопределение базового URL источника; пустая строка — сброс к дефолту. */
    fun onCatalogUrlChange(sourceId: String, url: String) {
        updateSettings { settings ->
            val trimmed = url.trim()
            val urls = if (trimmed.isEmpty()) {
                settings.catalogBaseUrls - sourceId
            } else {
                settings.catalogBaseUrls + (sourceId to trimmed)
            }
            settings.copy(catalogBaseUrls = urls)
        }
    }

    fun onCatalogUrlReset(sourceId: String) = onCatalogUrlChange(sourceId, "")

    fun onAiEnabledChange(enabled: Boolean) {
        updateSettings { it.copy(aiEnabled = enabled) }
    }

    /** Базовый URL удалённого эндпоинта; пустая строка — null (использовать дефолт провайдера). */
    fun onAiRemoteBaseUrlChange(url: String) {
        val trimmed = url.trim()
        updateSettings { it.copy(aiRemoteBaseUrl = trimmed.ifEmpty { null }) }
    }

    /** Целевой язык перевода (text-to-text); исходный определяет LLM по контексту. */
    fun onTranslationLanguageChange(languageCode: String) {
        updateSettings { it.copy(translationTargetLanguage = languageCode) }
    }

    private fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }
}