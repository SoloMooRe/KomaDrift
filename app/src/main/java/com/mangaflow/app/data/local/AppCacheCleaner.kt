package com.mangaflow.app.data.local

import android.content.Context
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import com.mangaflow.app.data.repository.MangaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class CacheCleanupResult(
    val freedBytes: Long,
    val remainingBytes: Long
)

/**
 * Safely clears only temporary/cache files:
 * - Old downloaded APK update files (`cacheDir/updates`)
 * - Coil image disk & memory cache (`cacheDir/image_cache`)
 * - WebView HTTP asset cache & stale temp files in `cacheDir` / `externalCacheDir`
 * - In-memory catalog & details caches
 *
 * NEVER touches:
 * - Account logins, Bearer tokens (`SharedPreferences`), or WebView cookies (`dataDir/app_webview`)
 * - Downloaded manga/ranobe chapters (`filesDir/manga_downloads`)
 * - Library, categories, or reading progress (Room DB)
 */
object AppCacheCleaner {

    suspend fun calculateCacheSizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        var total = 0L
        context.cacheDir?.let { total += directorySize(it) }
        context.externalCacheDir?.let { total += directorySize(it) }
        total
    }

    @OptIn(ExperimentalCoilApi::class)
    suspend fun clearSafeCache(
        context: Context,
        repository: MangaRepository
    ): CacheCleanupResult = withContext(Dispatchers.IO) {
        val beforeBytes = calculateCacheSizeBytes(context)

        // 1. Clear Coil memory & disk image caches
        runCatching {
            val loader = Coil.imageLoader(context.applicationContext)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }

        // 2. Delete all contents inside cacheDir (includes reader_frame_cache/, updates/, image_cache/, WebView HTTP cache, temp files)
        context.cacheDir?.let { deleteChildren(it) }
        context.externalCacheDir?.let { deleteChildren(it) }

        // 3. Clear in-memory repository & frame cache indices (catalog, details, chapter lists)
        repository.frameCacheManager?.clearMemoryIndex()
        repository.clearMemoryCaches()

        val afterBytes = calculateCacheSizeBytes(context)
        val freed = (beforeBytes - afterBytes).coerceAtLeast(0L)
        CacheCleanupResult(freedBytes = freed, remainingBytes = afterBytes)
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes Б"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f КБ", bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private fun directorySize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var sum = 0L
        file.listFiles()?.forEach { child ->
            sum += directorySize(child)
        }
        return sum
    }

    private fun deleteChildren(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }
}
