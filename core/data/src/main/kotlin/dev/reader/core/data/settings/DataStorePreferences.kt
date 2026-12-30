package dev.reader.core.data.settings

import android.content.Context
import java.io.File

/** Файл preferences DataStore в приватной директории приложения. */
object DataStorePreferences {
    const val FILE_NAME = "reader_settings.preferences_pb"

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)
}