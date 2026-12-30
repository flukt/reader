package dev.reader.bookio.api.loader

import dev.reader.bookio.api.model.BookDocument
import dev.reader.core.domain.model.Book

/** Загрузка нейтральной модели книги по записи библиотеки (парсер + источник). */
interface BookDocumentLoader {
    suspend fun load(book: Book): BookDocument
}