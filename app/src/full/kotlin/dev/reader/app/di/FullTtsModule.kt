package dev.reader.app.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.reader.app.tts.AndroidSpeechSynthesizerFactory
import dev.reader.feature.reader.tts.SpeechSynthesizerFactory
import javax.inject.Singleton

/**
 * Флейвор full: системный голос + локальная нейросеть sherpa-onnx (ai:sherpa-tts).
 * Пока sherpa-движок не подключён (этап 7.6) — список движков совпадает с lite;
 * модуль вынесен отдельно, чтобы full-сборка не тянула JNI-зависимости в lite.
 */
@Module
@InstallIn(SingletonComponent::class)
object FullTtsModule {

    @Provides
    @Singleton
    fun speechSynthesizerFactory(@ApplicationContext context: Context): SpeechSynthesizerFactory =
        AndroidSpeechSynthesizerFactory(context)
}
