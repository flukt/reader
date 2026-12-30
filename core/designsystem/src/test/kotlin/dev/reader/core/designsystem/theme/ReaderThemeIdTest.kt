package dev.reader.core.designsystem.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderThemeIdTest {

    @Test
    fun `fromStorageKey maps known keys`() {
        assertEquals(ReaderThemeId.LIGHT, ReaderThemeId.fromStorageKey("light"))
        assertEquals(ReaderThemeId.DARK, ReaderThemeId.fromStorageKey("dark"))
        assertEquals(ReaderThemeId.SEPIA, ReaderThemeId.fromStorageKey("sepia"))
        assertEquals(ReaderThemeId.PAPER, ReaderThemeId.fromStorageKey("paper"))
    }

    @Test
    fun `fromStorageKey falls back to LIGHT for unknown keys`() {
        assertEquals(ReaderThemeId.LIGHT, ReaderThemeId.fromStorageKey("neon"))
        assertEquals(ReaderThemeId.LIGHT, ReaderThemeId.fromStorageKey(""))
    }
}