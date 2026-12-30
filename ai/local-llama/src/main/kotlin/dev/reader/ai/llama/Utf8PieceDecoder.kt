package dev.reader.ai.llama

private const val REPLACEMENT = '\uFFFD'

/**
 * Инкрементальный декодер UTF-8 для piece'ов токенов llama.cpp.
 *
 * Зачем буферизация: BPE-токены могут разрывать многобайтовые UTF-8
 * последовательности между границами — `llama_token_to_piece` копирует сырые
 * байты токена как есть, поэтому хвост неполной последовательности попадает в
 * один piece, а продолжение — в следующий (наблюдено на устройстве: эмодзи
 * «🙂» разрезан на два piece, ведущий байт 0xF0 выводился как «ð»).
 * Декодер хранит неполный хвост до прихода следующего piece.
 *
 * Валидация строгая (RFC 3629): без overlong-кодировок, без суррогатов,
 * кодовые точки <= U+10FFFF; невалидные байты заменяются на U+FFFD
 * (восстановление как в WHATWG UTF-8 decoder: шаг в 1 байт).
 */
internal class Utf8PieceDecoder {

    private var pending = byteArrayOf() // неполный хвост предыдущего piece (до 3 байт)

    /**
     * Декодирует piece: возвращает декодированный префикс, неполный хвост
     * буферизует до следующего вызова. Пустой piece — пустая строка.
     */
    fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val buf = if (pending.isEmpty()) bytes else pending + bytes
        pending = byteArrayOf()

        val sb = StringBuilder(buf.size)
        var i = 0
        while (i < buf.size) {
            val lead = buf[i].toInt() and 0xFF
            // Параметры последовательности по ведущему байту: длина и диапазон
            // второго байта (отсечены overlong, суррогаты и cp > U+10FFFF).
            val need: Int
            val lo: Int
            val hi: Int
            when (lead) {
                in 0x00..0x7F -> {
                    sb.append(lead.toChar())
                    i += 1
                    continue
                }
                in 0xC2..0xDF -> { need = 2; lo = 0x80; hi = 0xBF }
                0xE0 -> { need = 3; lo = 0xA0; hi = 0xBF } // E0 80..9F — overlong
                0xED -> { need = 3; lo = 0x80; hi = 0x9F } // ED A0..BF — суррогаты
                in 0xE1..0xEC, in 0xEE..0xEF -> { need = 3; lo = 0x80; hi = 0xBF }
                0xF0 -> { need = 4; lo = 0x90; hi = 0xBF } // F0 80..8F — overlong
                in 0xF1..0xF3 -> { need = 4; lo = 0x80; hi = 0xBF }
                0xF4 -> { need = 4; lo = 0x80; hi = 0x8F } // F4 90..BF — cp > U+10FFFF
                else -> {
                    sb.append(REPLACEMENT) // осиротевший continuation / невалидный ведущий байт
                    i += 1
                    continue
                }
            }

            // Сколько байт последовательности уже есть в буфере и все ли валидны.
            // Специальный диапазон [lo, hi] — только для ВТОРОГО байта (отсечения
            // overlong/суррогатов/>U+10FFFF); остальные continuation-байты — общий 0x80..0xBF.
            val available = minOf(need - 1, buf.size - i - 1)
            var valid = true
            for (k in 1..available) {
                val c = buf[i + k].toInt() and 0xFF
                val cLo = if (k == 1) lo else 0x80
                val cHi = if (k == 1) hi else 0xBF
                if (c < cLo || c > cHi) {
                    valid = false
                    break
                }
            }
            when {
                !valid -> {
                    // Невалидный continuation: U+FFFD за ведущий байт, далее с 1-го байта.
                    sb.append(REPLACEMENT)
                    i += 1
                }
                available < need - 1 -> {
                    // Неполная, но валидная последовательность — ждём следующий piece.
                    pending = buf.copyOfRange(i, buf.size)
                    i = buf.size
                }
                else -> {
                    val cp = codePoint(lead, buf, i, need)
                    if (cp < 0x10000) {
                        sb.append(cp.toChar())
                    } else {
                        val v = cp - 0x10000
                        sb.append((0xD800 + (v shr 10)).toChar())
                        sb.append((0xDC00 + (v and 0x3FF)).toChar())
                    }
                    i += need
                }
            }
        }
        return sb.toString()
    }

    /**
     * Конец потока: неполный хвост уже никогда не завершится — один U+FFFD.
     * Повторный вызов при пустом буфере — пустая строка.
     */
    fun flush(): String {
        if (pending.isEmpty()) return ""
        pending = byteArrayOf()
        return REPLACEMENT.toString()
    }

    private fun codePoint(lead: Int, buf: ByteArray, start: Int, need: Int): Int = when (need) {
        2 -> ((lead and 0x1F) shl 6) or (buf[start + 1].toInt() and 0x3F)
        3 -> ((lead and 0x0F) shl 12) or ((buf[start + 1].toInt() and 0x3F) shl 6) or
            (buf[start + 2].toInt() and 0x3F)
        else -> ((lead and 0x07) shl 18) or ((buf[start + 1].toInt() and 0x3F) shl 12) or
            ((buf[start + 2].toInt() and 0x3F) shl 6) or (buf[start + 3].toInt() and 0x3F)
    }
}
