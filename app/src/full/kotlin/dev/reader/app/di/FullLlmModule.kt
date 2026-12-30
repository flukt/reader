package dev.reader.app.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.RemoteLlmProviderFactory
import dev.reader.ai.llama.LocalLlamaProvider
import dev.reader.core.domain.model.ReaderSettings
import javax.inject.Singleton

/**
 * Флейвор full: локальная llama.cpp (если в настройках задан путь к GGUF-модели)
 * или удалённый OpenAI-совместимый эндпоинт.
 *
 * Требование: при выключенном ИИ провайдер не создаётся — модель не попадает в память.
 */
@Module
@InstallIn(SingletonComponent::class)
object FullLlmModule {

    @Provides
    @Singleton
    fun llmProviderFactory(): LlmProviderFactory = object : LlmProviderFactory {

        private val remoteFactory = RemoteLlmProviderFactory()

        override fun createIfEnabled(settings: ReaderSettings): LlmProvider? {
            if (!settings.aiEnabled) return null // выключено — ничего не создаём и не грузим

            val localModelPath = settings.aiLocalModelPath
            return if (!localModelPath.isNullOrBlank()) {
                LocalLlamaProvider(modelPath = localModelPath)
            } else {
                remoteFactory.createIfEnabled(settings)
            }
        }
    }
}