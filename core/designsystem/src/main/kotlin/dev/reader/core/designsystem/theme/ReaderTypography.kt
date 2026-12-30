package dev.reader.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import dev.reader.core.designsystem.font.BundledFonts

/**
 * Размер шрифта основного текста книги (sp) — единый источник истины для геометрии
 * пагинации ([dev.reader.feature.reader.pagination.PageConfig]) и рендера.
 */
const val BODY_FONT_SIZE_SP = 18f

/** Высота строки основного текста книги (sp). */
const val BODY_LINE_HEIGHT_SP = 26f

/**
 * Типографика читалки. Базовый шрифт текста книги выбирается пользователем
 * (см. [BundledFonts]); UI-шрифты — системные.
 */
val ReaderTypography: Typography = Typography().copy(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Serif, // заменяется на выбранный шрифт книги в ReaderScreen
        fontSize = BODY_FONT_SIZE_SP.sp,
        lineHeight = BODY_LINE_HEIGHT_SP.sp,
    ),
)

/** Шрифт по умолчанию для UI-элементов. */
val UiFontFamily: FontFamily = FontFamily.SansSerif