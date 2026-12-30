package dev.reader.bookio.api.render

import android.graphics.Bitmap
import dev.reader.bookio.api.source.BookSource
import java.io.Closeable

/**
 * Рендер фиксированных форматов (PDF, DJVU) постранично.
 * Страницы отображаются как изображения в отдельном пути рендера читалки
 * (см. docs/ARCHITECTURE.md, раздел «Фиксированные форматы»).
 */
interface FixedLayoutRenderer : Closeable {

    val pageCount: Int

    /** Рендерит страницу [index] (0-based) в bitmap заданного размера. */
    fun renderPage(index: Int, widthPx: Int, heightPx: Int): Bitmap
}