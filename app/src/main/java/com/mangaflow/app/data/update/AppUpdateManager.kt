package com.mangaflow.app.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.JsonParser
import com.mangaflow.app.BuildConfig
import com.mangaflow.app.data.local.AppPreferences
import com.mangaflow.app.data.source.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class ReleaseUpdateInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data object Checking : UpdateUiState()
    data class UpToDate(val currentVersion: String) : UpdateUiState()
    data class Available(val release: ReleaseUpdateInfo) : UpdateUiState()
    data class Downloading(
        val release: ReleaseUpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState() {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class ReadyToInstall(val release: ReleaseUpdateInfo, val apkFile: File) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}

class AppUpdateManager(
    private val context: Context,
    private val client: OkHttpClient,
    private val preferences: AppPreferences
) {
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    fun dismissDialog() {
        if (_state.value !is UpdateUiState.Downloading) {
            _state.value = UpdateUiState.Idle
        }
    }

    suspend fun checkForUpdates(silentIfUpToDate: Boolean = false) {
        val repoSlug = normalizeRepoSlug(preferences.githubRepo.value)
        if (repoSlug == null) {
            if (!silentIfUpToDate) {
                _state.value = UpdateUiState.Error(
                    "Некорректный адрес репозитория. Укажите в формате owner/repo (например: user/KomaDrift)."
                )
            }
            return
        }
        if (repoSlug.startsWith("your-username/", ignoreCase = true)) {
            if (!silentIfUpToDate) {
                _state.value = UpdateUiState.Error(
                    "Укажите ваш GitHub-репозиторий (owner/repo) в настройках обновлений ниже."
                )
            }
            return
        }

        if (!silentIfUpToDate) {
            _state.value = UpdateUiState.Checking
        }

        try {
            val release = fetchLatestRelease(repoSlug)
            if (release == null) {
                if (!silentIfUpToDate) {
                    _state.value = UpdateUiState.Error("В репозитории $repoSlug пока нет опубликованных релизов.")
                }
                return
            }

            if (isNewerVersion(release.versionName, BuildConfig.VERSION_NAME)) {
                _state.value = UpdateUiState.Available(release)
            } else {
                if (!silentIfUpToDate) {
                    _state.value = UpdateUiState.UpToDate(BuildConfig.VERSION_NAME)
                }
            }
        } catch (e: Exception) {
            if (!silentIfUpToDate) {
                _state.value = UpdateUiState.Error(e.message ?: "Ошибка проверки обновлений")
            }
        }
    }

    private suspend fun fetchLatestRelease(repoSlug: String): ReleaseUpdateInfo? = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$repoSlug/releases/latest"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext null
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("GitHub API вернул HTTP ${resp.code}")
            }
            parseReleaseJson(body)
        }
    }

    suspend fun downloadUpdate(release: ReleaseUpdateInfo) {
        if (release.apkDownloadUrl.isBlank()) {
            _state.value = UpdateUiState.Error("В релизе ${release.tagName} не найден APK-файл.")
            return
        }

        _state.value = UpdateUiState.Downloading(release, 0L, release.apkSizeBytes)
        try {
            val outFile = withContext(Dispatchers.IO) {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                updatesDir.listFiles()?.forEach { it.delete() }
                val target = File(updatesDir, "KomaDrift-${release.versionName}.apk")

                val req = Request.Builder()
                    .url(release.apkDownloadUrl)
                    .header("Accept", "application/octet-stream")
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Ошибка загрузки APK (HTTP ${resp.code})")
                    }
                    val body = resp.body ?: throw IllegalStateException("Пустой файл обновления")
                    val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                    var downloaded = 0L
                    var lastEmit = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(target).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L || downloaded == total) {
                                    lastEmit = now
                                    _state.value = UpdateUiState.Downloading(release, downloaded, total)
                                }
                            }
                        }
                    }
                }
                target
            }

            _state.value = UpdateUiState.ReadyToInstall(release, outFile)
            launchApkInstaller(outFile)
        } catch (e: Exception) {
            _state.value = UpdateUiState.Error(e.message ?: "Не удалось скачать обновление")
        }
    }

    fun launchApkInstaller(apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
        return true
    }

    companion object {
        fun normalizeRepoSlug(raw: String): String? {
            val cleaned = raw.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .removeSuffix(".git")
                .trim('/')
            val parts = cleaned.split("/")
            if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
            val validPattern = Regex("^[A-Za-z0-9_.-]+$")
            if (!validPattern.matches(parts[0]) || !validPattern.matches(parts[1])) return null
            return "${parts[0]}/${parts[1]}"
        }

        fun parseReleaseJson(rawJson: String): ReleaseUpdateInfo? {
            val root = JsonParser.parseString(rawJson).asJsonObject
            val tagName = root.str("tag_name")
            if (tagName.isBlank()) return null
            val versionName = tagName.trim().removePrefix("v").removePrefix("V")
            val title = root.str("name").ifBlank { "KomaDrift $tagName" }
            val changelog = root.str("body").ifBlank { "Улучшения стабильности и новые функции." }
            val htmlUrl = root.str("html_url")

            var apkUrl = ""
            var apkName = "KomaDrift.apk"
            var apkSize = 0L
            root.getAsJsonArray("assets")?.forEach { el ->
                val asset = el.asJsonObject
                val name = asset.str("name")
                val dl = asset.str("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank() && apkUrl.isBlank()) {
                    apkUrl = dl
                    apkName = name
                    apkSize = asset.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                }
            }

            return ReleaseUpdateInfo(
                tagName = tagName,
                versionName = versionName,
                title = title,
                changelog = changelog,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                htmlUrl = htmlUrl
            )
        }

        fun isNewerVersion(remote: String, current: String): Boolean {
            val rParts = parseVersionParts(remote)
            val cParts = parseVersionParts(current)
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        private fun parseVersionParts(version: String): List<Int> {
            val clean = version.trim().removePrefix("v").removePrefix("V").substringBefore("-")
            return clean.split(".").map { part ->
                Regex("^\\d+").find(part)?.value?.toIntOrNull() ?: 0
            }
        }
    }
}
