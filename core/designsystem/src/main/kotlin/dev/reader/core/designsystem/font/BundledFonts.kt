package dev.reader.core.designsystem.font

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

/**
 * Шрифты «из коробки»: бинарники скачиваются скриптом scripts/fetch-fonts.sh
 * в res/font/ (лицензии OFL — см. README в res/font). Если файл шрифта отсутствует,
 * [resolve] мягко откатывается на системный шрифт.
 */
object BundledFonts {

    /** Описание доступного шрифта: id для настройки + отображаемое имя + имя ресурса res/font. */
    data class FontSpec(
        val id: String,
        val displayName: String,
        val resourceName: String,
    )

    val all: List<FontSpec> = listOf(
        FontSpec("pt_serif", "PT Serif", "pt_serif"),
        FontSpec("pt_sans", "PT Sans", "pt_sans"),
        FontSpec("literata", "Literata", "literata"),
        FontSpec("cormorant_garamond", "Cormorant Garamond", "cormorant_garamond"),
        FontSpec("rubik", "Rubik", "rubik"),
        FontSpec("jetbrains_mono", "JetBrains Mono", "jetbrains_mono"),
    )

    /**
     * Возвращает [FontFamily] по id из настроек; при отсутствии ресурса — fallback.
     */
    fun resolve(context: Context, id: String, fallback: FontFamily = FontFamily.Serif): FontFamily {
        val resId = context.resources.getIdentifier(id, "font", context.packageName)
        return if (resId != 0) FontFamily(Font(resId)) else fallback
    }

    fun byId(id: String): FontSpec? = all.firstOrNull { it.id == id }
}