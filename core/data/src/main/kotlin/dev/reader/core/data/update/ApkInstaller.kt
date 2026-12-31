package dev.reader.core.data.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.reader.core.domain.repo.AppInstaller
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Скачивание APK обновления в целевой каталог; повторный запуск перезаписывает файл. */
internal class ApkDownloader(private val client: OkHttpClient) {

    fun download(apkUrl: String, targetDir: File): File {
        val file = File(targetDir, UPDATE_FILE)
        val request = Request.Builder().url(apkUrl).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Не удалось скачать обновление: код ${response.code}")
            val body = response.body ?: error("Пустой ответ при скачивании обновления")
            file.outputStream().use { out -> body.byteStream().use { input -> input.copyTo(out) } }
        }
        return file
    }

    private companion object {
        const val UPDATE_FILE = "reader-update.apk"
    }
}

/**
 * Установка обновления: APK скачивается в filesDir/updates и открывается системным
 * установщиком через FileProvider (провайдер зарегистрирован в манифесте app-модуля,
 * authority "<packageName>.fileprovider"). Право «установка неизвестных приложений»
 * (REQUEST_INSTALL_PACKAGES) пользователь подтверждает в самом установщике.
 */
class ApkInstaller @Inject constructor(
    client: OkHttpClient,
    @ApplicationContext private val context: Context,
) : AppInstaller {

    private val downloader = ApkDownloader(client)

    override suspend fun install(apkUrl: String) = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, UPDATE_DIR).apply { mkdirs() }
        val file = downloader.download(apkUrl, dir)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private companion object {
        const val UPDATE_DIR = "updates"
    }
}
