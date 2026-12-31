package dev.reader.core.domain.repo

import dev.reader.core.domain.model.AppUpdateInfo

/** Проверка обновлений приложения (реализация — GitHub Releases). */
interface UpdateRepository {
    suspend fun checkForUpdate(): AppUpdateInfo
}
