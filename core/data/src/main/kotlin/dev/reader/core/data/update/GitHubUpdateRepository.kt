package dev.reader.core.data.update

import dev.reader.core.domain.model.AppUpdateInfo
import dev.reader.core.domain.repo.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

/**
 * Проверка обновлений через GitHub Releases API (публичный репозиторий — без токена).
 * Теги релизов вида "v0.0.2"; сравниваются с установленной версией по сегментам
 * ([VersionCompare]). Установленная версия приходит через [installedVersionProvider]
 * (в проде — PackageManager, в тестах — фикстура).
 */
class GitHubUpdateRepository @Inject constructor(
    private val client: OkHttpClient,
    private val installedVersionProvider: () -> String,
    private val apiBaseUrl: String = DEFAULT_API_URL,
) : UpdateRepository {

    override suspend fun checkForUpdate(): AppUpdateInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$apiBaseUrl/repos/$OWNER/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("GitHub API вернул код ${response.code}")
            val body = response.body?.string() ?: error("Пустой ответ GitHub API")
            val release = json.decodeFromString<GithubReleaseDto>(body)
            val latestVersion = release.tagName.removePrefix("v")
            AppUpdateInfo(
                updateAvailable = VersionCompare.isNewer(latestVersion, installedVersionProvider()),
                latestVersion = release.tagName,
                // Из ассетов берём первый APK (релиз публикует один — arm64).
                apkUrl = release.assets
                    .firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                    ?.browserDownloadUrl,
            )
        }
    }

    private companion object {
        const val OWNER = "flukt"
        const val REPO = "reader"
        const val DEFAULT_API_URL = "https://api.github.com"
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
internal data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val assets: List<GithubAssetDto> = emptyList(),
)

@Serializable
internal data class GithubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
)
