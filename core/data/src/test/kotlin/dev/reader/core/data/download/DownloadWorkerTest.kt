package dev.reader.core.data.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadWorkerTest {

    @Test
    fun `progress percent computed from totals`() {
        assertEquals(50, DownloadWorker.progressPercent(500, 1000))
        assertEquals(0, DownloadWorker.progressPercent(0, 1000))
        assertEquals(100, DownloadWorker.progressPercent(1000, 1000))
        assertEquals(100, DownloadWorker.progressPercent(2000, 1000)) // ограничено сверху
        assertEquals(-1, DownloadWorker.progressPercent(500, null)) // размер неизвестен
        assertEquals(-1, DownloadWorker.progressPercent(500, 0))
    }

    @Test
    fun `input data roundtrip`() {
        val data = DownloadWorker.inputData("https://example.com/b.fb2", "flibusta:1", 42L)
        assertEquals("https://example.com/b.fb2", data.getString(DownloadWorker.KEY_URL))
        assertEquals("flibusta:1", data.getString(DownloadWorker.KEY_BOOK_ID))
        assertEquals(42L, data.getLong(DownloadWorker.KEY_SIZE_BYTES, -1L))

        val noSize = DownloadWorker.inputData("https://example.com/b.fb2", "flibusta:1", null)
        assertEquals(-1L, noSize.getLong(DownloadWorker.KEY_SIZE_BYTES, -1L))
    }
}
