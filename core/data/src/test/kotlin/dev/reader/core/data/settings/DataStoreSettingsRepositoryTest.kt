package dev.reader.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.cash.turbine.test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DataStoreSettingsRepositoryTest {

    /** In-memory DataStore: edit-блоки применяются к текущему состоянию. */
    private class FakeDataStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)

        override val data: Flow<Preferences> = state

        override suspend fun updateData(block: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = block(state.value)
            state.value = updated
            return updated
        }
    }

    @Test
    fun `defaults match ReaderSettings`() = runTest {
        val repo = DataStoreSettingsRepository(FakeDataStore())
        repo.settings.test {
            val settings = awaitItem()
            assertEquals("light", settings.themeId)
            assertEquals("jetbrains_mono_nerd", settings.fontFamilyId) // основной шрифт по умолчанию
            assertEquals(1.0f, settings.fontScale)
            assertEquals(false, settings.aiEnabled)
            assertEquals("ru", settings.translationTargetLanguage) // целевой язык перевода по умолчанию
            assertEquals(emptyMap<String, String>(), settings.catalogBaseUrls)
        }
    }

    @Test
    fun `update round-trips reading and ai fields`() = runTest {
        val repo = DataStoreSettingsRepository(FakeDataStore())
        repo.update {
            it.copy(
                themeId = "tokyo-night",
                fontFamilyId = "pt_serif",
                fontScale = 1.25f,
                aiEnabled = true,
                aiRemoteBaseUrl = "http://localhost:11434/v1",
                translationTargetLanguage = "en",
            )
        }
        repo.settings.test {
            val settings = awaitItem()
            assertEquals("tokyo-night", settings.themeId)
            assertEquals("pt_serif", settings.fontFamilyId)
            assertEquals(1.25f, settings.fontScale)
            assertEquals(true, settings.aiEnabled)
            assertEquals("http://localhost:11434/v1", settings.aiRemoteBaseUrl)
            assertEquals("en", settings.translationTargetLanguage)
        }
    }

    @Test
    fun `nullable ai fields are removed when null`() = runTest {
        val repo = DataStoreSettingsRepository(FakeDataStore())
        repo.update { it.copy(aiLocalModelPath = "/path/model.gguf", aiRemoteBaseUrl = "http://x/v1") }
        repo.update { it.copy(aiLocalModelPath = null, aiRemoteBaseUrl = null) }
        repo.settings.test {
            val settings = awaitItem()
            assertEquals(null, settings.aiLocalModelPath)
            assertEquals(null, settings.aiRemoteBaseUrl)
        }
    }

    @Test
    fun `catalog base urls round-trip and clear`() = runTest {
        val repo = DataStoreSettingsRepository(FakeDataStore())
        repo.update { it.copy(catalogBaseUrls = mapOf("flibusta" to "https://mirror.example", "zlibrary" to "")) }
        repo.settings.test {
            val settings = awaitItem()
            assertEquals(mapOf("flibusta" to "https://mirror.example", "zlibrary" to ""), settings.catalogBaseUrls)
        }
        // Пустая карта — ключ удаляется из хранилища.
        repo.update { it.copy(catalogBaseUrls = emptyMap()) }
        repo.settings.test {
            assertEquals(emptyMap<String, String>(), awaitItem().catalogBaseUrls)
        }
    }
}