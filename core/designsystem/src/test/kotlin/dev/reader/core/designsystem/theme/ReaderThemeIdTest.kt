package dev.reader.core.designsystem.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderThemeIdTest {

    /** Базовые темы: схемы строятся в ReaderTheme, а не в OmarchyColorSchemes. */
    private val baseThemes = setOf(ReaderThemeId.LIGHT, ReaderThemeId.DARK, ReaderThemeId.SEPIA, ReaderThemeId.PAPER)

    @Test
    fun `fromStorageKey maps known keys`() {
        assertEquals(ReaderThemeId.LIGHT, ReaderThemeId.fromStorageKey("light"))
        assertEquals(ReaderThemeId.DARK, ReaderThemeId.fromStorageKey("dark"))
        assertEquals(ReaderThemeId.SEPIA, ReaderThemeId.fromStorageKey("sepia"))
        assertEquals(ReaderThemeId.PAPER, ReaderThemeId.fromStorageKey("paper"))
    }

    @Test
    fun `fromStorageKey maps omarchy theme keys`() {
        // Все 24 темы терминала Omarchy: ключ = имя каталога палитры.
        assertEquals(ReaderThemeId.TOKYO_NIGHT, ReaderThemeId.fromStorageKey("tokyo-night"))
        assertEquals(ReaderThemeId.NORD, ReaderThemeId.fromStorageKey("nord"))
        assertEquals(ReaderThemeId.CATPPUCCIN_LATTE, ReaderThemeId.fromStorageKey("catppuccin-latte"))
        assertEquals(ReaderThemeId.WHITE, ReaderThemeId.fromStorageKey("white"))
        assertEquals(24, ReaderThemeId.entries.count { it !in baseThemes })
        ReaderThemeId.entries.filter { it !in baseThemes }.forEach { theme ->
            assertEquals(theme, ReaderThemeId.fromStorageKey(theme.storageKey))
        }
    }

    @Test
    fun `fromStorageKey falls back to LIGHT for unknown keys`() {
        assertEquals(ReaderThemeId.LIGHT, ReaderThemeId.fromStorageKey("neon"))
        assertEquals(ReaderThemeId.LIGHT, ReaderThemeId.fromStorageKey(""))
    }

    @Test
    fun `every theme has a color scheme`() {
        // Базовые темы — через when в ReaderTheme; темы Omarchy — OmarchyColorSchemes.
        ReaderThemeId.entries.forEach { theme ->
            if (theme in baseThemes) {
                assertNull("базовая тема не должна попадать в OmarchyColorSchemes", OmarchyColorSchemes.schemeFor(theme))
            } else {
                assertNotNull("нет схемы для темы ${theme.storageKey}", OmarchyColorSchemes.schemeFor(theme))
            }
        }
    }

    @Test
    fun `storage keys are unique`() {
        val keys = ReaderThemeId.entries.map { it.storageKey }
        assertEquals(keys.size, keys.distinct().size)
    }

    @Test
    fun `colorScheme covers every theme`() {
        // Публичный API для превью в настройках: схема есть у каждой темы.
        ReaderThemeId.entries.forEach { theme ->
            assertNotNull("нет colorScheme для ${theme.storageKey}", theme.colorScheme())
        }
        // Тёмная тема темнее светлой (проверка маппинга базовых схем).
        val lightBg = ReaderThemeId.LIGHT.colorScheme().background.red
        val darkBg = ReaderThemeId.DARK.colorScheme().background.red
        assert(darkBg < lightBg) { "тёмный фон должен быть темнее светлого" }
    }
}