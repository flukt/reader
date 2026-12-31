package dev.reader.core.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Сравнение версий «x.y.z»: теги релизов против versionName (включая хвосты вроде "-skeleton"). */
class VersionCompareTest {

    @Test
    fun `newer patch version is newer`() {
        assertTrue(VersionCompare.isNewer("0.0.2", "0.0.1"))
    }

    @Test
    fun `older and equal versions are not newer`() {
        assertFalse(VersionCompare.isNewer("0.0.1", "0.0.2"))
        assertFalse(VersionCompare.isNewer("0.0.1", "0.0.1"))
        assertEquals(0, VersionCompare.compare("1.2.3", "1.2.3"))
    }

    @Test
    fun `minor version beats patch`() {
        assertTrue(VersionCompare.isNewer("0.1.0", "0.0.9"))
        assertFalse(VersionCompare.isNewer("0.0.9", "0.1.0"))
    }

    @Test
    fun `non-numeric suffix is dropped`() {
        // Текущая версия «0.1.0-skeleton» — сегмент "0" (хвост отброшен).
        assertTrue(VersionCompare.isNewer("0.1.1", "0.1.0-skeleton"))
        assertFalse(VersionCompare.isNewer("0.0.2", "0.1.0-skeleton"))
    }

    @Test
    fun `missing segments count as zero`() {
        assertTrue(VersionCompare.isNewer("0.0.1.1", "0.0.1"))
        assertFalse(VersionCompare.isNewer("0.0.1", "0.0.1.1"))
    }
}
