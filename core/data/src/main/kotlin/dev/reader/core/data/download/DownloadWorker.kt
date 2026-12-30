package dev.reader.core.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.repo.DownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Воркер скачивания книги. Скелет: реальная загрузка через OkHttp с resume — TODO.
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString(KEY_URL)
        val bookId = inputData.getString(KEY_BOOK_ID)
        if (url.isNullOrBlank() || bookId.isNullOrBlank()) {
            return@withContext Result.failure()
        }
        // TODO(реализация): скачивание с прогрессом и resume, сохранение в filesDir,
        //  обновление Book.location через BookRepository.
        Result.success()
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_BOOK_ID = "bookId"

        fun inputData(url: String, bookId: String): Data =
            Data.Builder()
                .putString(KEY_URL, url)
                .putString(KEY_BOOK_ID, bookId)
                .build()
    }
}

/** Реализация [DownloadManager] поверх WorkManager. */
@Singleton
class WorkManagerDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : DownloadManager {

    override fun enqueue(link: DownloadLink, bookId: String) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(DownloadWorker.inputData(link.url, bookId))
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "download-$bookId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private companion object {
        const val TAG = "download"
    }
}