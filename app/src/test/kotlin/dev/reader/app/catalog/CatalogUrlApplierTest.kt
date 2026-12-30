package dev.reader.app.catalog

import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogUrlApplierTest {

    private class FakeSettingsRepository(initial: ReaderSettings = ReaderSettings()) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<ReaderSettings> = state
        override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
            state.value = transform(state.value)
        }
    }

    private class RecordingConfigurer : CatalogConfigurer {
        val calls = mutableListOf<Pair<String, String>>()
        override fun configure(sourceId: String, baseUrl: String) {
            calls += sourceId to baseUrl
        }
    }

    @Test
    fun `first apply configures all overrides`() = runTest {
        val settings = FakeSettingsRepository(
            ReaderSettings(catalogBaseUrls = mapOf("flibusta" to "https://mirror.example", "zlibrary" to "https://z.example")),
        )
        val configurer = RecordingConfigurer()
        val applier = CatalogUrlApplier(settings, configurer)

        applier.applyIfNeeded()

        assertEquals(
            listOf("flibusta" to "https://mirror.example", "zlibrary" to "https://z.example"),
            configurer.calls.sortedBy { it.first },
        )
    }

    @Test
    fun `repeat apply without changes is a no-op`() = runTest {
        val settings = FakeSettingsRepository(ReaderSettings(catalogBaseUrls = mapOf("flibusta" to "https://mirror.example")))
        val configurer = RecordingConfigurer()
        val applier = CatalogUrlApplier(settings, configurer)

        applier.applyIfNeeded()
        applier.applyIfNeeded()

        assertEquals(1, configurer.calls.size)
    }

    @Test
    fun `changed value is reconfigured`() = runTest {
        val settings = FakeSettingsRepository(ReaderSettings(catalogBaseUrls = mapOf("flibusta" to "https://old.example")))
        val configurer = RecordingConfigurer()
        val applier = CatalogUrlApplier(settings, configurer)

        applier.applyIfNeeded()
        settings.update { it.copy(catalogBaseUrls = mapOf("flibusta" to "https://new.example")) }
        applier.applyIfNeeded()

        assertEquals(
            listOf("flibusta" to "https://old.example", "flibusta" to "https://new.example"),
            configurer.calls,
        )
    }

    @Test
    fun `removed override resets source to default`() = runTest {
        val settings = FakeSettingsRepository(ReaderSettings(catalogBaseUrls = mapOf("flibusta" to "https://mirror.example")))
        val configurer = RecordingConfigurer()
        val applier = CatalogUrlApplier(settings, configurer)

        applier.applyIfNeeded()
        settings.update { it.copy(catalogBaseUrls = emptyMap()) }
        applier.applyIfNeeded()

        // Пустая строка — сброс к значению по умолчанию источника (семантика Go-слоя).
        assertEquals(listOf("flibusta" to "https://mirror.example", "flibusta" to ""), configurer.calls)
    }

    @Test
    fun `empty overrides never call configurer`() = runTest {
        val configurer = RecordingConfigurer()
        val applier = CatalogUrlApplier(FakeSettingsRepository(), configurer)

        applier.applyIfNeeded()

        assertEquals(emptyList<Pair<String, String>>(), configurer.calls)
    }
}