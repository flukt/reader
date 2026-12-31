package dev.reader.feature.settings

import dev.reader.core.designsystem.theme.ReaderThemeId
import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SettingsViewModelTest {

    private class FakeSettingsRepository(initial: ReaderSettings = ReaderSettings()) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<ReaderSettings> = state
        val current: ReaderSettings get() = state.value
        override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
            state.value = transform(state.value)
        }
    }

    private class FakeCatalogRepository(
        private val sources: List<CatalogSource> = emptyList(),
        private val failure: Exception? = null,
    ) : CatalogRepository {
        override suspend fun sources(): List<CatalogSource> {
            failure?.let { throw it }
            return sources
        }

        override suspend fun search(sourceId: String, query: String): List<CatalogSearchResult> = emptyList()

        override suspend fun searchAuthors(sourceId: String, query: String): List<CatalogAuthor> = emptyList()

        override suspend fun authorBooks(sourceId: String, authorId: String): List<CatalogSearchResult> = emptyList()

        override suspend fun downloadLinks(sourceId: String, externalId: String): List<DownloadLink> = emptyList()
    }

    private val flibusta = CatalogSource("flibusta", "Flibusta", "https://flibusta.site")
    private val zlibrary = CatalogSource("zlibrary", "Z-Library", "https://z-library.sk")

    private lateinit var settingsRepo: FakeSettingsRepository

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        settingsRepo = FakeSettingsRepository()
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(
        settings: ReaderSettings = ReaderSettings(),
        sources: List<CatalogSource> = listOf(flibusta, zlibrary),
        sourcesFailure: Exception? = null,
    ): SettingsViewModel {
        settingsRepo = FakeSettingsRepository(settings)
        return SettingsViewModel(settingsRepo, FakeCatalogRepository(sources, sourcesFailure))
    }

    @Test
    fun `initial state reflects settings and loaded sources`() = runTest {
        val vm = newViewModel(ReaderSettings(themeId = "tokyo-night"))

        assertEquals("tokyo-night", vm.uiState.value.settings.themeId)
        assertEquals(listOf(flibusta, zlibrary), vm.uiState.value.catalogSources)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `theme change stores storage key`() = runTest {
        val vm = newViewModel()

        vm.onThemeChange(ReaderThemeId.TOKYO_NIGHT)

        assertEquals("tokyo-night", settingsRepo.current.themeId)
    }

    @Test
    fun `font change updates settings`() = runTest {
        val vm = newViewModel()

        vm.onFontChange("pt_serif")

        assertEquals("pt_serif", vm.uiState.value.settings.fontFamilyId)
    }

    @Test
    fun `font scale change updates settings and non-positive is ignored`() = runTest {
        val vm = newViewModel()

        vm.onFontScaleChange(1.5f)
        assertEquals(1.5f, vm.uiState.value.settings.fontScale)

        vm.onFontScaleChange(0f)
        assertEquals("неположительный масштаб игнорируется", 1.5f, vm.uiState.value.settings.fontScale)
    }

    @Test
    fun `catalog url change adds override and blank removes it`() = runTest {
        val vm = newViewModel()

        vm.onCatalogUrlChange("flibusta", " https://mirror.example ")
        assertEquals(mapOf("flibusta" to "https://mirror.example"), vm.uiState.value.settings.catalogBaseUrls)

        // Пустая строка — удаление переопределения (сброс к дефолту источника).
        vm.onCatalogUrlChange("flibusta", "")
        assertEquals(emptyMap<String, String>(), vm.uiState.value.settings.catalogBaseUrls)
    }

    @Test
    fun `catalog url reset removes override`() = runTest {
        val vm = newViewModel(ReaderSettings(catalogBaseUrls = mapOf("zlibrary" to "https://z.example")))

        vm.onCatalogUrlReset("zlibrary")

        assertEquals(emptyMap<String, String>(), vm.uiState.value.settings.catalogBaseUrls)
    }

    @Test
    fun `ai toggle and remote url round-trip`() = runTest {
        val vm = newViewModel()

        vm.onAiEnabledChange(true)
        assertEquals(true, vm.uiState.value.settings.aiEnabled)

        vm.onAiRemoteBaseUrlChange("http://localhost:11434/v1")
        assertEquals("http://localhost:11434/v1", vm.uiState.value.settings.aiRemoteBaseUrl)

        // Пустая строка — null (значение по умолчанию провайдера).
        vm.onAiRemoteBaseUrlChange("  ")
        assertNull(vm.uiState.value.settings.aiRemoteBaseUrl)
    }

    @Test
    fun `translation language round-trip with ru default`() = runTest {
        val vm = newViewModel()
        assertEquals("ru", vm.uiState.value.settings.translationTargetLanguage)

        vm.onTranslationLanguageChange("en")
        assertEquals("en", vm.uiState.value.settings.translationTargetLanguage)
    }

    @Test
    fun `sources failure surfaces as error without crash`() = runTest {
        val vm = newViewModel(sourcesFailure = IllegalStateException("Go-слой недоступен"))

        assertEquals("Go-слой недоступен", vm.uiState.value.error)
        assertEquals(emptyList<CatalogSource>(), vm.uiState.value.catalogSources)
    }
}