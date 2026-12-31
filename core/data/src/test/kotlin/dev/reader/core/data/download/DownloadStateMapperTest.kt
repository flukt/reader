package dev.reader.core.data.download

import androidx.work.WorkInfo
import dev.reader.core.domain.model.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Test

/** Маппер состояний работ загрузки: чистая логика без рантайма WorkManager. */
class DownloadStateMapperTest {

    @Test
    fun `failed carries error message`() {
        assertEquals(
            DownloadState.Failed("соединение сброшено"),
            downloadStateOf(WorkInfo.State.FAILED, -1, "соединение сброшено"),
        )
    }

    @Test
    fun `failed without message gets fallback text`() {
        assertEquals(
            DownloadState.Failed("неизвестная ошибка загрузки"),
            downloadStateOf(WorkInfo.State.FAILED, -1, null),
        )
    }

    @Test
    fun `running states map to in progress with percent`() {
        for (state in listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)) {
            assertEquals(DownloadState.InProgress(42), downloadStateOf(state, 42, null))
        }
    }

    @Test
    fun `unknown size maps to in progress without percent`() {
        assertEquals(DownloadState.InProgress(null), downloadStateOf(WorkInfo.State.RUNNING, -1, null))
    }

    @Test
    fun `finished and cancelled map to not started`() {
        assertEquals(DownloadState.NotStarted, downloadStateOf(WorkInfo.State.SUCCEEDED, 100, null))
        assertEquals(DownloadState.NotStarted, downloadStateOf(WorkInfo.State.CANCELLED, 50, null))
    }
}
