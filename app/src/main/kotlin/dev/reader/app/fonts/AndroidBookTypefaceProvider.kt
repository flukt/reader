package dev.reader.app.fonts

import android.content.Context
import android.graphics.Typeface
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.reader.feature.reader.BookTypefaceProvider
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Typeface текста книги по id из res/font (BundledFonts): тот же ресурс, из которого
 * Compose строит [androidx.compose.ui.text.font.FontFamily], — метрики шрифта у
 * измерителя пагинации и рендера совпадают. Неизвестный id — системный Serif.
 */
@Singleton
class AndroidBookTypefaceProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : BookTypefaceProvider {

    override fun typeface(fontFamilyId: String): Typeface {
        val resId = context.resources.getIdentifier(fontFamilyId, "font", context.packageName)
        return if (resId != 0) context.resources.getFont(resId) else Typeface.SERIF
    }
}