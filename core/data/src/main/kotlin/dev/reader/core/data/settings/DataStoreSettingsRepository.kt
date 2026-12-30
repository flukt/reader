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
import javax.inject.Inject
import javax.inject.Singleton

private val THEME_KEY = stringPreferencesKey("theme_id")
private val FONT_FAMILY_KEY = stringPreferencesKey("font_family_id")
private val FONT_SCALE_KEY = floatPreferencesKey("font_scale")
private val AI_ENABLED_KEY = booleanPreferencesKey("ai_enabled")
private val AI_LOCAL_MODEL_PATH_KEY = stringPreferencesKey("ai_local_model_path")
private val AI_REMOTE_BASE_URL_KEY = stringPreferencesKey("ai_remote_base_url")

@Singleton
class DataStoreSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val settings: Flow<ReaderSettings> = dataStore.data.map { prefs ->
        ReaderSettings(
            themeId = prefs[THEME_KEY] ?: "light",
            fontFamilyId = prefs[FONT_FAMILY_KEY] ?: "pt_serif",
            fontScale = prefs[FONT_SCALE_KEY] ?: 1.0f,
            aiEnabled = prefs[AI_ENABLED_KEY] ?: false,
            aiLocalModelPath = prefs[AI_LOCAL_MODEL_PATH_KEY],
            aiRemoteBaseUrl = prefs[AI_REMOTE_BASE_URL_KEY],
        )
    }

    override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
        dataStore.edit { prefs ->
            val current = ReaderSettings(
                themeId = prefs[THEME_KEY] ?: "light",
                fontFamilyId = prefs[FONT_FAMILY_KEY] ?: "pt_serif",
                fontScale = prefs[FONT_SCALE_KEY] ?: 1.0f,
                aiEnabled = prefs[AI_ENABLED_KEY] ?: false,
                aiLocalModelPath = prefs[AI_LOCAL_MODEL_PATH_KEY],
                aiRemoteBaseUrl = prefs[AI_REMOTE_BASE_URL_KEY],
            )
            val updated = transform(current)
            prefs[THEME_KEY] = updated.themeId
            prefs[FONT_FAMILY_KEY] = updated.fontFamilyId
            prefs[FONT_SCALE_KEY] = updated.fontScale
            prefs[AI_ENABLED_KEY] = updated.aiEnabled
            if (updated.aiLocalModelPath != null) {
                prefs[AI_LOCAL_MODEL_PATH_KEY] = updated.aiLocalModelPath
            } else {
                prefs.remove(AI_LOCAL_MODEL_PATH_KEY)
            }
            if (updated.aiRemoteBaseUrl != null) {
                prefs[AI_REMOTE_BASE_URL_KEY] = updated.aiRemoteBaseUrl
            } else {
                prefs.remove(AI_REMOTE_BASE_URL_KEY)
            }
        }
    }
}