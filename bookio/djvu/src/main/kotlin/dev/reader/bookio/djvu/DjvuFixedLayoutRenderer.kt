package dev.reader.bookio.djvu

import android.graphics.Bitmap
import dev.reader.bookio.api.render.FixedLayoutRenderer
import dev.reader.bookio.api.render.FixedLayoutRendererFactory
import dev.reader.bookio.api.source.BookSource

/**
 * Рендер DJVU через JNI-обёртку над DjVuLibre.
 *
 * Скелет: нативный слой (src/main/cpp) и externalNativeBuild не подключены —
 * DjVuLibre распространяется под GPL v2+, а AGENTS.md п.5 разрешает только
 * LGPL (динамическая линковка); решение по лицензии вынесено в отдельный ADR.
 * До этого момента формат открывается с понятной ошибкой (не «парсер не найден»).
 */
class DjvuFixedLayoutRenderer(
    private val source: BookSource,
) : FixedLayoutRenderer {

    override val pageCount: Int
        get() = throw UnsupportedOperationException(DJVU_NOT_SUPPORTED_MESSAGE)

    override fun renderPage(index: Int, widthPx: Int, heightPx: Int): Bitmap =
        throw UnsupportedOperationException(DJVU_NOT_SUPPORTED_MESSAGE)

    override fun close() {
        // TODO(реализация): освобождение нативных ресурсов.
    }

    companion object {
        const val DJVU_NOT_SUPPORTED_MESSAGE =
            "Формат DJVU пока не поддерживается: рендеринг требует нативной библиотеки DjVuLibre " +
                "(лицензия GPL — нужно решение в ADR, см. docs/REQUIREMENTS.md п.6)"
    }
}

/** Фабрика-заглушка: формат «знается», но открытие сообщает о причине неподдержки. */
class DjvuFixedLayoutRendererFactory : FixedLayoutRendererFactory {

    override fun supportsExtension(extension: String): Boolean {
        val normalized = extension.lowercase()
        return normalized == "djvu" || normalized == "djv"
    }

    override fun open(source: BookSource, extension: String): FixedLayoutRenderer =
        // Открытие сразу сообщает причину: JNI-слой ждёт решения по лицензии DjVuLibre (GPL).
        throw UnsupportedOperationException(DjvuFixedLayoutRenderer.DJVU_NOT_SUPPORTED_MESSAGE)
}
