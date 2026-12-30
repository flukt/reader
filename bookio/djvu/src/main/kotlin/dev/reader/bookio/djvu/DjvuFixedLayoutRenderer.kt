package dev.reader.bookio.djvu

import android.graphics.Bitmap
import dev.reader.bookio.api.render.FixedLayoutRenderer
import dev.reader.bookio.api.source.BookSource

/**
 * Рендер DJVU через JNI-обёртку над DjVuLibre (LGPL).
 *
 * Скелет: нативный слой (src/main/cpp) и externalNativeBuild подключаются
 * на этапе реализации; интерфейс [FixedLayoutRenderer] уже согласован с UI.
 */
class DjvuFixedLayoutRenderer(
    private val source: BookSource,
) : FixedLayoutRenderer {

    override val pageCount: Int
        get() = throw UnsupportedOperationException("DJVU-рендеринг будет реализован на этапе реализации (JNI DjVuLibre)")

    override fun renderPage(index: Int, widthPx: Int, heightPx: Int): Bitmap =
        throw UnsupportedOperationException("DJVU-рендеринг будет реализован на этапе реализации (JNI DjVuLibre)")

    override fun close() {
        // TODO(реализация): освобождение нативных ресурсов.
    }
}