package dev.reader.app.loader

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Кэш-копия книги из content-URI (SAF) в каталог кэша приложения.
 *
 * SAF отдаёт непрозрачный URI: парсеры работают с файлами, а сам URI может
 * стать недоступным позже (разрешение не сохранено). Копия хранится под
 * SHA-1-хэшем URI — повторное открытие книги поток не перечитывает.
 *
 * @param cacheDir корень кэша приложения (context.cacheDir);
 * @param openStream открытие потока чтения по URI (в проде — ContentResolver).
 */
class ContentUriCache(
    private val cacheDir: File,
    private val openStream: (String) -> InputStream,
) {

    /** Возвращает файл с копией книги; поток читается только при первом вызове. */
    fun cachedFile(uri: String, extension: String): File {
        val dir = File(cacheDir, "books").apply { mkdirs() }
        val baseName = sha1Hex(uri)
        val fileName = if (extension.isBlank()) baseName else "$baseName.$extension"

        val file = File(dir, fileName)
        if (file.exists() && file.length() > 0) return file

        // Пишем во временный файл и переименовываем — защита от частичной копии при сбое.
        val tmp = File(dir, "$fileName.tmp")
        openStream(uri).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        if (!tmp.renameTo(file)) {
            tmp.delete()
            error("Не удалось закэшировать книгу: $uri")
        }
        return file
    }

    private fun sha1Hex(input: String): String =
        MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
