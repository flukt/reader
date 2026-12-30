package dev.reader.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import javax.inject.Inject
import javax.inject.Singleton

private val THEME_KEY = stringPreferencesKey("theme_id")
private val FONT_FAMILY_KEY = stringPreferencesKey("font_family_id")
private val FONT_SCALE_KEY = floatPreferencesKey("font_scale")
private val AI_ENABLED_KEY = booleanPreferencesKey("ai_enabled")
private val AI_LOCAL_MODEL_PATH_KEY = stringPreferencesKey("ai_local_model_path")
private val AI_REMOTE_BASE_URL_KEY = stringPreferencesKey("ai_remote_base_url")
private val TRANSLATION_TARGET_LANGUAGE_KEY = stringPreferencesKey("translation_target_language")
private val CATALOG_BASE_URLS_KEY = stringPreferencesKey("catalog_base_urls")

/** Сериализация overrides URL каталогов: DataStore не имеет map-ключей — храним JSON. */
private val catalogUrlsSerializer = MapSerializer(String.serializer(), String.serializer())

private fun parseCatalogBaseUrls(json: String?): Map<String, String> {
    if (json.isNullOrBlank()) return emptyMap()
    // Битый JSON (старая версия/повреждение) — пустые overrides, импорт не должен падать.
    return runCatching { Json.decodeFromString(catalogUrlsSerializer, json) }.getOrNull().orEmpty()
}

/** Значения по умолчанию — зеркало дефолтов [ReaderSettings]. */
private fun Preferences.toSettings(): ReaderSettings = ReaderSettings(
    themeId = this[THEME_KEY] ?: "light",
    fontFamilyId = this[FONT_FAMILY_KEY] ?: "jetbrains_mono_nerd",
    fontScale = this[FONT_SCALE_KEY] ?: 1.0f,
    aiEnabled = this[AI_ENABLED_KEY] ?: false,
    aiLocalModelPath = this[AI_LOCAL_MODEL_PATH_KEY],
    aiRemoteBaseUrl = this[AI_REMOTE_BASE_URL_KEY],
    translationTargetLanguage = this[TRANSLATION_TARGET_LANGUAGE_KEY] ?: "ru",
    catalogBaseUrls = parseCatalogBaseUrls(this[CATALOG_BASE_URLS_KEY]),
)

@Singleton
class DataStoreSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val settings: Flow<ReaderSettings> = dataStore.data.map { it.toSettings() }

    override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
        dataStore.edit { prefs ->
            val updated = transform(prefs.toSettings())
            prefs[THEME_KEY] = updated.themeId
            prefs[FONT_FAMILY_KEY] = updated.fontFamilyId
            prefs[FONT_SCALE_KEY] = updated.fontScale
            prefs[AI_ENABLED_KEY] = updated.aiEnabled
            // Локальные val: smart cast свойства из другого модуля K2 не допускает.
            val localPath = updated.aiLocalModelPath
            if (localPath != null) {
                prefs[AI_LOCAL_MODEL_PATH_KEY] = localPath
            } else {
                prefs.remove(AI_LOCAL_MODEL_PATH_KEY)
            }
            val remoteUrl = updated.aiRemoteBaseUrl
            if (remoteUrl != null) {
                prefs[AI_REMOTE_BASE_URL_KEY] = remoteUrl
            } else {
                prefs.remove(AI_REMOTE_BASE_URL_KEY)
            }
            prefs[TRANSLATION_TARGET_LANGUAGE_KEY] = updated.translationTargetLanguage
            val baseUrls = updated.catalogBaseUrls
            if (baseUrls.isNotEmpty()) {
                prefs[CATALOG_BASE_URLS_KEY] = Json.encodeToString(catalogUrlsSerializer, baseUrls)
            } else {
                prefs.remove(CATALOG_BASE_URLS_KEY)
            }
        }
    }
}