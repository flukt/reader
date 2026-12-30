package dev.reader.core.domain.metadata

/**
 * Извлечение метаданных книги (название/авторы) из файла при импорте.
 * Реализация — в app-слое (парсеры bookio + SAF-кэш); домен остаётся чистым.
 */
interface BookMetadataExtractor {

    /**
     * @param location путь к файлу или content-URI (SAF).
     * @param fileName человекочитаемое имя файла (для выбора парсера по расширению,
     *                 когда у content-URI расширения нет).
     * @return метаданные или null, если формат не поддерживает извлечение
     *         (PDF/DJVU/неизвестный) либо файл не читается. Исключения не бросает:
     *         импорт не должен падать из-за метаданных.
     */
    suspend fun extract(location: String, fileName: String): BookMetadata?
}