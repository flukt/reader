package dev.reader.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Зоны тапа: контент делится на три равные части. Границы третей принадлежат
 * следующим зонам (x = w/3 — центр, x = 2w/3 — право); координаты за пределами
 * контента не роняют резолвинг.
 */
class TapZonesTest {

    @Test
    fun `left third is LEFT`() {
        assertEquals(TapZone.LEFT, TapZones.zoneFor(0f, 900))
        assertEquals(TapZone.LEFT, TapZones.zoneFor(299f, 900))
    }

    @Test
    fun `middle third is CENTER`() {
        assertEquals(TapZone.CENTER, TapZones.zoneFor(300f, 900))
        assertEquals(TapZone.CENTER, TapZones.zoneFor(599f, 900))
    }

    @Test
    fun `right third is RIGHT`() {
        assertEquals(TapZone.RIGHT, TapZones.zoneFor(600f, 900))
        assertEquals(TapZone.RIGHT, TapZones.zoneFor(899f, 900))
    }

    @Test
    fun `coordinates outside content map to edge zones`() {
        assertEquals(TapZone.LEFT, TapZones.zoneFor(-10f, 900))
        assertEquals(TapZone.RIGHT, TapZones.zoneFor(1000f, 900))
    }

    @Test
    fun `zero width does not crash`() {
        // Вырожденная геометрия: все точки — правая зона (x >= 0), без исключений.
        assertEquals(TapZone.RIGHT, TapZones.zoneFor(0f, 0))
    }
}
