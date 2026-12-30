package dev.reader.core.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.repo.DownloadManager
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Воркер скачивания книги: делегирует [DownloadCoordinator], прогресс отдаёт через
 * setProgressAsync (процент, байты). Зависимости берутся через Hilt EntryPoint —
 * hilt-work в проекте не подключён.
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL)
        val bookId = inputData.getString(KEY_BOOK_ID)
        if (url.isNullOrBlank() || bookId.isNullOrBlank()) {
            return Result.failure()
        }
        val sizeBytes = inputData.getLong(KEY_SIZE_BYTES, NO_SIZE).takeIf { it != NO_SIZE }

        val coordinator = EntryPoints.get(applicationContext, DownloadEntryPoint::class.java)
            .downloadCoordinator()

        val result = runCatching {
            coordinator.download(
                rootDir = File(applicationContext.filesDir, DOWNLOADS_SUBDIR),
                url = url,
                bookId = bookId,
                sizeBytes = sizeBytes,
                onProgress = { done, total -> reportProgress(done, total) },
            )
        }.getOrElse {
            DownloadResult.Failure(it.message ?: "неизвестная ошибка загрузки", retryable = false)
        }

        return when (result) {
            is DownloadResult.Success -> Result.success()
            is DownloadResult.Failure ->
                if (result.retryable && runAttemptCount < MAX_ATTEMPTS) Result.retry()
                else Result.failure()
        }
    }

    private fun reportProgress(bytesDone: Long, totalBytes: Long?) {
        setProgressAsync(
            workDataOf(
                KEY_PROGRESS_PERCENT to progressPercent(bytesDone, totalBytes),
                KEY_BYTES_DONE to bytesDone,
                KEY_TOTAL_BYTES to (totalBytes ?: NO_SIZE),
            ),
        )
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_BOOK_ID = "bookId"
        const val KEY_SIZE_BYTES = "sizeBytes"
        const val KEY_PROGRESS_PERCENT = "progressPercent"
        const val KEY_BYTES_DONE = "bytesDone"
        const val KEY_TOTAL_BYTES = "totalBytes"

        /** Подкаталог filesDir для скачанных книг. */
        internal const val DOWNLOADS_SUBDIR = "downloads"

        private const val NO_SIZE = -1L

        /** Первичная попытка + до трёх повторов с экспоненциальным backoff WorkManager. */
        private const val MAX_ATTEMPTS = 4

        /** Процент прогресса; -1 — общий размер неизвестен (прогресс не определён). */
        internal fun progressPercent(bytesDone: Long, totalBytes: Long?): Int =
            if (totalBytes != null && totalBytes > 0) {
                (bytesDone * 100 / totalBytes).toInt().coerceIn(0, 100)
            } else {
                -1
            }

        fun inputData(url: String, bookId: String, sizeBytes: Long?): Data =
            Data.Builder()
                .putString(KEY_URL, url)
                .putString(KEY_BOOK_ID, bookId)
                .putLong(KEY_SIZE_BYTES, sizeBytes ?: NO_SIZE)
                .build()
    }
}

/** Hilt EntryPoint для воркера: зависимости без hilt-work. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface DownloadEntryPoint {
    fun downloadCoordinator(): DownloadCoordinator
}

/** Реализация [DownloadManager] поверх WorkManager. */
@Singleton
class WorkManagerDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : DownloadManager {

    override fun enqueue(link: DownloadLink, bookId: String) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(DownloadWorker.inputData(link.url, bookId, link.sizeBytes.takeIf { it > 0 }))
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
