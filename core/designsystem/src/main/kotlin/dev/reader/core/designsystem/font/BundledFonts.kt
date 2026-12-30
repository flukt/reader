package dev.reader.core.designsystem.font

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle

/**
 * Шрифты «из коробки»: бинарники скачиваются скриптом scripts/fetch-fonts.sh
 * в res/font/ (лицензии OFL — см. FONTS.md в корне модуля; JetBrainsMono Nerd Font —
 * патч JetBrains Mono, лицензия наследуется). Если файл шрифта отсутствует,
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
        FontSpec("jetbrains_mono_nerd", "JetBrainsMono Nerd Font", "jetbrains_mono_nerd"),
        FontSpec("pt_serif", "PT Serif", "pt_serif"),
        FontSpec("pt_sans", "PT Sans", "pt_sans"),
        FontSpec("literata", "Literata", "literata"),
        FontSpec("cormorant_garamond", "Cormorant Garamond", "cormorant_garamond"),
        FontSpec("rubik", "Rubik", "rubik"),
        FontSpec("jetbrains_mono", "JetBrains Mono", "jetbrains_mono"),
    )

    /** Суффиксы ресурсов мультстилей по конвенции fetch-fonts.sh: <id>_bold и т.д. */
    private val styleSuffixes: List<Triple<String, FontWeight, FontStyle>> = listOf(
        Triple("_bold", FontWeight.Bold, FontStyle.Normal),
        Triple("_italic", FontWeight.Normal, FontStyle.Italic),
        Triple("_bold_italic", FontWeight.Bold, FontStyle.Italic),
    )

    /**
     * Возвращает [FontFamily] по id из настроек; при отсутствии ресурса — fallback.
     * Мультстили подхватываются по конвенции имён: если есть ресурсы <id>_bold /
     * <id>_italic / <id>_bold_italic — они входят в семейство (вес/стиль).
     */
    fun resolve(context: Context, id: String, fallback: FontFamily = FontFamily.Serif): FontFamily {
        val baseResId = context.resources.getIdentifier(id, "font", context.packageName)
        if (baseResId == 0) return fallback
        val fonts = mutableListOf(Font(baseResId))
        styleSuffixes.forEach { (suffix, weight, style) ->
            val resId = context.resources.getIdentifier("${id}$suffix", "font", context.packageName)
            if (resId != 0) fonts += Font(resId, weight = weight, style = style)
        }
        return FontFamily(fonts)
    }

    fun byId(id: String): FontSpec? = all.firstOrNull { it.id == id }
}