package dev.reader.bookio.epub

import java.io.File
import java.util.zip.ZipFile

/** Абстракция доступа к записям EPUB-архива (для тестируемости). */
internal interface EpubArchive {
    /** Читает запись как текст; null если записи нет. */
    fun readText(path: String): String?
}

/** Архив на основе java.util.zip.ZipFile. */
internal class ZipFileEpubArchive(private val zipFile: ZipFile) : EpubArchive, AutoCloseable {

    constructor(file: File) : this(ZipFile(file))

    override fun readText(path: String): String? {
        val entry = zipFile.getEntry(path) ?: return null
        return zipFile.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
    }

    override fun close() = zipFile.close()
}