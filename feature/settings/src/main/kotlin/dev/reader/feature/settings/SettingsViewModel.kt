package dev.reader.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.core.designsystem.theme.ReaderThemeId
import dev.reader.core.domain.model.AppUpdateInfo
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.AppInstaller
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.SettingsRepository
import dev.reader.core.domain.repo.UpdateRepository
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
    /** Секция «Обновления»: идёт проверка / есть новая версия / идёт установка APK. */
    val updateChecking: Boolean = false,
    val updateAvailable: Boolean = false,
    val updateInstalling: Boolean = false,
    /** Сообщение под кнопкой обновлений: доступна/последняя версия или ошибка. */
    val updateMessage: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val catalogRepository: CatalogRepository,
    private val updateRepository: UpdateRepository,
    private val appInstaller: AppInstaller,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    /** Последний результат проверки — нужен URL APK для установки. */
    private var lastUpdateInfo: AppUpdateInfo? = null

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

    // ---------- обновления приложения ----------

    /** Проверка релизов GitHub: есть ли версия новее установленной. */
    fun onCheckUpdates() {
        viewModelScope.launch {
            _uiState.update { it.copy(updateChecking = true, updateMessage = null) }
            try {
                val info = updateRepository.checkForUpdate()
                lastUpdateInfo = info
                _uiState.update {
                    it.copy(
                        updateChecking = false,
                        updateAvailable = info.updateAvailable,
                        updateMessage = when {
                            !info.updateAvailable -> "Установлена последняя версия"
                            info.apkUrl == null -> "Вышла версия ${info.latestVersion}, но APK в релизе нет"
                            else -> "Доступна версия ${info.latestVersion}"
                        },
                    )
                }
            } catch (e: Exception) {
                // Сеть/GitHub недоступны — сообщение под кнопкой, экран не роняем.
                lastUpdateInfo = null
                _uiState.update {
                    it.copy(updateChecking = false, updateAvailable = false, updateMessage = "Не удалось проверить обновления")
                }
            }
        }
    }

    /** Скачать APK последней проверки и запустить системный установщик. */
    fun onInstallUpdate() {
        val apkUrl = lastUpdateInfo?.apkUrl ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(updateInstalling = true) }
            try {
                appInstaller.install(apkUrl)
                _uiState.update { it.copy(updateInstalling = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(updateInstalling = false, updateMessage = "Не удалось установить обновление") }
            }
        }
    }
}