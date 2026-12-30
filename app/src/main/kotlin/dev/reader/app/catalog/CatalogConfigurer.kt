package dev.reader.app.catalog

import dev.reader.catalog.bind.Bind
import javax.inject.Inject

/**
 * Переопределение базовых URL источников каталогов (зеркала/смена доменов).
 * Реализация — поверх Go-слоя ([Bind.configure]); интерфейс вынесен для тестируемости.
 */
interface CatalogConfigurer {

    /**
     * @param sourceId идентификатор источника (flibusta/zlibrary/libgen).
     * @param baseUrl новый базовый URL; пустая строка — сброс к значению по умолчанию.
     * @throws IllegalStateException если источник неизвестен Go-слою или URL не принят.
     */
    fun configure(sourceId: String, baseUrl: String)
}

/** Реализация поверх gomobile-bind: Go-ошибка превращается в понятное исключение. */
class GoCatalogConfigurer @Inject constructor() : CatalogConfigurer {

    override fun configure(sourceId: String, baseUrl: String) {
        try {
            Bind.configure(sourceId, baseUrl)
        } catch (e: Exception) {
            throw IllegalStateException("Не удалось настроить источник «$sourceId»: ${e.message}", e)
        }
    }
}