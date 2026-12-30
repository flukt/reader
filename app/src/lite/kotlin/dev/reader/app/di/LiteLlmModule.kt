package dev.reader.app.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.RemoteLlmProviderFactory
import javax.inject.Singleton

/**
 * Флейвор lite: лёгкая сборка без локальной нейросети.
 * Доступен только удалённый OpenAI-совместимый эндпоинт; при выключенном ИИ
 * провайдер не создаётся и в память ничего не грузится.
 */
@Module
@InstallIn(SingletonComponent::class)
object LiteLlmModule {

    @Provides
    @Singleton
    fun llmProviderFactory(): LlmProviderFactory = RemoteLlmProviderFactory()
}