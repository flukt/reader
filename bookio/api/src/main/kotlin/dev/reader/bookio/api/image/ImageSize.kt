package dev.reader.bookio.api.image

/**
 * Размеры изображения из заголовка файла (PNG/JPEG/GIF). Чистый Kotlin —
 * тестируется на JVM без декодирования пикселей. WebP/BMP не поддерживаются:
 * возвращается null, рендер откатывается на заглушку.
 */
object ImageSize {

    data class Size(val widthPx: Int, val heightPx: Int) {
        init {
            require(widthPx > 0 && heightPx > 0) { "size must be positive" }
        }
    }

    /** Размер изображения по байтам заголовка; null — формат не распознан или данные обрезаны. */
    fun parse(bytes: ByteArray?): Size? {
        if (bytes == null || bytes.size < 10) return null
        return pngSize(bytes) ?: jpegSize(bytes) ?: gifSize(bytes)
    }

    private fun pngSize(b: ByteArray): Size? {
        // Сигнатура PNG: 89 50 4E 47 0D 0A 1A 0A; первый чанк — IHDR,
        // ширина/высота — big-endian на смещениях 16 и 20.
        if (b.size < 24) return null
        val signature = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in signature.indices) {
            if ((b[i].toInt() and 0xFF) != signature[i]) return null
        }
        val width = be32(b, 16)
        val height = be32(b, 20)
        return positiveSize(width, height)
    }

    private fun gifSize(b: ByteArray): Size? {
        if (b.size < 10) return null
        val header = String(b, 0, 6, Charsets.US_ASCII)
        if (header != "GIF87a" && header != "GIF89a") return null
        // Логический экран дескриптора: ширина/высота — little-endian на 6 и 8.
        return positiveSize(le16(b, 6), le16(b, 8))
    }

    private fun jpegSize(b: ByteArray): Size? {
        // SOI: FF D8; далее сканируем маркеры до сегмента SOF0..SOF15.
        if (b.size < 4 || (b[0].toInt() and 0xFF) != 0xFF || (b[1].toInt() and 0xFF) != 0xD8) return null
        var pos = 2
        while (pos + 9 < b.size) {
            if ((b[pos].toInt() and 0xFF) != 0xFF) return null // ожидался маркер
            while (pos < b.size && (b[pos].toInt() and 0xFF) == 0xFF) pos++ // fill-байты FF
            if (pos >= b.size) return null
            val marker = b[pos].toInt() and 0xFF
            pos++
            // Одиночные маркеры без тела.
            if (marker == 0x01 || marker in 0xD0..0xD7) continue
            if (pos + 2 > b.size) return null
            val length = be16(b, pos)
            // SOF: длина(2)+точность(1)+высота(2)+ширина(2); кроме DHT(C4), JPG(C8), DAC(CC).
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                return positiveSize(be16(b, pos + 5), be16(b, pos + 3))
            }
            pos += length // пропуск сегмента (длина включает свои 2 байта)
        }
        return null
    }

    private fun positiveSize(width: Int, height: Int): Size? =
        if (width > 0 && height > 0) Size(width, height) else null

    private fun be16(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 8) or (b[offset + 1].toInt() and 0xFF)

    private fun le16(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun be32(b: ByteArray, offset: Int): Int =
        (be16(b, offset) shl 16) or be16(b, offset + 2)
}
