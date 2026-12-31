package dev.reader.core.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Тест миграций на настоящем SQLite (Robolectric): база создаётся «вручную»
 * по экспортированной схеме v1 (schemas/.../1.json: таблица books + identity hash),
 * затем открывается Room с цепочкой [ReaderDatabase.MIGRATION_1_2],
 * [ReaderDatabase.MIGRATION_2_3] и [ReaderDatabase.MIGRATION_3_4]. Room валидирует
 * итоговую схему против скомпилированной v4 — расхождение уронило бы тест.
 */
@RunWith(RobolectricTestRunner::class)
class ReaderDatabaseMigrationTest {

    private lateinit var context: Context
    private lateinit var dbFile: File
    private var roomDb: ReaderDatabase? = null

    @Before
    fun setup() {
        context = RuntimeEnvironment.getApplication()
        dbFile = context.getDatabasePath(DB_NAME)
        dbFile.parentFile?.mkdirs()
        dbFile.delete()
    }

    @After
    fun teardown() {
        roomDb?.close()
        dbFile.delete()
    }

    @Test
    fun `migration keeps books and enables notes`() = runBlocking {
        createV1Database()

        val db = Room.databaseBuilder(context, ReaderDatabase::class.java, DB_NAME)
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3, ReaderDatabase.MIGRATION_3_4)
            .build()
        roomDb = db

        // Книги уцелели после миграции.
        val books = db.bookDao().observeAll().first()
        assertEquals(1, books.size)
        assertEquals("book-1", books.single().id)
        assertEquals("Война и мир", books.single().title)
        assertEquals(42, books.single().progressPercent)

        // Таблица notes создана миграцией и работает.
        db.noteDao().upsert(
            NoteEntity(
                id = "note-1",
                bookId = "book-1",
                chapterIndex = 0,
                quotedText = "цитата",
                text = "заметка",
                createdAtEpochMs = 100,
            ),
        )
        val notes = db.noteDao().observeForBook("book-1").first()
        assertEquals(1, notes.size)
        assertEquals("заметка", notes.single().text)
    }

    @Test
    fun `migration is idempotent - reopen after migration succeeds`() = runBlocking {
        createV1Database()

        val first = Room.databaseBuilder(context, ReaderDatabase::class.java, DB_NAME)
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3, ReaderDatabase.MIGRATION_3_4)
            .build()
        first.noteDao().upsert(
            NoteEntity("note-1", "book-1", 0, "цитата", "заметка", 100),
        )
        first.close()

        // Повторное открытие (миграция уже применена) не падает: DDL с IF NOT EXISTS.
        val second = Room.databaseBuilder(context, ReaderDatabase::class.java, DB_NAME)
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3, ReaderDatabase.MIGRATION_3_4)
            .build()
        roomDb = second

        assertEquals(1, second.noteDao().observeForBook("book-1").first().size)
    }

    @Test
    fun `migration chain v1 to v4 keeps books and download fields`() = runBlocking {
        createV1Database()

        val db = Room.databaseBuilder(context, ReaderDatabase::class.java, DB_NAME)
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3, ReaderDatabase.MIGRATION_3_4)
            .build()
        roomDb = db

        // Книги уцелели; новые колонки заполнены дефолтами миграции.
        val book = db.bookDao().observeAll().first().single()
        assertEquals("book-1", book.id)
        assertEquals(null, book.downloadUrl)
        assertEquals(0L, book.downloadSizeBytes)
        assertEquals(false, book.isFavorite)

        // Колонки записи/чтения работают (retry из библиотеки опирается на них).
        db.bookDao().upsert(book.copy(downloadUrl = "https://example.com/b.epub", downloadSizeBytes = 2048))
        val updated = db.bookDao().observeAll().first().single()
        assertEquals("https://example.com/b.epub", updated.downloadUrl)
        assertEquals(2048L, updated.downloadSizeBytes)

        // Избранное переключается и переживает чтение.
        db.bookDao().setFavorite("book-1", true)
        assertEquals(true, db.bookDao().observeAll().first().single().isFavorite)
    }

    /** База «как после установки v1»: books + room_master_table с hash схемы v1. */
    private fun createV1Database() {
        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        // DDL из schemas/dev.reader.core.data.db.ReaderDatabase/1.json (v1).
        raw.execSQL(
            "CREATE TABLE IF NOT EXISTS `books` (" +
                "`id` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`authorsJson` TEXT NOT NULL, " +
                "`format` TEXT NOT NULL, " +
                "`location` TEXT, " +
                "`addedAtEpochMs` INTEGER NOT NULL, " +
                "`lastOpenedAtEpochMs` INTEGER, " +
                "`progressPercent` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        raw.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        raw.execSQL(
            "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                "VALUES(42, '333d6e47d33e8be482198f5815034670')",
        )
        raw.execSQL(
            "INSERT INTO books (id, title, authorsJson, format, location, addedAtEpochMs," +
                " lastOpenedAtEpochMs, progressPercent) VALUES " +
                "('book-1', 'Война и мир', '[\"Толстой\"]', 'EPUB', '/tmp/book-1.epub', 100, NULL, 42)",
        )
        // Версия БД v1: без неё SQLiteOpenHelper считает базу новой и уходит в onCreate
        // (валидация схемы вместо миграций).
        raw.version = 1
        raw.close()
    }

    private companion object {
        const val DB_NAME = "reader-migration-test.db"
    }
}