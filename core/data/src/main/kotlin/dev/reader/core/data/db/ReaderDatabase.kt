package dev.reader.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [BookEntity::class, NoteEntity::class], version = 4, exportSchema = true)
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun noteDao(): NoteDao

    companion object {
        const val NAME = "reader.db"

        /** v1 → v2: таблица заметок (SQL должен совпадать со схемой, экспортированной Room). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `notes` (" +
                        "`id` TEXT NOT NULL, " +
                        "`bookId` TEXT NOT NULL, " +
                        "`chapterIndex` INTEGER NOT NULL, " +
                        "`quotedText` TEXT NOT NULL, " +
                        "`text` TEXT NOT NULL, " +
                        "`createdAtEpochMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_bookId` ON `notes` (`bookId`)")
            }
        }

        /** v2 → v3: URL и размер загрузки в books (retry из библиотеки). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `downloadUrl` TEXT")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `downloadSizeBytes` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v3 → v4: избранное в books (секция «Избранное» в библиотеке). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `isFavorite` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
