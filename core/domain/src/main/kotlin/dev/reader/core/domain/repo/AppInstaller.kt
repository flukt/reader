package dev.reader.core.domain.repo

/** Установка обновления: скачивание APK по ссылке и запуск системного установщика. */
interface AppInstaller {
    suspend fun install(apkUrl: String)
}
