package dev.reader.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.reader.core.data.db.BookDao
import dev.reader.core.data.db.NoteDao
import dev.reader.core.data.db.ReaderDatabase
import dev.reader.core.data.settings.DataStorePreferences
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun readerDatabase(@ApplicationContext context: Context): ReaderDatabase =
        Room.databaseBuilder(context, ReaderDatabase::class.java, ReaderDatabase.NAME)
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3, ReaderDatabase.MIGRATION_3_4)
            .build()

    @Provides
    fun bookDao(database: ReaderDatabase): BookDao = database.bookDao()

    @Provides
    fun noteDao(database: ReaderDatabase): NoteDao = database.noteDao()

    @Provides
    @Singleton
    fun preferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { DataStorePreferences.file(context) }

    /**
     * Клиент загрузок каталогов. Общий callTimeout не ставим: CDN медленные, а таймаут
     * должен быть на чтение (socket read), а не на весь вызов. User-Agent проставляется
     * в BookDownloader по запросу.
     */
    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
}