package dev.reader.core.domain.model

/**
 * Результат проверки обновлений приложения по релизам GitHub.
 *
 * @param updateAvailable есть ли в релизах версия новее установленной;
 * @param latestVersion тег последнего релиза (например "v0.0.2");
 * @param apkUrl прямая ссылка на APK-ассет релиза (null — если APK в релизе нет).
 */
data class AppUpdateInfo(
    val updateAvailable: Boolean,
    val latestVersion: String,
    val apkUrl: String?,
)
