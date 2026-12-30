package dev.reader.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import dev.reader.core.designsystem.font.BundledFonts

/**
 * Типографика читалки. Базовый шрифт текста книги выбирается пользователем
 * (см. [BundledFonts]); UI-шрифты — системные.
 */
val ReaderTypography: Typography = Typography().copy(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Serif, // заменяется на выбранный шрифт книги в ReaderScreen
        fontSize = 18.sp,
        lineHeight = 26.sp,
    ),
)

/** Шрифт по умолчанию для UI-элементов. */
val UiFontFamily: FontFamily = FontFamily.SansSerif