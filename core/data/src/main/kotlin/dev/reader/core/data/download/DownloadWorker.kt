package dev.reader.core.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.repo.DownloadManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
                // Текст ошибки — в outputData: наблюдатель состояний поднимает его
                // для диалога ошибки, в том числе после перезапуска приложения.
                else Result.failure(workDataOf(KEY_ERROR to result.message))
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

        /** Текст ошибки проваленной загрузки (outputData работы). */
        const val KEY_ERROR = "error"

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
        // KEEP: повторная постановка той же книги не дублирует уже идущую загрузку.
        enqueueRequest(link, bookId, ExistingWorkPolicy.KEEP)
    }

    override fun retry(link: DownloadLink, bookId: String) {
        // REPLACE: проваленная (или идущая) работа заменяется новой — это retry из библиотеки.
        enqueueRequest(link, bookId, ExistingWorkPolicy.REPLACE)
    }

    private fun enqueueRequest(link: DownloadLink, bookId: String, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(DownloadWorker.inputData(link.url, bookId, link.sizeBytes.takeIf { it > 0 }))
            .addTag(TAG)
            // WorkInfo в work-runtime 2.9 не отдаёт inputData — идентификатор книги
            // для наблюдателя состояний несётся тегом.
            .addTag(TAG_BOOK_PREFIX + bookId)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "download-$bookId",
            policy,
            request,
        )
    }

    override fun observeStates(): Flow<Map<String, DownloadState>> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG).map { infos ->
            infos.mapNotNull { info ->
                val bookId = info.tags.firstOrNull { it.startsWith(TAG_BOOK_PREFIX) }
                    ?.removePrefix(TAG_BOOK_PREFIX) ?: return@mapNotNull null
                bookId to downloadStateOf(
                    state = info.state,
                    percent = info.progress.getInt(DownloadWorker.KEY_PROGRESS_PERCENT, NO_PERCENT),
                    errorMessage = info.outputData.getString(DownloadWorker.KEY_ERROR),
                )
            }.toMap()
        }

    private companion object {
        const val TAG = "download"

        /** Префикс тега с идентификатором книги (WorkInfo не отдаёт inputData). */
        const val TAG_BOOK_PREFIX = "book-"
        const val NO_PERCENT = -1
    }
}

/**
 * Состояние работы загрузки → доменный [DownloadState]. Чистая функция: тестируется
 * без рантайма WorkManager. FAILED — ошибка с текстом из outputData воркера;
 * ENQUEUED/RUNNING/BLOCKED — загрузка идёт (процент -1 — размер неизвестен).
 */
internal fun downloadStateOf(state: WorkInfo.State, percent: Int, errorMessage: String?): DownloadState = when {
    state == WorkInfo.State.FAILED -> DownloadState.Failed(errorMessage ?: "неизвестная ошибка загрузки")
    state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.RUNNING || state == WorkInfo.State.BLOCKED ->
        DownloadState.InProgress(percent.takeIf { it >= 0 })
    else -> DownloadState.NotStarted
}
