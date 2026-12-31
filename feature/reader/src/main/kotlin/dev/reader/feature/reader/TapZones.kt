package dev.reader.feature.reader

/**
 * Вертикальные зоны тапа по контенту читалки: экран делится на три равные части.
 * Зоны действуют на тап по всему контейнеру контента (рефлоу и фикс-форматы);
 * span-сноска под тапом имеет приоритет над зоной (см. ReaderViewModel.onContentTap).
 */
enum class TapZone {
    /** Левая треть — предыдущая страница (на границе главы — конец предыдущей). */
    LEFT,

    /** Середина — полноэкранный режим (скрытие шапки и футера). */
    CENTER,

    /** Правая треть — следующая страница (на границе главы — начало следующей). */
    RIGHT,
}

/**
 * Зона тапа по x-координате относительно ширины контента. Чистая функция —
 * границы третей покрыты юнит-тестом [TapZonesTest].
 */
object TapZones {

    fun zoneFor(xPx: Float, widthPx: Int): TapZone = when {
        xPx < widthPx / 3f -> TapZone.LEFT
        xPx >= widthPx * 2f / 3f -> TapZone.RIGHT
        else -> TapZone.CENTER
    }
}
