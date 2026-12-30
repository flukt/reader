package dev.reader.feature.reader

import dev.reader.core.designsystem.theme.BODY_FONT_SIZE_SP
import dev.reader.core.designsystem.theme.BODY_LINE_HEIGHT_SP

/**
 * Типографические константы страницы читалки — единый источник истины для геометрии
 * пагинации ([dev.reader.feature.reader.pagination.PageConfig]) и Compose-рендеринга
 * (стили блоков). Размеры шрифта — из темы designsystem; см. ADR 0001, этап 5.
 */
object ReaderTypography {
    /** Размер шрифта основного текста (sp). */
    const val FONT_SIZE_SP = BODY_FONT_SIZE_SP

    /** Высота строки основного текста в множителе размера шрифта. */
    const val LINE_HEIGHT_MULTIPLIER = BODY_LINE_HEIGHT_SP / BODY_FONT_SIZE_SP

    /** Горизонтальное поле контента страницы (dp). */
    const val MARGIN_DP = 24
}