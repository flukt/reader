package dev.reader.bookio.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.reader.bookio.api.render.FixedLayoutRenderer
import dev.reader.bookio.api.render.FixedLayoutRendererFactory
import dev.reader.bookio.api.source.BookSource
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Рендер PDF на встроенном [android.graphics.pdf.PdfRenderer] (база — pdfium в AOSP,
 * API 21+; minSdk проекта 26). Ноль внешних зависимостей: не нужны ни PdfiumAndroid,
 * ни jetifier.
 *
 * Ограничения движка (осознанный выбор, см. docs/ARCHITECTURE.md):
 *  - зашифрованные паролем PDF не открываются — понятная ошибка;
 *  - аннотации и формы не рендерятся.
 */
class PdfFixedLayoutRenderer(
    private val context: Context,
    private val source: BookSource,
) : FixedLayoutRenderer {

    private val descriptor: ParcelFileDescriptor = openDescriptor()

    private val renderer: PdfRenderer = try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.closeQuietly()
        throw IllegalStateException(
            "Не удалось открыть PDF «${sourceName()}»: файл повреждён или зашифрован паролем " +
                "(зашифрованные PDF не поддерживаются)",
        )
    }

    override val pageCount: Int
        get() = renderer.pageCount

    /**
     * Рендерит страницу [index], вписывая её в прямоугольник widthPx×heightPx
     * с сохранением пропорций (страницы PDF бывают разных размеров).
     */
    override fun renderPage(index: Int, widthPx: Int, heightPx: Int): Bitmap {
        require(index in 0 until pageCount) { "Страница $index вне диапазона (всего страниц: $pageCount)" }
        require(widthPx > 0 && heightPx > 0) { "Размер рендера должен быть положительным" }

        renderer.openPage(index).use { page ->
            // page.width/height — в пунктах; масштабируем под целевой прямоугольник.
            val scale = min(widthPx.toFloat() / page.width, heightPx.toFloat() / page.height)
            val drawWidth = max(1, (page.width * scale).toInt())
            val drawHeight = max(1, (page.height * scale).toInt())

            val bitmap = Bitmap.createBitmap(drawWidth, drawHeight, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE) // страницы PDF по умолчанию белые
            // render(dest, src, dst, mode): src/dst — null (вся страница целиком).
            page.render(
                bitmap,
                null,
                null,
                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
            )
            return bitmap
        }
    }

    override fun close() {
        renderer.close()
        descriptor.closeQuietly()
    }

    private fun openDescriptor(): ParcelFileDescriptor = when (source) {
        is BookSource.FilePath -> {
            val file = File(source.path)
            if (!file.exists()) throw IllegalStateException("Файл книги не найден: ${source.path}")
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        is BookSource.ContentUri ->
            context.contentResolver.openFileDescriptor(Uri.parse(source.uri), "r")
                ?: throw IllegalStateException("Не удалось открыть PDF по URI: ${source.uri}")
    }

    private fun sourceName(): String = when (source) {
        is BookSource.FilePath -> File(source.path).name
        is BookSource.ContentUri -> source.uri.substringAfterLast('/')
    }

    private fun ParcelFileDescriptor?.closeQuietly() {
        runCatching { this?.close() }
    }
}

/** Фабрика [PdfFixedLayoutRenderer]; Context нужен для открытия content-URI (SAF). */
class PdfFixedLayoutRendererFactory(
    private val context: Context,
) : FixedLayoutRendererFactory {

    override fun supportsExtension(extension: String): Boolean =
        extension.lowercase() == "pdf"

    override fun open(source: BookSource, extension: String): FixedLayoutRenderer =
        PdfFixedLayoutRenderer(context, source)
}
