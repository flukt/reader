package dev.reader.core.data.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Результат загрузки файла книги. */
sealed interface DownloadOutcome {
    /** Файл загружен (после возможной распаковки zip). */
    data class Success(val file: File, val bytesDownloaded: Long) : DownloadOutcome

    /** Сайт вернул HTML-страницу вместо файла (просроченный ключ, страница логина, WAF). */
    data class HtmlPage(val contentType: String?) : DownloadOutcome

    /** Ошибка загрузки. retryable — имеет ли смысл повторить (сеть, 5xx, 429). */
    data class Failed(val message: String, val retryable: Boolean) : DownloadOutcome
}

/**
 * Загрузка файла книги на диск: resume через Range-запросы, прогресс,
 * распаковка однофайловых zip-архивов (flibusta отдаёт fb2 как .fb2.zip).
 *
 * Данные пишутся во временный файл <dir>/<hash(url)>.part; после успеха файл
 * переименовывается в итоговое имя (Content-Disposition → fallback по URL/bookId)
 * или извлекается из архива. При обрыве соединения .part остаётся на диске —
 * следующая попытка продолжит с этого места.
 */
@Singleton
class BookDownloader @Inject constructor(
    private val client: OkHttpClient,
) {
    /**
     * Скачивает [url] в каталог [dir].
     *
     * @param bookId идентификатор книги (fallback-имя файла и каталога).
     * @param knownTotalBytes размер из каталога — fallback, если сервер не отдал Content-Length.
     * @param onProgress прогресс: (загружено байт, всего байт или null если неизвестно).
     */
    suspend fun download(
        url: String,
        dir: File,
        bookId: String,
        knownTotalBytes: Long? = null,
        onProgress: suspend (bytesDone: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        try {
            performDownload(url, dir, bookId, knownTotalBytes, onProgress)
        } catch (e: IOException) {
            // Сетевая ошибка: .part остаётся — следующая попытка продолжит с него.
            DownloadOutcome.Failed(e.message ?: "сетевая ошибка", retryable = true)
        }
    }

    private suspend fun performDownload(
        url: String,
        dir: File,
        bookId: String,
        knownTotalBytes: Long?,
        onProgress: suspend (bytesDone: Long, totalBytes: Long?) -> Unit,
    ): DownloadOutcome {
        if (!dir.isDirectory && !dir.mkdirs()) {
            return DownloadOutcome.Failed("не удалось создать каталог загрузок: ${dir.path}", retryable = false)
        }

        val partFile = File(dir, partFileName(url))
        var startOffset = if (partFile.exists()) partFile.length() else 0L

        val plainRequest = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .build()
        val rangedRequest = if (startOffset > 0) {
            plainRequest.newBuilder().header("Range", "bytes=$startOffset-").build()
        } else {
            plainRequest
        }

        var response = client.newCall(rangedRequest).execute()
        if (response.code == HTTP_RANGE_NOT_SATISFIABLE) {
            // .part устарел (например, докачан, но не переименован) — начинаем заново.
            response.close()
            partFile.delete()
            startOffset = 0
            response = client.newCall(plainRequest).execute()
        }

        response.use { resp ->
            if (!resp.isSuccessful) {
                return DownloadOutcome.Failed(
                    message = "HTTP ${resp.code} для $url",
                    retryable = resp.code >= 500 || resp.code == HTTP_TOO_MANY_REQUESTS || resp.code == HTTP_REQUEST_TIMEOUT,
                )
            }
            val contentType = resp.header("Content-Type")
            if (contentType != null && contentType.contains("text/html", ignoreCase = true)) {
                return DownloadOutcome.HtmlPage(contentType)
            }

            val resuming = resp.code == HTTP_PARTIAL_CONTENT && startOffset > 0
            // На 206 Content-Length — размер фрагмента, а не файла: общий размер берём из Content-Range.
            val total: Long? = if (resuming) {
                parseContentRangeTotal(resp.header("Content-Range")) ?: knownTotalBytes
            } else {
                resp.header("Content-Length")?.toLongOrNull() ?: knownTotalBytes
            }

            val fileName = resolveFileName(resp.header("Content-Disposition"), url, bookId)
            val finalFile = File(dir, fileName)
            val body = resp.body
                ?: return DownloadOutcome.Failed("пустое тело ответа", retryable = true)

            var bytesDone = if (resuming) startOffset else 0L
            try {
                body.byteStream().use { input ->
                    FileOutputStream(partFile, resuming).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_SIZE)
                        var lastReport = bytesDone
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            bytesDone += read
                            if (bytesDone - lastReport >= PROGRESS_STEP_BYTES) {
                                onProgress(bytesDone, total)
                                lastReport = bytesDone
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                // Обрыв при стриминге: .part остаётся для resume.
                return DownloadOutcome.Failed(e.message ?: "обрыв соединения", retryable = true)
            }
            onProgress(bytesDone, total)

            if (bytesDone == 0L) {
                partFile.delete()
                return DownloadOutcome.Failed("сервер вернул пустой файл", retryable = false)
            }
            if (total != null && bytesDone < total) {
                return DownloadOutcome.Failed(
                    "неполная загрузка: $bytesDone из $total байт", retryable = true,
                )
            }

            // Однофайловый zip с книгой внутри — распаковываем (fb2 от flibusta).
            val extracted = extractSingleBookFile(partFile, dir)
            if (extracted != null) {
                partFile.delete()
                return DownloadOutcome.Success(extracted, bytesDone)
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            return DownloadOutcome.Success(finalFile, bytesDone)
        }
    }

    /**
     * Если архив — zip ровно с одной книжной записью (fb2/epub/pdf/djvu), извлекает её
     * и возвращает полученный файл; иначе null (файл остаётся как есть).
     */
    private fun extractSingleBookFile(archive: File, dir: File): File? {
        if (!looksLikeZip(archive)) return null
        return try {
            ZipFile(archive).use { zip ->
                if (zip.size() != 1) return@use null
                val entry = zip.entries().nextElement() // ровно одна запись — size() проверен
                if (entry.isDirectory) return@use null
                val ext = entry.name.substringAfterLast('.', "").lowercase()
                if (ext !in BOOK_EXTENSIONS) return@use null
                val target = File(dir, sanitizeFileName(entry.name))
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                target
            }
        } catch (e: IOException) {
            null // невалидный zip — оставляем файл как есть
        }
    }

    private fun looksLikeZip(file: File): Boolean {
        if (!file.isFile || file.length() < 4) return false
        return file.inputStream().use { input ->
            val magic = ByteArray(2)
            input.read(magic) == 2 &&
                magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()
        }
    }

    companion object {
        /** Браузерный UA: зеркала каталогов отдают 403 на дефолтный UA клиента (см. Go-слой). */
        internal const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        private const val COPY_BUFFER_SIZE = 8 * 1024
        private const val PROGRESS_STEP_BYTES = 128 * 1024L
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HTTP_REQUEST_TIMEOUT = 408

        private const val MAX_NAME_LENGTH = 120
        private const val MAX_EXTENSION_LENGTH = 12

        internal val BOOK_EXTENSIONS = setOf("fb2", "epub", "pdf", "djvu", "djv")
        private val KNOWN_FORMAT_SEGMENTS = setOf("fb2", "epub", "mobi", "pdf", "djvu", "djv", "zip")

        private val FILENAME_RE =
            Regex("""filename\*?=(?:UTF-8''|")?([^";]+)""", RegexOption.IGNORE_CASE)

        /** Имя временного файла .part — стабильный хэш от URL (resume только для того же URL). */
        internal fun partFileName(url: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            val hex = digest.take(8).joinToString("") { "%02x".format(it) }
            return "$hex.part"
        }

        /** Имя файла: Content-Disposition → fallback по URL/bookId; санитизация обязательна. */
        internal fun resolveFileName(contentDisposition: String?, url: String, bookId: String): String {
            val fromHeader = contentDisposition?.let { cd ->
                FILENAME_RE.find(cd)?.groupValues?.get(1)?.trim()
            }?.let(::decodeIfEncoded)
            if (!fromHeader.isNullOrBlank()) return sanitizeFileName(fromHeader)
            return fallbackFileName(url, bookId)
        }

        private fun decodeIfEncoded(name: String): String = try {
            if (name.contains('%')) URLDecoder.decode(name, "UTF-8") else name
        } catch (e: IllegalArgumentException) {
            name
        }

        /**
         * Fallback-имя: <bookId>.<формат>. Формат берём из сегмента URL только если это
         * известный формат (flibusta: /b/<id>/fb2) или расширение сегмента — книжное
         * (host/files/book.epub); иначе (get.php, download) — имя без расширения.
         */
        internal fun fallbackFileName(url: String, bookId: String): String {
            val segment = url.substringAfterLast('/').substringBefore('?').lowercase()
            val base = sanitizeFileName(bookId)
            val ext = segment.substringAfterLast('.', "")
            return when {
                segment in KNOWN_FORMAT_SEGMENTS -> "$base.$segment"
                ext in BOOK_EXTENSIONS -> "$base.$ext"
                else -> base
            }
        }

        /** Убирает разделители путей, управляющие символы и запрещённые знаки; ограничивает длину, сохраняя расширение. */
        internal fun sanitizeFileName(name: String): String {
            val cleaned = name
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .map { if (it.code < 0x20 || it.code == 0x7f) '_' else it }
                .joinToString("")
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .trim()
                .ifBlank { "book" }

            if (cleaned.length <= MAX_NAME_LENGTH) return cleaned
            val dot = cleaned.lastIndexOf('.')
            val ext = if (dot > 0 && cleaned.length - dot <= MAX_EXTENSION_LENGTH) {
                cleaned.substring(dot)
            } else {
                "" // «расширение»-мусор — отбрасываем
            }
            return cleaned.take(MAX_NAME_LENGTH - ext.length) + ext
        }

        /** Итог заголовка Content-Range «bytes 0-99/1234» — общий размер файла. */
        internal fun parseContentRangeTotal(header: String?): Long? {
            val afterSlash = header?.substringAfter('/', missingDelimiterValue = "")?.trim()
            return afterSlash?.toLongOrNull()?.takeIf { it > 0 }
        }
    }
}
