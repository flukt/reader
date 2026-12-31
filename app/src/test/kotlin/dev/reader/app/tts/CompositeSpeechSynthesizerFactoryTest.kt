package dev.reader.app.tts

import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.SpeechSynthesizerFactory
import dev.reader.ai.tts.TtsEngineInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Композитная фабрика движков: объединение списков и создание по первому совпадению. */
class CompositeSpeechSynthesizerFactoryTest {

    private class FakeFactory(private val engines: List<TtsEngineInfo>) : SpeechSynthesizerFactory {
        // Один экземпляр синтезатора на движок — чтобы сравнивать ссылки в тестах.
        private val instances = engines.associate { it.id to object : SpeechSynthesizer {
            override fun setListener(listener: dev.reader.ai.tts.UtteranceListener?) {}
            override fun speak(utteranceId: String, text: String) {}
            override fun stop() {}
            override fun shutdown() {}
        } }

        override fun availableEngines(): List<TtsEngineInfo> = engines

        override fun create(engineId: String): SpeechSynthesizer? = instances[engineId]
    }

    @Test
    fun `engines are union of delegates`() {
        val factory = CompositeSpeechSynthesizerFactory(
            listOf(
                FakeFactory(listOf(TtsEngineInfo("system", "Системный"))),
                FakeFactory(listOf(TtsEngineInfo("sherpa", "Локальный"))),
            ),
        )

        assertEquals(
            listOf(TtsEngineInfo("system", "Системный"), TtsEngineInfo("sherpa", "Локальный")),
            factory.availableEngines(),
        )
    }

    @Test
    fun `create returns synthesizer of matching delegate`() {
        val first = FakeFactory(listOf(TtsEngineInfo("system", "Системный")))
        val second = FakeFactory(listOf(TtsEngineInfo("sherpa", "Локальный")))
        val factory = CompositeSpeechSynthesizerFactory(listOf(first, second))

        assertSame(first.create("system"), factory.create("system"))
        assertSame(second.create("sherpa"), factory.create("sherpa"))
    }

    @Test
    fun `create returns null for unknown engine`() {
        val factory = CompositeSpeechSynthesizerFactory(
            listOf(FakeFactory(listOf(TtsEngineInfo("system", "Системный")))),
        )

        assertNull(factory.create("nope"))
    }

    @Test
    fun `empty delegates yield no engines`() {
        val factory = CompositeSpeechSynthesizerFactory(emptyList())

        assertEquals(emptyList<TtsEngineInfo>(), factory.availableEngines())
        assertNull(factory.create("system"))
    }
}
