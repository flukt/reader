package dev.reader.feature.reader.pagination

import android.graphics.Typeface

/**
 * Фабрики движка пагинации и резолвера тапов с конкретным typeface текста книги.
 * Шрифт берётся из настроек ([dev.reader.core.domain.model.ReaderSettings.fontFamilyId]);
 * при его смене ViewModel пересоздаёт движок — измеритель обязан использовать тот же
 * шрифт, что и Compose-рендер, иначе расходятся переносы строк и хит-тестинг тапов
 * (см. ADR 0001, этап 5).
 */
fun interface PaginationEngineFactory {
    fun create(bodyTypeface: Typeface): PaginationEngine
}

fun interface TapResolverFactory {
    fun create(bodyTypeface: Typeface): TapResolver
}