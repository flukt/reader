package dev.reader.ai.sherpa

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.UtteranceListener
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Локальный синтез речи sherpa-onnx (VITS, модель Meta MMS-TTS rus в assets;
 * символьный фронтенд — без внешних фонематизаторов. Лицензия весов CC-BY-NC 4.0,
 * решение: docs/adr/0004-sherpa-tts.md).
 *
 * Контракт памяти: конструктор НЕ грузит нативную библиотеку — [OfflineTts] создаётся
 * лениво при первом [speak] на рабочем потоке (образец провайдеров LLM). Генерация и
 * воспроизведение идут в однопоточном executor-е; [stop] прерывает текущую фразу,
 * [shutdown] освобождает движок.
 */
class SherpaTtsSynthesizer(
    private val context: Context,
    private val modelDir: String = MODEL_DIR,
) : SpeechSynthesizer {

    private var listener: UtteranceListener? = null
    private var engine: OfflineTts? = null

    @Volatile
    private var stopped = false

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "sherpa-tts").apply { isDaemon = true }
    }

    override fun setListener(listener: UtteranceListener?) {
        this.listener = listener
    }

    override fun speak(utteranceId: String, text: String) {
        if (stopped || text.isBlank()) return
        runCatching {
            executor.execute {
                try {
                    val tts = obtainEngine()
                    if (stopped) return@execute
                    val audio = tts.generate(text)
                    if (stopped) return@execute
                    play(audio, utteranceId)
                } catch (t: Throwable) {
                    if (!stopped) {
                        listener?.onUtteranceError(utteranceId, t.message ?: "Ошибка синтеза речи")
                    }
                }
            }
        }
    }

    override fun stop() {
        stopped = true
        runCatching { executor.shutdownNow() }
    }

    override fun shutdown() {
        stop()
        // Даём рабочему потоку завершить текущую генерацию: освобождать нативный
        // указатель во время generate() нельзя (краш). Не успел — не освобождаем:
        // OfflineTts.finalize() удалит движок через GC.
        val terminated = runCatching {
            executor.awaitTermination(SHUTDOWN_WAIT_MS, TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
        if (terminated) {
            val current = engine
            engine = null
            runCatching { current?.release() }
        }
    }

    /** Ленивая инициализация движка: первый вызов запускает загрузку libsherpa-onnx-jni. */
    private fun obtainEngine(): OfflineTts = engine ?: synchronized(this) {
        engine ?: OfflineTts(context.assets, buildConfig()).also { engine = it }
    }

    private fun buildConfig() = OfflineTtsConfig(
        model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(
                model = "$modelDir/$MODEL_FILE",
                tokens = "$modelDir/tokens.txt",
            ),
            numThreads = 2,
        ),
        // Сессия TTS подаёт по одному предложению — дробить внутри движка не нужно.
        maxNumSentences = 1,
    )

    /** Блокирующее воспроизведение PCM в AudioTrack; хвост фразы дослушивается. */
    private fun play(audio: GeneratedAudio, utteranceId: String) {
        val samples = audio.samples
        if (samples.isEmpty()) {
            listener?.onUtteranceCompleted(utteranceId)
            return
        }
        val minBuffer = AudioTrack.getMinBufferSize(
            audio.sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(audio.sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuffer, samples.size * BYTES_PER_SAMPLE))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        try {
            track.play()
            var writtenFrames = 0
            var offset = 0
            val chunk = ShortArray(min(samples.size, CHUNK_SAMPLES))
            while (offset < samples.size) {
                if (stopped) break
                val count = min(chunk.size, samples.size - offset)
                for (i in 0 until count) {
                    chunk[i] = (samples[offset + i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
                }
                track.write(chunk, 0, count)
                writtenFrames += count
                offset += count
            }
            // Дослушать хвост: write() блокирует до освобождения буфера, но не до конца
            // воспроизведения; без ожидания последняя фраза обрезалась бы.
            if (!stopped) {
                val durationMs = writtenFrames.toLong() * 1000 / audio.sampleRate
                val deadline = System.currentTimeMillis() + durationMs + TAIL_WAIT_MARGIN_MS
                while (track.playbackHeadPosition < writtenFrames && System.currentTimeMillis() < deadline) {
                    Thread.sleep(TAIL_POLL_MS)
                }
            }
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        if (!stopped) listener?.onUtteranceCompleted(utteranceId)
    }

    companion object {
        /** Каталог модели в assets (заполняет scripts/fetch-sherpa.sh). */
        const val MODEL_DIR = "models/mms-rus"

        /** Имя файла модели VITS внутри каталога. */
        const val MODEL_FILE = "model.onnx"

        private const val CHUNK_SAMPLES = 8192
        private const val BYTES_PER_SAMPLE = 2
        private const val TAIL_POLL_MS = 20L
        private const val TAIL_WAIT_MARGIN_MS = 2000L
        private const val SHUTDOWN_WAIT_MS = 500L
    }
}
