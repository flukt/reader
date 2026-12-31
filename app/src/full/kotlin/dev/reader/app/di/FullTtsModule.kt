package dev.reader.app.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.reader.ai.sherpa.SherpaTtsEngineFactory
import dev.reader.ai.tts.SpeechSynthesizerFactory
import dev.reader.app.tts.AndroidSpeechSynthesizerFactory
import dev.reader.app.tts.CompositeSpeechSynthesizerFactory
import javax.inject.Singleton

/**
 * Флейвор full: системный голос TextToSpeech + локальная нейросеть sherpa-onnx
 * (ai:sherpa-tts). Движок sherpa доступен, только если модель скачана
 * (scripts/fetch-sherpa.sh); иначе в меню останется системный голос.
 */
@Module
@InstallIn(SingletonComponent::class)
object FullTtsModule {

    @Provides
    @Singleton
    fun speechSynthesizerFactory(@ApplicationContext context: Context): SpeechSynthesizerFactory =
        CompositeSpeechSynthesizerFactory(
            listOf(
                AndroidSpeechSynthesizerFactory(context),
                SherpaTtsEngineFactory(context),
            ),
        )
}
