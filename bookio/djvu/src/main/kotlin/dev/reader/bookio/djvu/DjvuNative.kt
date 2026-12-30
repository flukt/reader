package dev.reader.bookio.djvu

/**
 * Нативные объявления JNI для DjVuLibre-обёртки.
 * TODO(реализация): CMakeLists.txt + cpp/djvu_jni.cpp с реализацией decodePage.
 *  Отложен: DjVuLibre — GPL v2+, нужно решение по лицензии (ADR).
 */
internal object DjvuNative {
    // TODO(реализация): System.loadLibrary("reader_djvu") при инициализации.

    external fun decodePage(path: String, pageIndex: Int, widthPx: Int, heightPx: Int): ByteArray?
}