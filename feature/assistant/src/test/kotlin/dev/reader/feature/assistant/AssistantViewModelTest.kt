package dev.reader.feature.assistant

import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.LlmRequest
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AssistantViewModelTest {

    private class FakeSettingsRepository(initial: ReaderSettings = ReaderSettings()) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<ReaderSettings> = state
        override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
            state.value = transform(state.value)
        }
    }

    private class FakeProvider(private val tokens: List<String>) : LlmProvider {
        var loadCount = 0
        var unloadCount = 0
        override val id: String = "fake"
        override var isLoaded: Boolean = false
            private set
        override suspend fun load() { loadCount++; isLoaded = true }
        override suspend fun unload() { unloadCount++; isLoaded = false }
        override fun complete(request: LlmRequest): Flow<String> = flowOf(*tokens.toTypedArray())
    }

    private class FakeFactory(private val provider: LlmProvider?) : LlmProviderFactory {
        var createCalls = 0
        override fun createIfEnabled(settings: ReaderSettings): LlmProvider? {
            createCalls++
            return if (settings.aiEnabled) provider else null
        }
    }

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(
        settings: ReaderSettings = ReaderSettings(aiEnabled = true),
        provider: LlmProvider? = FakeProvider(listOf("Привет", "!")),
    ): Pair<AssistantViewModel, FakeFactory> {
        val factory = FakeFactory(provider)
        val vm = AssistantViewModel(FakeSettingsRepository(settings), factory)
        return vm to factory
    }

    @Test
    fun `send streams tokens into assistant message`() = runTest {
        val (vm, _) = newViewModel()

        vm.send("Расскажи о книге")

        val state = vm.uiState.value
        assertFalse(state.isGenerating)
        assertNull(state.error)
        assertEquals(2, state.messages.size)
        assertEquals(ChatRole.USER, state.messages[0].role)
        assertEquals("Расскажи о книге", state.messages[0].text)
        assertEquals(ChatRole.ASSISTANT, state.messages[1].role)
        assertEquals("Привет!", state.messages[1].text)
    }

    @Test
    fun `send with AI disabled shows error and does not create provider`() = runTest {
        val (vm, factory) = newViewModel(settings = ReaderSettings(aiEnabled = false))

        vm.send("привет")

        val state = vm.uiState.value
        assertEquals(true, state.error?.contains("выключен"))
        assertEquals(0, factory.createCalls)
        assertTrue(state.messages.isEmpty())
    }

    @Test
    fun `disabling AI unloads provider`() = runTest {
        val settingsRepo = FakeSettingsRepository(ReaderSettings(aiEnabled = true))
        val provider = FakeProvider(listOf("ок"))
        val vm = AssistantViewModel(settingsRepo, FakeFactory(provider))

        vm.send("тест")
        assertEquals(1, provider.loadCount)
        assertTrue(vm.uiState.value.aiEnabled)

        // Выключаем ИИ в настройках.
        settingsRepo.update { it.copy(aiEnabled = false) }

        assertEquals(1, provider.unloadCount) // провайдер выгружен при выключении
        assertFalse(vm.uiState.value.aiEnabled)
    }

    @Test
    fun `blank input is ignored`() = runTest {
        val (vm, factory) = newViewModel()

        vm.send("   ")

        assertEquals(0, factory.createCalls)
        assertTrue(vm.uiState.value.messages.isEmpty())
    }

    @Test
    fun `provider failure is surfaced`() = runTest {
        val failingProvider = object : LlmProvider {
            override val id = "failing"
            override val isLoaded = false
            override suspend fun load() = Unit
            override suspend fun unload() = Unit
            override fun complete(request: LlmRequest): Flow<String> =
                throw RuntimeException("Модель не загрузилась")
        }
        val (vm, _) = newViewModel(provider = failingProvider)

        vm.send("тест")

        assertEquals("Модель не загрузилась", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isGenerating)
    }
}