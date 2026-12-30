package dev.reader.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [BookEntity::class], version = 1, exportSchema = true)
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    companion object {
        const val NAME = "reader.db"
    }
}