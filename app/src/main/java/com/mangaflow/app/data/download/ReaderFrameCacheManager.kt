package com.mangaflow.app.data.download

import android.content.Context
import com.mangaflow.app.data.local.AppPreferences
import com.mangaflow.app.data.model.ChapterContent
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.network.ImageValidation
import com.mangaflow.app.data.network.NetworkConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Dedicated 500 MB manga frame cache with strict ordered preloading:
 * 1. Fully preloads all pages of the currently read chapter FIRST.
 * 2. Only AFTER the current chapter finishes completely, preloads the next chapter.
 * 3. Enforces a 500 MB cap — on overflow, clears EVERYTHING in frame cache EXCEPT
 *    the currently read chapter and the next chapter.
 * 4. Runs automatic cleanup once per week (7 days), never touching login data or manual downloads.
 */
class ReaderFrameCacheManager(
    private val context: Context,
    private val client: OkHttpClient,
    private val preferences: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val evictionMutex = Mutex()

    @Volatile
    private var preloadJob: Job? = null

    @Volatile
    var protectedCurrentChapterKey: String? = null
        private set

    @Volatile
    var protectedNextChapterKey: String? = null
        private set

    // In-memory cache of resolved ChapterContent for the preloaded next chapter for instant switching
    private val preloadedChapterContent = ConcurrentHashMap<String, ChapterContent>()

    // Bumped whenever a page finishes caching so ReaderPageImage can react if needed
    private val _cacheVersion = MutableStateFlow(0L)
    val cacheVersion: StateFlow<Long> = _cacheVersion.asStateFlow()

    val cacheRoot: File
        get() = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }

    private fun chapterDirName(chapterKey: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(chapterKey.toByteArray()).joinToString("") { "%02x".format(it) }.take(28)
    }

    private fun chapterDir(chapterKey: String): File =
        File(cacheRoot, chapterDirName(chapterKey))

    fun getCachedPageFile(chapterKey: String, pageIndex: Int): File? {
        val dir = chapterDir(chapterKey)
        if (!dir.exists()) return null
        val prefix = "%04d.".format(pageIndex)
        val match = dir.listFiles()?.firstOrNull {
            it.isFile && it.length() > 0L && it.name.startsWith(prefix) && !it.name.endsWith(".tmp")
        } ?: return null
        if (!ImageValidation.isValidImageFile(match)) {
            runCatching { match.delete() }
            return null
        }
        return match
    }

    fun getPreloadedContent(chapterKey: String): ChapterContent? =
        preloadedChapterContent[chapterKey]

    fun clearMemoryIndex() {
        preloadedChapterContent.clear()
        _cacheVersion.value++
    }

    fun setProtectedChapters(currentChapterKey: String?, nextChapterKey: String?) {
        protectedCurrentChapterKey = currentChapterKey
        protectedNextChapterKey = nextChapterKey
    }

    /**
     * Strictly downloads ALL frames of `currentChapter` first, and ONLY AFTER it completes,
     * resolves and downloads ALL frames of `nextChapter`.
     */
    fun preloadCurrentThenNext(
        currentChapter: ChapterItem,
        currentPages: List<PageItem>,
        nextChapter: ChapterItem?,
        loadChapterContent: suspend (ChapterItem) -> ChapterContent
    ) {
        setProtectedChapters(currentChapter.uniqueKey, nextChapter?.uniqueKey)
        preloadJob?.cancel()
        preloadJob = scope.launch {
            try {
                // PHASE 1: Fully load the currently read chapter FIRST
                preloadPagesForChapter(currentChapter.uniqueKey, currentPages)
                ensureActive()

                // PHASE 2: Only AFTER the current chapter is 100% loaded, preload the next chapter
                if (nextChapter != null) {
                    val nextContent = preloadedChapterContent[nextChapter.uniqueKey]
                        ?: runCatching { loadChapterContent(nextChapter) }.getOrNull()?.also {
                            preloadedChapterContent[nextChapter.uniqueKey] = it
                        }

                    ensureActive()
                    if (nextContent is ChapterContent.Pages && !nextContent.isOffline) {
                        preloadPagesForChapter(nextChapter.uniqueKey, nextContent.pages)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    private suspend fun preloadPagesForChapter(chapterKey: String, pages: List<PageItem>) {
        if (pages.isEmpty()) return
        val dir = chapterDir(chapterKey).apply { mkdirs() }

        for (page in pages) {
            // Skip pages already downloaded manually offline
            if (!page.localPath.isNullOrBlank() && File(page.localPath).exists()) continue
            // Skip pages already present in frame cache
            if (getCachedPageFile(chapterKey, page.index) != null) continue

            var cachedOk = false
            for (attempt in 0..1) {
                try {
                    val reqBuilder = Request.Builder().url(page.imageUrl)
                    if (!page.referer.isNullOrBlank()) {
                        reqBuilder.header("Referer", page.referer)
                    }
                    if (page.fallbackUrls.isNotEmpty()) {
                        reqBuilder.header(NetworkConstants.HEADER_FALLBACK_URLS, page.fallbackUrls.joinToString("|"))
                    }
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val bytes = resp.body?.bytes() ?: return@use
                        if (!ImageValidation.isValidImageBytes(bytes)) return@use
                        val ext = guessExtension(resp.header("Content-Type"), page.imageUrl)
                        val tmpFile = File(dir, "%04d.%s.tmp".format(page.index, ext))
                        val finalFile = File(dir, "%04d.%s".format(page.index, ext))
                        tmpFile.writeBytes(bytes)
                        if (finalFile.exists()) finalFile.delete()
                        if (!tmpFile.renameTo(finalFile)) {
                            finalFile.writeBytes(bytes)
                            tmpFile.delete()
                        }
                        _cacheVersion.value++
                        cachedOk = true
                    }
                    if (cachedOk) {
                        enforceSizeLimitIfNeeded()
                        break
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Continue to retry or next frame
                }
                if (attempt == 0) delay(350L)
            }
            if (page.imageUrl.contains("one-way.work", ignoreCase = true) ||
                page.imageUrl.contains("rmr.rocks", ignoreCase = true)
            ) {
                delay(45L)
            }
        }
    }

    /**
     * When frame cache exceeds 500 MB, clears EVERYTHING inside `reader_frame_cache`
     * EXCEPT the currently read chapter and the next chapter after it.
     */
    suspend fun enforceSizeLimitIfNeeded() = evictionMutex.withLock {
        val root = cacheRoot
        val currentSize = directorySize(root)
        if (currentSize <= MAX_CACHE_BYTES) return@withLock

        val keepNames = buildSet {
            protectedCurrentChapterKey?.let { add(chapterDirName(it)) }
            protectedNextChapterKey?.let { add(chapterDirName(it)) }
        }
        root.listFiles()?.forEach { child ->
            if (child.name !in keepNames) {
                runCatching { child.deleteRecursively() }
            }
        }
        preloadedChapterContent.keys.removeAll { key ->
            key != protectedCurrentChapterKey && key != protectedNextChapterKey
        }
    }

    /**
     * Weekly automatic cleanup (every 7 days). Preserves login data, manual downloads,
     * and any actively open current/next chapter.
     */
    fun scheduleWeeklyAutoCleanupIfDue() {
        scope.launch {
            runWeeklyAutoCleanupIfDue()
        }
    }

    suspend fun runWeeklyAutoCleanupIfDue(): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val last = preferences.getLastCacheAutoCleanupMs()
        if (last <= 0L) {
            preferences.setLastCacheAutoCleanupMs(now)
            return@withContext false
        }
        if (now - last < WEEKLY_INTERVAL_MS) {
            return@withContext false
        }
        evictionMutex.withLock {
            val keepNames = buildSet {
                protectedCurrentChapterKey?.let { add(chapterDirName(it)) }
                protectedNextChapterKey?.let { add(chapterDirName(it)) }
            }
            cacheRoot.listFiles()?.forEach { child ->
                if (child.name !in keepNames) {
                    runCatching { child.deleteRecursively() }
                }
            }
            // Also clean stale APK update downloads in cacheDir/updates
            val updatesDir = File(context.cacheDir, "updates")
            if (updatesDir.exists()) {
                updatesDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
            }
            preloadedChapterContent.keys.removeAll { key ->
                key != protectedCurrentChapterKey && key != protectedNextChapterKey
            }
            preferences.setLastCacheAutoCleanupMs(now)
        }
        true
    }

    fun calculateFrameCacheSizeBytes(): Long = directorySize(cacheRoot)

    private fun directorySize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var sum = 0L
        file.listFiles()?.forEach { child -> sum += directorySize(child) }
        return sum
    }

    private fun guessExtension(contentType: String?, url: String): String {
        val ct = contentType?.lowercase().orEmpty()
        return when {
            ct.contains("webp") || url.lowercase().endsWith(".webp") -> "webp"
            ct.contains("png") || url.lowercase().endsWith(".png") -> "png"
            ct.contains("gif") -> "gif"
            else -> "jpg"
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "reader_frame_cache"
        const val MAX_CACHE_BYTES = 500L * 1024L * 1024L // 500 MB
        const val WEEKLY_INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days
    }
}
