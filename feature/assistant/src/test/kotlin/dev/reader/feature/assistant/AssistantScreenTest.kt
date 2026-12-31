package dev.reader.feature.assistant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.LlmRequest
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * UI-тесты экрана ИИ-ассистента под Robolectric (JVM, внутри Docker-гейта): экран
 * рендерится с реальным VM на фейках — блокировка при выключенном ИИ, стриминг
 * ответа в чат, обработка ошибок провайдера (этап 9.5).
 *
 * Фейки продублированы из [AssistantViewModelTest] (там они приватные).
 */
@RunWith(RobolectricTestRunner::class)
class AssistantScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---------- фейки ----------

    private class FakeSettingsRepository(initial: ReaderSettings = ReaderSettings()) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<ReaderSettings> = state
        override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
            state.value = transform(state.value)
        }
    }

    private class FakeProvider(private val tokens: List<String>) : LlmProvider {
        override val id: String = "fake"
        override var isLoaded: Boolean = false
            private set
        override suspend fun load() { isLoaded = true }
        override suspend fun unload() { isLoaded = false }
        override fun complete(request: LlmRequest): Flow<String> = flowOf(*tokens.toTypedArray())
    }

    private class FakeFactory(private val provider: LlmProvider?) : LlmProviderFactory {
        override fun createIfEnabled(settings: ReaderSettings): LlmProvider? =
            if (settings.aiEnabled) provider else null
    }

    // ---------- тесты ----------

    @Test
    fun `ai disabled shows placeholder and disables send`() {
        setScreen(ReaderSettings(aiEnabled = false))

        composeRule.onNodeWithText(
            "ИИ-ассистент выключен: модель не загружается в память. " +
                "Включите его в настройках приложения.",
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Отправить").assertIsNotEnabled()
    }

    @Test
    fun `send streams response into chat`() {
        setScreen(ReaderSettings(aiEnabled = true))

        composeRule.onNodeWithText("Спросите о книге…").performTextInput("Расскажи о книге")
        composeRule.onNodeWithText("Отправить").performClick()

        // Пузыри чата: сообщение пользователя и ответ из стриминга токенов.
        composeRule.onNodeWithText("Вы").assertIsDisplayed()
        composeRule.onNodeWithText("Расскажи о книге").assertIsDisplayed()
        composeRule.onNodeWithText("Ассистент").assertIsDisplayed()
        composeRule.onNodeWithText("Привет!").assertIsDisplayed()
    }

    @Test
    fun `blank input is ignored`() {
        setScreen(ReaderSettings(aiEnabled = true))

        // Пустой ввод: ни пользовательского, ни ответного сообщения не появляется.
        composeRule.onNodeWithText("Отправить").performClick()

        composeRule.onNodeWithText("Вы").assertDoesNotExist()
        composeRule.onNodeWithText("Ассистент").assertDoesNotExist()
    }

    @Test
    fun `provider failure shows error`() {
        val failingProvider = object : LlmProvider {
            override val id = "failing"
            override val isLoaded = false
            override suspend fun load() = Unit
            override suspend fun unload() = Unit
            override fun complete(request: LlmRequest): Flow<String> =
                throw RuntimeException("Модель не загрузилась")
        }
        setScreen(ReaderSettings(aiEnabled = true), provider = failingProvider)

        composeRule.onNodeWithText("Спросите о книге…").performTextInput("тест")
        composeRule.onNodeWithText("Отправить").performClick()

        // Ошибка показана; сообщение пользователя остаётся в чате.
        composeRule.onNodeWithText("Модель не загрузилась").assertIsDisplayed()
        composeRule.onNodeWithText("Вы").assertIsDisplayed()
    }

    // ---------- настройка экрана ----------

    private fun setScreen(
        settings: ReaderSettings = ReaderSettings(aiEnabled = true),
        provider: LlmProvider? = FakeProvider(listOf("Привет", "!")),
    ) {
        val viewModel = AssistantViewModel(FakeSettingsRepository(settings), FakeFactory(provider))
        composeRule.setContent {
            AssistantScreen(viewModel = viewModel)
        }
        composeRule.waitForIdle()
    }
}
