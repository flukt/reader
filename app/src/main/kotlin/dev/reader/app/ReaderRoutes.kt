package dev.reader.app

/**
 * Экранирование ID книги в маршрутах Navigation Compose.
 *
 * ID книги — «sourceId:externalId» (см. AddCatalogBookUseCase); externalId
 * флибусты начинается со «/» («/b/123»). Путь-аргумент маршрута «reader/{bookId}»
 * не матчит значения со слэшем — navigate падал с IllegalArgumentException
 * («Navigation destination ... cannot be found»). Экранируем зарезервированные
 * символы, чтобы ID уместился в один сегмент маршрута, и снимаем экранирование
 * при чтении аргумента обратно.
 *
 * Чистый Kotlin (без android.net.Uri — не доступен в JVM-тестах модуля app);
 * round-trip покрыт ReaderRoutesTest.
 */
object ReaderRoutes {

    /** Маршрут читалки для книги с данным ID (bookId может содержать «/», «?», «#», «%»). */
    fun routeFor(bookId: String): String = "reader/" + escape(bookId)

    /** ID книги из аргумента маршрута (см. [routeFor]). */
    fun bookIdFrom(encodedArg: String): String = unescape(encodedArg)

    // Порядок важен: «%» экранируем первым, при разборе — последним.
    private fun escape(s: String): String = s
        .replace("%", "%25")
        .replace("/", "%2F")
        .replace("?", "%3F")
        .replace("#", "%23")

    private fun unescape(s: String): String = s
        .replace("%3F", "?")
        .replace("%23", "#")
        .replace("%2F", "/")
        .replace("%25", "%")
}
