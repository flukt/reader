package dev.reader.feature.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.LlmRequest
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ChatRole { USER, ASSISTANT }

data class ChatMessage(val role: ChatRole, val text: String)

data class AssistantUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isGenerating: Boolean = false,
    val aiEnabled: Boolean = false,
    val error: String? = null,
)

/**
 * ИИ-ассистент. Требование архитектуры: если ИИ выключен — провайдер не создаётся
 * и в память ничего не грузится; при выключении уже загруженный провайдер выгружается.
 */
@HiltViewModel
class AssistantViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val llmProviderFactory: LlmProviderFactory,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AssistantUiState())
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    private var currentSettings = ReaderSettings()
    private var provider: LlmProvider? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                currentSettings = settings
                _uiState.update { it.copy(aiEnabled = settings.aiEnabled) }
                if (!settings.aiEnabled) {
                    // ИИ выключен — гарантированно освобождаем память.
                    provider?.let { active ->
                        provider = null
                        runCatching { active.unload() }
                    }
                }
            }
        }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _uiState.value.isGenerating) return

        if (!currentSettings.aiEnabled) {
            _uiState.update { it.copy(error = "ИИ-ассистент выключен. Включите его в настройках.") }
            return
        }

        _uiState.update {
            it.copy(
                messages = it.messages + ChatMessage(ChatRole.USER, trimmed),
                isGenerating = true,
                error = null,
            )
        }

        viewModelScope.launch {
            try {
                val active = provider ?: llmProviderFactory.createIfEnabled(currentSettings)?.also {
                    provider = it
                }
                if (active == null) {
                    _uiState.update { it.copy(isGenerating = false, error = "Провайдер ИИ недоступен") }
                    return@launch
                }

                active.load() // ленивая загрузка: только здесь модель попадает в память
                val assistantMessageIndex = _uiState.value.messages.size
                _uiState.update { it.copy(messages = it.messages + ChatMessage(ChatRole.ASSISTANT, "")) }

                active.complete(LlmRequest(prompt = trimmed)).collect { token ->
                    _uiState.update { state ->
                        val messages = state.messages.toMutableList()
                        if (assistantMessageIndex < messages.size) {
                            val current = messages[assistantMessageIndex]
                            messages[assistantMessageIndex] = current.copy(text = current.text + token)
                        }
                        state.copy(messages = messages)
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "Ошибка генерации") }
            } finally {
                _uiState.update { it.copy(isGenerating = false) }
            }
        }
    }
}