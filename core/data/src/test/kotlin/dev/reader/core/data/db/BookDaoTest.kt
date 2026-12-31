package dev.reader.core.data.db

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Тесты BookDao на настоящем SQLite (Robolectric, JVM): порядок выборки,
 * семантика upsert (вставка/замена), удаление, точечные обновления.
 */
@RunWith(RobolectricTestRunner::class)
class BookDaoTest {

    private lateinit var db: ReaderDatabase

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, ReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `observeAll returns books sorted by addedAt descending`() = runBlocking {
        db.bookDao().upsert(entity("1", addedAt = 100))
        db.bookDao().upsert(entity("2", addedAt = 300))
        db.bookDao().upsert(entity("3", addedAt = 200))

        val books = db.bookDao().observeAll().first()
        assertEquals(listOf("2", "3", "1"), books.map { it.id })
    }

    @Test
    fun `getById returns entity or null`() = runBlocking {
        db.bookDao().upsert(entity("1"))

        assertEquals("Book 1", db.bookDao().getById("1")?.title)
        assertNull(db.bookDao().getById("missing"))
    }

    @Test
    fun `upsert replaces existing book with same id`() = runBlocking {
        db.bookDao().upsert(entity("1", title = "старое название"))
        db.bookDao().upsert(entity("1", title = "новое название", addedAt = 500))

        val books = db.bookDao().observeAll().first()
        assertEquals(1, books.size)
        assertEquals("новое название", books.single().title)
        assertEquals(500L, books.single().addedAtEpochMs)
    }

    @Test
    fun `deleteById removes book`() = runBlocking {
        db.bookDao().upsert(entity("1"))
        db.bookDao().upsert(entity("2"))

        db.bookDao().deleteById("1")

        assertEquals(listOf("2"), db.bookDao().observeAll().first().map { it.id })
    }

    @Test
    fun `updateProgress changes only progress`() = runBlocking {
        db.bookDao().upsert(entity("1", progress = 10))

        db.bookDao().updateProgress("1", 55)

        val book = db.bookDao().getById("1")!!
        assertEquals(55, book.progressPercent)
        assertEquals("Book 1", book.title)
    }

    @Test
    fun `markOpened changes only lastOpenedAt`() = runBlocking {
        db.bookDao().upsert(entity("1"))

        db.bookDao().markOpened("1", 123456789L)

        val book = db.bookDao().getById("1")!!
        assertEquals(123456789L, book.lastOpenedAtEpochMs)
        assertEquals(0, book.progressPercent)
    }

    @Test
    fun `setFavorite toggles favorite flag only`() = runBlocking {
        db.bookDao().upsert(entity("1"))

        db.bookDao().setFavorite("1", true)
        assertEquals(true, db.bookDao().getById("1")!!.isFavorite)

        db.bookDao().setFavorite("1", false)
        val book = db.bookDao().getById("1")!!
        assertEquals(false, book.isFavorite)
        assertEquals("Book 1", book.title)
    }

    private fun entity(
        id: String,
        title: String = "Book $id",
        addedAt: Long = 0,
        progress: Int = 0,
        isFavorite: Boolean = false,
    ) = BookEntity(
        id = id,
        title = title,
        authorsJson = """["Автор $id"]""",
        format = "EPUB",
        location = "/tmp/$id.epub",
        addedAtEpochMs = addedAt,
        lastOpenedAtEpochMs = null,
        progressPercent = progress,
        downloadUrl = null,
        downloadSizeBytes = 0,
        isFavorite = isFavorite,
    )
}