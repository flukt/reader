package dev.reader.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Цветовые схемы тем терминала Omarchy (24 шт.). Значения цветов (hex-константы) взяты
 * из палитр Omarchy (файлы colors.toml каталогов тем) — это данные, а не заимствованный
 * код; сам файл сгенерирован для проекта Reader. Маппинг в Material 3: accent -> primary,
 * muted -> secondary, background -> background, foreground -> onBackground/onSurface;
 * surface для тёмных тем — lighter_background, для светлых — белый.
 */
internal object OmarchyColorSchemes {

    fun schemeFor(themeId: ReaderThemeId): ColorScheme? = when (themeId) {
        ReaderThemeId.ANDURIL_BLUECHIP -> darkColorScheme(
            primary = Color(0xFF3D7BFF),
            secondary = Color(0xFF4D4F52),
            background = Color(0xFF0A0B0C),
            surface = Color(0xFF1A1C1E),
            onBackground = Color(0xFFD6D4CD),
            onSurface = Color(0xFFD6D4CD),
        )
        ReaderThemeId.CATPPUCCIN -> darkColorScheme(
            primary = Color(0xFF89B4FA),
            secondary = Color(0xFF585B70),
            background = Color(0xFF1E1E2E),
            surface = Color(0xFF313244),
            onBackground = Color(0xFFCDD6F4),
            onSurface = Color(0xFFCDD6F4),
        )
        ReaderThemeId.CATPPUCCIN_LATTE -> lightColorScheme(
            primary = Color(0xFF1E66F5),
            secondary = Color(0xFFACB0BE),
            background = Color(0xFFEFF1F5),
            surface = Color(0xFFFFFFFF),
            onBackground = Color(0xFF4C4F69),
            onSurface = Color(0xFF4C4F69),
        )
        ReaderThemeId.ETHEREAL -> darkColorScheme(
            primary = Color(0xFF7D82D9),
            secondary = Color(0xFF6D7DB6),
            background = Color(0xFF060B1E),
            surface = Color(0xFF131A3A),
            onBackground = Color(0xFFFFCEAD),
            onSurface = Color(0xFFFFCEAD),
        )
        ReaderThemeId.EVERFOREST -> darkColorScheme(
            primary = Color(0xFF7FBBB3),
            secondary = Color(0xFF475258),
            background = Color(0xFF2D353B),
            surface = Color(0xFF343F44),
            onBackground = Color(0xFFD3C6AA),
            onSurface = Color(0xFFD3C6AA),
        )
        ReaderThemeId.FLEXOKI_LIGHT -> lightColorScheme(
            primary = Color(0xFF205EA6),
            secondary = Color(0xFFB7B5AC),
            background = Color(0xFFFFFCF0),
            surface = Color(0xFFFFFFFF),
            onBackground = Color(0xFF100F0F),
            onSurface = Color(0xFF100F0F),
        )
        ReaderThemeId.GRUVBOX -> darkColorScheme(
            primary = Color(0xFF7DAEA3),
            secondary = Color(0xFF665C54),
            background = Color(0xFF282828),
            surface = Color(0xFF3C3836),
            onBackground = Color(0xFFD4BE98),
            onSurface = Color(0xFFD4BE98),
        )
        ReaderThemeId.HACKERMAN -> darkColorScheme(
            primary = Color(0xFF82FB9C),
            secondary = Color(0xFF2D3450),
            background = Color(0xFF0B0C16),
            surface = Color(0xFF151828),
            onBackground = Color(0xFFDDF7FF),
            onSurface = Color(0xFFDDF7FF),
        )
        ReaderThemeId.JADE_HORSE -> darkColorScheme(
            primary = Color(0xFF8BCBB1),
            secondary = Color(0xFF64887B),
            background = Color(0xFF142620),
            surface = Color(0xFF203B31),
            onBackground = Color(0xFFDFEDE5),
            onSurface = Color(0xFFDFEDE5),
        )
        ReaderThemeId.KANAGAWA -> darkColorScheme(
            primary = Color(0xFFDCD7BA),
            secondary = Color(0xFF54546D),
            background = Color(0xFF1F1F28),
            surface = Color(0xFF223249),
            onBackground = Color(0xFFDCD7BA),
            onSurface = Color(0xFFDCD7BA),
        )
        ReaderThemeId.LAST_HORIZON -> darkColorScheme(
            primary = Color(0xFFB59790),
            secondary = Color(0xFF584E51),
            background = Color(0xFF0C0B0C),
            surface = Color(0xFF0C0B0C),
            onBackground = Color(0xFFFAFCFB),
            onSurface = Color(0xFFFAFCFB),
        )
        ReaderThemeId.LUMON -> darkColorScheme(
            primary = Color(0xFF8BC9EB),
            secondary = Color(0xFF304860),
            background = Color(0xFF16242D),
            surface = Color(0xFF1B2D40),
            onBackground = Color(0xFFD6E2EE),
            onSurface = Color(0xFFD6E2EE),
        )
        ReaderThemeId.LUPINE -> lightColorScheme(
            primary = Color(0xFF3264EB),
            secondary = Color(0xFF9E9E9E),
            background = Color(0xFFFAFAFA),
            surface = Color(0xFFFFFFFF),
            onBackground = Color(0xFF212121),
            onSurface = Color(0xFF212121),
        )
        ReaderThemeId.MATTE_BLACK -> darkColorScheme(
            primary = Color(0xFFE68E0D),
            secondary = Color(0xFF333333),
            background = Color(0xFF121212),
            surface = Color(0xFF1E1E1E),
            onBackground = Color(0xFFBEBEBE),
            onSurface = Color(0xFFBEBEBE),
        )
        ReaderThemeId.MIASMA -> darkColorScheme(
            primary = Color(0xFF78824B),
            secondary = Color(0xFF666666),
            background = Color(0xFF222222),
            surface = Color(0xFF2C2C2C),
            onBackground = Color(0xFFC2C2B0),
            onSurface = Color(0xFFC2C2B0),
        )
        ReaderThemeId.NORD -> darkColorScheme(
            primary = Color(0xFF81A1C1),
            secondary = Color(0xFF4C566A),
            background = Color(0xFF2E3440),
            surface = Color(0xFF3B4252),
            onBackground = Color(0xFFD8DEE9),
            onSurface = Color(0xFFD8DEE9),
        )
        ReaderThemeId.RETRO_82 -> darkColorScheme(
            primary = Color(0xFFFAA968),
            secondary = Color(0xFF2A6B78),
            background = Color(0xFF05182E),
            surface = Color(0xFF0A2540),
            onBackground = Color(0xFFF6DCAC),
            onSurface = Color(0xFFF6DCAC),
        )
        ReaderThemeId.RISTRETTO -> darkColorScheme(
            primary = Color(0xFFF38D70),
            secondary = Color(0xFF72696A),
            background = Color(0xFF2C2525),
            surface = Color(0xFF3D2F2A),
            onBackground = Color(0xFFE6D9DB),
            onSurface = Color(0xFFE6D9DB),
        )
        ReaderThemeId.ROSE_PINE -> lightColorScheme(
            primary = Color(0xFF56949F),
            secondary = Color(0xFFCECACD),
            background = Color(0xFFFAF4ED),
            surface = Color(0xFFFFFFFF),
            onBackground = Color(0xFF575279),
            onSurface = Color(0xFF575279),
        )
        ReaderThemeId.SOLITUDE -> darkColorScheme(
            primary = Color(0xFF798186),
            secondary = Color(0xFF4B4E55),
            background = Color(0xFF101315),
            surface = Color(0xFF101315),
            onBackground = Color(0xFFCACCCC),
            onSurface = Color(0xFFCACCCC),
        )
        ReaderThemeId.STARSHIP -> darkColorScheme(
            primary = Color(0xFFFF9F0A),
            secondary = Color(0xFF8E8E93),
            background = Color(0xFF1C1C1E),
            surface = Color(0xFF2C2C2E),
            onBackground = Color(0xFFF5F5F7),
            onSurface = Color(0xFFF5F5F7),
        )
        ReaderThemeId.TOKYO_NIGHT -> darkColorScheme(
            primary = Color(0xFF7AA2F7),
            secondary = Color(0xFF414868),
            background = Color(0xFF1A1B26),
            surface = Color(0xFF24283B),
            onBackground = Color(0xFFA9B1D6),
            onSurface = Color(0xFFA9B1D6),
        )
        ReaderThemeId.VANTABLACK -> darkColorScheme(
            primary = Color(0xFF8D8D8D),
            secondary = Color(0xFF7A7A7A),
            background = Color(0xFF000000),
            surface = Color(0xFF1A1A1A),
            onBackground = Color(0xFFFFFFFF),
            onSurface = Color(0xFFFFFFFF),
        )
        ReaderThemeId.WHITE -> lightColorScheme(
            primary = Color(0xFF6E6E6E),
            secondary = Color(0xFF808080),
            background = Color(0xFFFFFFFF),
            surface = Color(0xFFFFFFFF),
            onBackground = Color(0xFF000000),
            onSurface = Color(0xFF000000),
        )

        else -> null
    }
}
