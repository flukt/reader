package dev.reader.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Доступные темы приложения: базовые (светлая/тёмная/сепия/бумага) и палитры
 * терминала Omarchy ([OmarchyColorSchemes]). [storageKey] — ключ в DataStore,
 * [displayName] — подпись в UI настроек.
 */
enum class ReaderThemeId(val storageKey: String, val displayName: String) {
    LIGHT("light", "Светлая"),
    DARK("dark", "Тёмная"),
    SEPIA("sepia", "Сепия"),
    PAPER("paper", "Бумага"),

    // Темы терминала Omarchy (палитры — из colors.toml тем Omarchy).
    ANDURIL_BLUECHIP("anduril-bluechip", "Anduril Bluechip"),
    CATPPUCCIN("catppuccin", "Catppuccin"),
    CATPPUCCIN_LATTE("catppuccin-latte", "Catppuccin Latte"),
    ETHEREAL("ethereal", "Ethereal"),
    EVERFOREST("everforest", "Everforest"),
    FLEXOKI_LIGHT("flexoki-light", "Flexoki Light"),
    GRUVBOX("gruvbox", "Gruvbox"),
    HACKERMAN("hackerman", "Hackerman"),
    JADE_HORSE("jade-horse", "Jade Horse"),
    KANAGAWA("kanagawa", "Kanagawa"),
    LAST_HORIZON("last-horizon", "Last Horizon"),
    LUMON("lumon", "Lumon"),
    LUPINE("lupine", "Lupine"),
    MATTE_BLACK("matte-black", "Matte Black"),
    MIASMA("miasma", "Miasma"),
    NORD("nord", "Nord"),
    RETRO_82("retro-82", "Retro 82"),
    RISTRETTO("ristretto", "Ristretto"),
    ROSE_PINE("rose-pine", "Rose Pine"),
    SOLITUDE("solitude", "Solitude"),
    STARSHIP("starship", "Starship"),
    TOKYO_NIGHT("tokyo-night", "Tokyo Night"),
    VANTABLACK("vantablack", "Vantablack"),
    WHITE("white", "White");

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
 * Цветовая схема темы: базовые (light/dark/sepia/paper) или палитра Omarchy.
 * Публичный API для превью тем в экране настроек.
 */
fun ReaderThemeId.colorScheme(): ColorScheme = OmarchyColorSchemes.schemeFor(this) ?: when (this) {
    ReaderThemeId.LIGHT -> lightColorScheme()
    ReaderThemeId.DARK -> DarkScheme
    ReaderThemeId.SEPIA -> SepiaScheme
    ReaderThemeId.PAPER -> PaperScheme
    else -> lightColorScheme() // недостижимо: остальные темы покрыты OmarchyColorSchemes
}

/**
 * Корневая тема приложения. Выбор темы — из [ReaderSettings.themeId] через DataStore.
 */
@Composable
fun ReaderTheme(
    themeId: ReaderThemeId = ReaderThemeId.LIGHT,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = themeId.colorScheme(),
        typography = ReaderTypography,
        content = content,
    )
}