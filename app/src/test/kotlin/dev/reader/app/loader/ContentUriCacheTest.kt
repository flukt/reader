package dev.reader.app.loader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class ContentUriCacheTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    private val bookBytes = "pdf-содержимое книги".toByteArray()

    private var openCount = 0

    private fun newCache(): ContentUriCache = ContentUriCache(tempDir.root) { uri ->
        openCount++
        assertEquals("content://provider/doc1", uri)
        ByteArrayInputStream(bookBytes)
    }

    @Test
    fun `copies stream into cache file with extension`() {
        val cache = newCache()

        val file = cache.cachedFile("content://provider/doc1", "epub")

        assertTrue(file.exists())
        assertEquals("books", file.parentFile!!.name)
        assertArrayEquals(bookBytes, file.readBytes())
        assertTrue(file.name.endsWith(".epub"))
    }

    @Test
    fun `second call does not re-read stream`() {
        val cache = newCache()

        val first = cache.cachedFile("content://provider/doc1", "epub")
        val second = cache.cachedFile("content://provider/doc1", "epub")

        assertEquals(first, second)
        assertEquals("поток должен быть прочитан один раз", 1, openCount)
    }

    @Test
    fun `different uris map to different files`() {
        val cache = ContentUriCache(tempDir.root) { ByteArrayInputStream(bookBytes) }

        val a = cache.cachedFile("content://provider/docA", "epub")
        val b = cache.cachedFile("content://provider/docB", "epub")

        assertFalse("разные URI — разные файлы", a == b)
    }

    @Test
    fun `blank extension produces file without suffix`() {
        val cache = newCache()

        val file = cache.cachedFile("content://provider/doc1", "")

        assertTrue(file.exists())
        assertFalse(file.name.contains('.'))
    }

    @Test
    fun `no tmp files left after success`() {
        val cache = newCache()

        cache.cachedFile("content://provider/doc1", "epub")

        val leftovers = tempDir.root.walkTopDown().filter { it.name.endsWith(".tmp") }.toList()
        assertTrue(leftovers.isEmpty())
    }
}
