package dev.reader.bookio.fb2

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Чтение FB2-XML с определением кодировки.
 *
 * Файлы FB2 из интернета часто в windows-1251/koi8-r: чтение как UTF-8 превращает
 * всю кириллицу в U+FFFD («ромбы со знаком вопроса»). Порядок определения:
 * BOM → `encoding="..."` в XML-декларации → дефолт UTF-8.
 *
 * Декодирование строгое; при сбое (например, файл объявляет UTF-8, а байты —
 * windows-1251 — типичный мислейбл русских книг) — fallback на windows-1251,
 * а затем REPLACE-режим: читалка не должна падать на битых байтах.
 */
internal object Fb2XmlReader {

    private const val DECLARATION_SCAN_BYTES = 1024
    private val WINDOWS_1251: Charset by lazy { Charset.forName("windows-1251") }

    fun read(file: File): String = decode(file.readBytes())

    internal fun decode(bytes: ByteArray): String {
        // 1. BOM приоритетнее декларации (спецификация XML).
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return strictOrReplace(bytes.drop(3).toByteArray(), Charsets.UTF_8)
        }
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return strictOrReplace(bytes.drop(2).toByteArray(), Charsets.UTF_16LE)
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return strictOrReplace(bytes.drop(2).toByteArray(), Charsets.UTF_16BE)
            }
        }

        // 2. Декларация encoding="..." — сканируем первые байты как ISO-8859-1
        // (байт-сохраняющее представление: латиница декларации читается в любой кодировке).
        val head = String(bytes.copyOf(minOf(bytes.size, DECLARATION_SCAN_BYTES)), Charsets.ISO_8859_1)
        val declaredName = Regex("""encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(head)?.groupValues?.get(1)?.trim()
        val charset = declaredName?.let { name -> runCatching { Charset.forName(name) }.getOrNull() }

        // 3. Дефолт — UTF-8 (спецификация FB2).
        return strictOrReplace(bytes, charset ?: Charsets.UTF_8)
    }

    /** Строгий декод; при сбое — windows-1251 (мислейбл), затем REPLACE без исключений. */
    private fun strictOrReplace(bytes: ByteArray, charset: Charset): String {
        strictDecode(bytes, charset)?.let { return it }
        if (charset != WINDOWS_1251) {
            strictDecode(bytes, WINDOWS_1251)?.let { return it }
        }
        // Битые байты, не подходящие ни под одну кодировку: REPLACE (U+FFFD), но не краш.
        return bytes.toString(charset)
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? = runCatching {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()
}