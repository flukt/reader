package dev.reader.feature.reader

import android.graphics.Typeface

/**
 * Typeface текста книги по `fontFamilyId` из настроек
 * ([dev.reader.core.domain.model.ReaderSettings]). Реализация — в app-слое
 * (resources.getFont по ресурсу res/font); фолбэк — системный Serif. Тот же шрифт
 * использует Compose-рендер ([dev.reader.core.designsystem.font.BundledFonts]).
 */
fun interface BookTypefaceProvider {
    fun typeface(fontFamilyId: String): Typeface
}