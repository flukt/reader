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
 * Флейвор lite: озвучка только системным голосом TextToSpeech (без JNI-модулей).
 */
@Module
@InstallIn(SingletonComponent::class)
object LiteTtsModule {

    @Provides
    @Singleton
    fun speechSynthesizerFactory(@ApplicationContext context: Context): SpeechSynthesizerFactory =
        AndroidSpeechSynthesizerFactory(context)
}
