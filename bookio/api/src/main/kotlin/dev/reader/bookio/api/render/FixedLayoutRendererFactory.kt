package dev.reader.bookio.api.render

import dev.reader.bookio.api.source.BookSource

/**
 * Фабрика рендереров фиксированных форматов (PDF, DJVU).
 *
 * Порт в [dev.reader.bookio.api]: читалка ([dev.reader.feature.reader]) работает
 * только с этим интерфейсом и не знает о модулях bookio:pdf / bookio:djvu;
 * конкретные фабрики привязываются в DI приложения (app).
 */
interface FixedLayoutRendererFactory {

    /** Поддерживает ли формат с таким расширением файла (без точки, в нижнем регистре). */
    fun supportsExtension(extension: String): Boolean

    /**
     * Открывает постраничный рендерер книги.
     *
     * @param source файл на диске или content-URI (SAF);
     * @param extension расширение файла — вызывающая сторона определяет его по
     *   формату книги ([dev.reader.core.domain.model.BookFormat]) либо по имени файла,
     *   так как у непрозрачных content-URI расширения может не быть.
     */
    fun open(source: BookSource, extension: String): FixedLayoutRenderer
}

/**
 * Композиция нескольких фабрик: выбор реализации по расширению файла.
 * Если ни одна фабрика формат не поддерживает — [IllegalArgumentException].
 */
class CompositeFixedLayoutRendererFactory(
    private val factories: List<FixedLayoutRendererFactory>,
) : FixedLayoutRendererFactory {

    override fun supportsExtension(extension: String): Boolean =
        factories.any { it.supportsExtension(extension) }

    override fun open(source: BookSource, extension: String): FixedLayoutRenderer {
        val factory = factories.firstOrNull { it.supportsExtension(extension) }
            ?: throw IllegalArgumentException("Фиксированный формат «$extension» не поддерживается рендером")
        return factory.open(source, extension)
    }
}
