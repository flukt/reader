package dev.reader.bookio.pdf

import android.content.Context
import android.graphics.Bitmap
import dev.reader.bookio.api.render.FixedLayoutRenderer
import dev.reader.bookio.api.source.BookSource

/**
 * Рендер PDF через PdfiumAndroid (PdfiumCore).
 *
 * Скелет: подключение PdfiumCore, открытие документа из FilePath/ContentUri,
 * pageCount и renderPage — TODO этапа реализации. Интерфейс [FixedLayoutRenderer]
 * уже согласован с UI читалки (постраничный отображатель изображений).
 */
class PdfiumFixedLayoutRenderer(
    private val context: Context,
    private val source: BookSource,
) : FixedLayoutRenderer {

    // TODO(реализация):
    //  private val pdfiumCore = PdfiumCore(context)
    //  private val document = when (source) {
    //      is BookSource.FilePath -> pdfiumCore.openDocument(File(source.path))
    //      is BookSource.ContentUri -> pdfiumCore.openDocument(context.contentResolver.openInputStream(Uri.parse(source.uri)))
    //  }

    override val pageCount: Int
        get() = throw UnsupportedOperationException("PDF-рендеринг будет реализован на этапе реализации (PdfiumCore)")

    override fun renderPage(index: Int, widthPx: Int, heightPx: Int): Bitmap =
        throw UnsupportedOperationException("PDF-рендеринг будет реализован на этапе реализации (PdfiumCore.renderPage)")

    override fun close() {
        // TODO(реализация): pdfiumCore.closeDocument(document)
    }
}