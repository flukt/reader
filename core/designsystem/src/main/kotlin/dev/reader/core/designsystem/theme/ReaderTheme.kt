package dev.reader.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Доступные темы приложения. */
enum class ReaderThemeId(val storageKey: String) {
    LIGHT("light"),
    DARK("dark"),
    SEPIA("sepia"),
    PAPER("paper");

    companion object {
        fun fromStorageKey(key: String): ReaderThemeId =
            entries.firstOrNull { it.storageKey == key } ?: LIGHT
    }
}

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFB08D57),
    secondary = Color(0xFF9C8E7C),
    background = Color(0xFF1B1A17),
    surface = Color(0xFF242220),
    onBackground = Color(0xFFE8E2D6),
    onSurface = Color(0xFFE8E2D6),
)

private val SepiaScheme = lightColorScheme(
    primary = Color(0xFF8B5E3C),
    secondary = Color(0xFFA47551),
    background = Color(0xFFF4ECD8),
    surface = Color(0xFFF8F1E4),
    onBackground = Color(0xFF4A3B2A),
    onSurface = Color(0xFF4A3B2A),
)

private val PaperScheme = lightColorScheme(
    primary = Color(0xFF3D5A80),
    secondary = Color(0xFF5E7CA7),
    background = Color(0xFFFBFAF7),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF2B2B2B),
    onSurface = Color(0xFF2B2B2B),
)

/**
 * Корневая тема приложения. Выбор темы — из [ReaderSettings.themeId] через DataStore.
 */
@Composable
fun ReaderTheme(
    themeId: ReaderThemeId = ReaderThemeId.LIGHT,
    content: @Composable () -> Unit,
) {
    val colorScheme = when (themeId) {
        ReaderThemeId.LIGHT -> lightColorScheme()
        ReaderThemeId.DARK -> DarkScheme
        ReaderThemeId.SEPIA -> SepiaScheme
        ReaderThemeId.PAPER -> PaperScheme
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ReaderTypography,
        content = content,
    )
}