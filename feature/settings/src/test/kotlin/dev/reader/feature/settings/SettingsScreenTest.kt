package dev.reader.feature.settings

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.reader.core.domain.model.AppUpdateInfo
import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.AppInstaller
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.SettingsRepository
import dev.reader.core.domain.repo.UpdateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * UI-тесты экрана настроек под Robolectric (JVM, внутри Docker-гейта): экран
 * рендерится с реальным VM на фейках — проверяется связка «экран → VM → репозиторий»
 * для тем, шрифта, URL каталогов и секции ИИ (этап 9.5).
 *
 * Фейки продублированы из [SettingsViewModelTest] (там они приватные).
 */
@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---------- фейки ----------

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

    private class FakeUpdateRepository(
        private val info: AppUpdateInfo? = null,
        private val failure: Exception? = null,
    ) : UpdateRepository {
        override suspend fun checkForUpdate(): AppUpdateInfo {
            failure?.let { throw it }
            return requireNotNull(info) { "FakeUpdateRepository: результат не задан" }
        }
    }

    private class FakeAppInstaller : AppInstaller {
        val installed = mutableListOf<String>()
        override suspend fun install(apkUrl: String) {
            installed += apkUrl
        }
    }

    private val flibusta = CatalogSource("flibusta", "Flibusta", "https://flibusta.site")
    private val zlibrary = CatalogSource("zlibrary", "Z-Library", "https://z-library.sk")

    private lateinit var settingsRepo: FakeSettingsRepository

    // ---------- тесты ----------

    @Test
    fun `reading section shows themes font and scale`() {
        setScreen()

        composeRule.onNodeWithText("Чтение").assertIsDisplayed()
        composeRule.onNodeWithText("Светлая").assertIsDisplayed() // первая тема списка
        composeRule.onNodeWithText("Шрифт").assertIsDisplayed()
        composeRule.onNodeWithText("JetBrainsMono Nerd Font").assertIsDisplayed()
        composeRule.onNodeWithText("Размер текста: 100%").assertIsDisplayed()
    }

    @Test
    fun `theme selection updates settings`() {
        setScreen()

        // Вторая тема списка видна без прокрутки (LazyRow, ширина экрана 320px).
        composeRule.onNodeWithText("Тёмная").performClick()

        assertEquals("dark", settingsRepo.current.themeId)
        // Галочка выбора ровно одна: выделение переехало к «Тёмная».
        assertEquals(
            1,
            composeRule.onAllNodesWithContentDescription("Выбрана").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun `font menu changes font`() {
        setScreen()

        // Кнопка текущего шрифта → выпадающий список BundledFonts → выбор.
        composeRule.onNodeWithText("JetBrainsMono Nerd Font").performClick()
        composeRule.onNodeWithText("PT Serif").performClick()

        assertEquals("pt_serif", settingsRepo.current.fontFamilyId)
        composeRule.onNodeWithText("PT Serif").assertIsDisplayed() // кнопка обновилась
    }

    @Test
    fun `catalog url override appears and reset clears it`() {
        setScreen()

        // Два источника → два поля с одной подписью; [0] — поле Flibusta.
        composeRule.onAllNodesWithText("Базовый URL (пусто — по умолчанию)")[0]
            .performTextInput("https://mirror.example")

        assertEquals(mapOf("flibusta" to "https://mirror.example"), settingsRepo.current.catalogBaseUrls)

        // Переопределение непустое → появилась кнопка «Сбросить»; сброс очищает URL.
        composeRule.onNodeWithText("Сбросить").performClick()

        assertEquals(emptyMap<String, String>(), settingsRepo.current.catalogBaseUrls)
        composeRule.onNodeWithText("Сбросить").assertDoesNotExist()
    }

    @Test
    fun `sources failure shows error without crash`() {
        setScreen(sourcesFailure = IllegalStateException("Go-слой недоступен"))

        // Ошибка каталога показана текстом, список источников не рендерится.
        composeRule.onNodeWithText("Go-слой недоступен").assertIsDisplayed()
        composeRule.onNodeWithText("Flibusta").assertDoesNotExist()
    }

    @Test
    fun `ai section hidden when unavailable`() {
        setScreen(aiAvailable = false)

        composeRule.onNodeWithText("ИИ-ассистент").assertDoesNotExist()
    }

    @Test
    fun `ai toggle and translation language update settings`() {
        setScreen(aiAvailable = true)

        // Секция ИИ внизу прокручиваемой колонки: прокрутка к переключателю.
        composeRule
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .performScrollTo()
            .performClick()
        assertEquals(true, settingsRepo.current.aiEnabled)

        // Язык перевода: «Русский» → меню → «English».
        composeRule.onNodeWithText("Язык перевода").performScrollTo()
        composeRule.onNodeWithText("Русский").performClick()
        composeRule.onNodeWithText("English").performClick()

        assertEquals("en", settingsRepo.current.translationTargetLanguage)
    }

    // ---------- обновления приложения ----------

    @Test
    fun `updates section shows check button initially`() {
        setScreen()

        // Секция внизу прокручиваемой колонки: прокрутка к кнопке перед проверкой.
        composeRule.onNodeWithText("Проверить обновления").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `newer release turns button into update and shows version message`() {
        setScreen(updateInfo = AppUpdateInfo(true, "v0.0.2", "https://example.com/app.apk"))

        composeRule.onNodeWithText("Проверить обновления").performScrollTo().performClick()

        // Кнопка стала «Обновить», под ней — сообщение с версией.
        composeRule.onNodeWithText("Обновить").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Доступна версия v0.0.2").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `no update shows latest version message under button`() {
        setScreen(updateInfo = AppUpdateInfo(false, "v0.0.1", null))

        composeRule.onNodeWithText("Проверить обновления").performScrollTo().performClick()

        composeRule.onNodeWithText("Установлена последняя версия").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `update check failure shows error message`() {
        setScreen(updateFailure = IllegalStateException("network"))

        composeRule.onNodeWithText("Проверить обновления").performScrollTo().performClick()

        composeRule.onNodeWithText("Не удалось проверить обновления").performScrollTo().assertIsDisplayed()
    }

    // ---------- настройка экрана ----------

    private fun setScreen(
        settings: ReaderSettings = ReaderSettings(),
        sources: List<CatalogSource> = listOf(flibusta, zlibrary),
        sourcesFailure: Exception? = null,
        aiAvailable: Boolean = false,
        updateInfo: AppUpdateInfo? = null,
        updateFailure: Exception? = null,
    ) {
        settingsRepo = FakeSettingsRepository(settings)
        val viewModel = SettingsViewModel(
            settingsRepo,
            FakeCatalogRepository(sources, sourcesFailure),
            FakeUpdateRepository(updateInfo, updateFailure),
            FakeAppInstaller(),
        )
        composeRule.setContent {
            SettingsScreen(aiAvailable = aiAvailable, viewModel = viewModel)
        }
        composeRule.waitForIdle()
    }
}
