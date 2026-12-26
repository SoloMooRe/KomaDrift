package com.mangaflow.app.data.download

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.mangaflow.app.data.local.AppPreferences
import com.mangaflow.app.data.local.DownloadDao
import com.mangaflow.app.data.local.DownloadedChapterEntity
import com.mangaflow.app.data.local.LibraryDao
import com.mangaflow.app.data.local.LibraryMangaEntity
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.DownloadStatus
import com.mangaflow.app.data.model.DownloadTaskState
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.network.ImageValidation
import com.mangaflow.app.data.network.NetworkConstants
import com.mangaflow.app.data.source.SourceRegistry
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class ChapterDownloadManager(
    private val context: Context,
    private val client: OkHttpClient,
    private val sourceRegistry: SourceRegistry,
    private val downloadDao: DownloadDao,
    private val libraryDao: LibraryDao,
    private val preferences: AppPreferences? = null,
    private val frameCacheManager: ReaderFrameCacheManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrency = Semaphore(2)
    private val gson = Gson()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, Call>()

    private val _activeTasks = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val activeTasks: StateFlow<Map<String, DownloadTaskState>> = _activeTasks.asStateFlow()

    private val downloadsRoot: File
        get() = File(context.filesDir, "manga_downloads").apply { mkdirs() }

    private fun hashKey(raw: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    }

    fun enqueueDownload(manga: MangaItem, chapter: ChapterItem) {
        val key = chapter.uniqueKey
        val existing = _activeTasks.value[key]
        if (existing != null && (existing.status == DownloadStatus.QUEUED || existing.status == DownloadStatus.DOWNLOADING)) {
            return
        }

        updateTask(
            DownloadTaskState(
                chapterKey = key,
                mangaKey = manga.uniqueKey,
                mangaTitle = manga.title,
                chapterTitle = chapter.displayTitle,
                currentPage = 0,
                totalPages = 0,
                status = DownloadStatus.QUEUED
            )
        )

        val job = scope.launch {
            try {
                concurrency.withPermit {
                    ensureActive()
                    performDownload(manga, chapter)
                }
            } finally {
                activeJobs.remove(key)
                activeCalls.remove(key)
            }
        }
        activeJobs[key] = job
        ChapterDownloadService.start(context)
    }

    fun cancelDownload(chapterKey: String) {
        activeCalls.remove(chapterKey)?.cancel()
        activeJobs.remove(chapterKey)?.cancel()
        dismissTask(chapterKey)
    }

    fun cancelAllDownloads() {
        val callsSnapshot = activeCalls.values.toList()
        activeCalls.clear()
        callsSnapshot.forEach { runCatching { it.cancel() } }

        val jobsSnapshot = activeJobs.values.toList()
        activeJobs.clear()
        jobsSnapshot.forEach { it.cancel() }

        val next = _activeTasks.value.filterValues { it.status == DownloadStatus.COMPLETED }
        _activeTasks.value = next
    }

    fun enqueueBatch(manga: MangaItem, chapters: List<ChapterItem>) {
        chapters.forEach { enqueueDownload(manga, it) }
    }

    private suspend fun performDownload(manga: MangaItem, chapter: ChapterItem) {
        val key = chapter.uniqueKey
        val dir = File(downloadsRoot, "${chapter.sourceId}/${hashKey(manga.uniqueKey)}/${hashKey(key)}")
        try {
            val source = sourceRegistry.getById(chapter.sourceId)
                ?: throw IllegalStateException("Источник ${chapter.sourceId} не найден")

            ensureMangaCachedOffline(manga)

            updateTask(
                DownloadTaskState(
                    chapterKey = key,
                    mangaKey = manga.uniqueKey,
                    mangaTitle = manga.title,
                    chapterTitle = chapter.displayTitle,
                    currentPage = 0,
                    totalPages = 0,
                    status = DownloadStatus.DOWNLOADING
                )
            )

            if (dir.exists()) dir.deleteRecursively()
            dir.mkdirs()

            if (source.info.contentType == ContentType.RANOBE || chapter.contentType == ContentType.RANOBE) {
                val paragraphs = source.getChapterText(chapter)
                if (paragraphs.isEmpty()) {
                    throw IllegalStateException("Текст главы недоступен (возможно, глава платная или нужен вход)")
                }
                val jsonBytes = gson.toJson(paragraphs).toByteArray(Charsets.UTF_8)
                File(dir, "novel_text.json").writeBytes(jsonBytes)

                downloadDao.upsert(
                    DownloadedChapterEntity(
                        chapterKey = key,
                        mangaKey = manga.uniqueKey,
                        sourceId = chapter.sourceId,
                        mangaId = chapter.mangaId,
                        mangaTitle = manga.title,
                        chapterId = chapter.id,
                        chapterTitle = chapter.displayTitle,
                        chapterNumber = chapter.number,
                        chapterVolume = chapter.volume,
                        languageCode = chapter.language.code,
                        contentTypeKey = ContentType.RANOBE.key,
                        directoryPath = dir.absolutePath,
                        pageCount = paragraphs.size,
                        sizeBytes = jsonBytes.size.toLong()
                    )
                )

                updateTask(
                    DownloadTaskState(
                        chapterKey = key,
                        mangaKey = manga.uniqueKey,
                        mangaTitle = manga.title,
                        chapterTitle = chapter.displayTitle,
                        currentPage = 1,
                        totalPages = 1,
                        status = DownloadStatus.COMPLETED
                    )
                )
                return
            }

            val preferredServer = preferences?.getImageServer(chapter.sourceId)
            val pages = source.getChapterPages(chapter, preferredServer)
            if (pages.isEmpty()) {
                throw IllegalStateException("Страницы главы недоступны (возможно, требуется вход в аккаунт или глава платная)")
            }

            var totalBytes = 0L
            for ((idx, page) in pages.withIndex()) {
                updateTask(
                    DownloadTaskState(
                        chapterKey = key,
                        mangaKey = manga.uniqueKey,
                        mangaTitle = manga.title,
                        chapterTitle = chapter.displayTitle,
                        currentPage = idx + 1,
                        totalPages = pages.size,
                        status = DownloadStatus.DOWNLOADING
                    )
                )

                // Reuse frame-cached file on disk if already preloaded by ReaderFrameCacheManager and valid image
                val cachedFrame = frameCacheManager?.getCachedPageFile(key, page.index)
                if (cachedFrame != null && ImageValidation.isValidImageFile(cachedFrame)) {
                    val ext = cachedFrame.extension.ifBlank { "jpg" }
                    val outFile = File(dir, "%04d.%s".format(idx, ext))
                    cachedFrame.copyTo(outFile, overwrite = true)
                    totalBytes += outFile.length()
                    continue
                }

                val reqBuilder = Request.Builder().url(page.imageUrl)
                if (!page.referer.isNullOrBlank()) {
                    reqBuilder.header("Referer", page.referer)
                }
                if (page.fallbackUrls.isNotEmpty()) {
                    reqBuilder.header(NetworkConstants.HEADER_FALLBACK_URLS, page.fallbackUrls.joinToString("|"))
                }
                val request = reqBuilder.build()
                var pageSuccess = false
                var lastPageError: Exception? = null
                for (attempt in 0..2) {
                    val call = client.newCall(request)
                    activeCalls[key] = call
                    try {
                        call.execute().use { resp ->
                            if (!resp.isSuccessful) {
                                val retryable = resp.code == 429 || resp.code in 500..599
                                val err = IllegalStateException("Ошибка загрузки стр. ${idx + 1} (HTTP ${resp.code})")
                                if (retryable && attempt < 2) {
                                    lastPageError = err
                                } else {
                                    throw err
                                }
                            } else {
                                val bytes = resp.body?.bytes() ?: throw IllegalStateException("Пустой ответ стр. ${idx + 1}")
                                if (!ImageValidation.isValidImageBytes(bytes)) {
                                    val err = IllegalStateException("Повреждённый ответ стр. ${idx + 1} (не изображение)")
                                    if (attempt < 2) {
                                        lastPageError = err
                                    } else {
                                        throw err
                                    }
                                } else {
                                    val ext = guessExtension(resp.header("Content-Type"), page.imageUrl)
                                    val outFile = File(dir, "%04d.%s".format(idx, ext))
                                    outFile.writeBytes(bytes)
                                    totalBytes += bytes.size
                                    pageSuccess = true
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        if (activeJobs[key]?.isCancelled == true || !activeJobs.containsKey(key)) throw e
                        lastPageError = e
                        if (attempt >= 2) throw e
                    } finally {
                        activeCalls.remove(key, call)
                    }
                    if (pageSuccess) break
                    delay(if (attempt == 0) 600L else 1500L)
                }
                if (!pageSuccess) {
                    throw lastPageError ?: IllegalStateException("Ошибка загрузки стр. ${idx + 1}")
                }
            }

            downloadDao.upsert(
                DownloadedChapterEntity(
                    chapterKey = key,
                    mangaKey = manga.uniqueKey,
                    sourceId = chapter.sourceId,
                    mangaId = chapter.mangaId,
                    mangaTitle = manga.title,
                    chapterId = chapter.id,
                    chapterTitle = chapter.displayTitle,
                    chapterNumber = chapter.number,
                    chapterVolume = chapter.volume,
                    languageCode = chapter.language.code,
                    contentTypeKey = ContentType.MANGA.key,
                    directoryPath = dir.absolutePath,
                    pageCount = pages.size,
                    sizeBytes = totalBytes
                )
            )

            updateTask(
                DownloadTaskState(
                    chapterKey = key,
                    mangaKey = manga.uniqueKey,
                    mangaTitle = manga.title,
                    chapterTitle = chapter.displayTitle,
                    currentPage = pages.size,
                    totalPages = pages.size,
                    status = DownloadStatus.COMPLETED
                )
            )
        } catch (ce: CancellationException) {
            runCatching { if (dir.exists()) dir.deleteRecursively() }
            dismissTask(key)
            throw ce
        } catch (e: Exception) {
            if (activeJobs[key]?.isCancelled == true || !activeJobs.containsKey(key)) {
                runCatching { if (dir.exists()) dir.deleteRecursively() }
                dismissTask(key)
                return
            }
            updateTask(
                DownloadTaskState(
                    chapterKey = key,
                    mangaKey = manga.uniqueKey,
                    mangaTitle = manga.title,
                    chapterTitle = chapter.displayTitle,
                    currentPage = 0,
                    totalPages = 0,
                    status = DownloadStatus.FAILED,
                    error = e.message ?: "Ошибка скачивания"
                )
            )
        }
    }

    private suspend fun ensureMangaCachedOffline(manga: MangaItem) {
        val existing = libraryDao.getManga(manga.uniqueKey)
        var localCover = existing?.localCoverPath
        if (localCover.isNullOrBlank() && manga.coverUrl.startsWith("http")) {
            try {
                val coversDir = File(downloadsRoot, "covers").apply { mkdirs() }
                val coverFile = File(coversDir, "${hashKey(manga.uniqueKey)}.jpg")
                client.newCall(Request.Builder().url(manga.coverUrl).build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.bytes()?.let {
                            coverFile.writeBytes(it)
                            localCover = coverFile.absolutePath
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (existing == null) {
            libraryDao.upsert(
                LibraryMangaEntity(
                    uniqueKey = manga.uniqueKey,
                    sourceId = manga.sourceId,
                    sourceName = manga.sourceName,
                    mangaId = manga.id,
                    title = manga.title,
                    altTitle = manga.altTitle,
                    coverUrl = manga.coverUrl,
                    localCoverPath = localCover,
                    languageCode = manga.language.code,
                    contentTypeKey = manga.contentType.key,
                    categoryKey = LibraryCategory.PLANNED.key,
                    status = manga.status,
                    extraRef = manga.extraRef,
                    inLibrary = false
                )
            )
        } else if (!localCover.isNullOrBlank() && existing.localCoverPath != localCover) {
            libraryDao.updateLocalCover(manga.uniqueKey, localCover!!)
        }
    }

    suspend fun getOfflinePages(chapterKey: String): List<PageItem>? = withContext(Dispatchers.IO) {
        val entity = downloadDao.getByChapterKey(chapterKey) ?: return@withContext null
        if (entity.contentType == ContentType.RANOBE) return@withContext null
        val dir = File(entity.directoryPath)
        if (!dir.exists() || !dir.isDirectory) return@withContext null
        val files = dir.listFiles()
            ?.filter { it.isFile && it.length() > 0 && it.name != "novel_text.json" }
            ?.sortedBy { it.name }
            ?: return@withContext null
        if (files.isEmpty()) return@withContext null
        files.mapIndexed { idx, file ->
            PageItem(
                index = idx,
                imageUrl = file.toURI().toString(),
                localPath = file.absolutePath
            )
        }
    }

    suspend fun getOfflineNovelText(chapterKey: String): List<String>? = withContext(Dispatchers.IO) {
        val entity = downloadDao.getByChapterKey(chapterKey) ?: return@withContext null
        val file = File(entity.directoryPath, "novel_text.json")
        if (!file.exists() || file.length() == 0L) return@withContext null
        return@withContext try {
            val type = object : TypeToken<List<String>>() {}.type
            gson.fromJson<List<String>>(file.readText(Charsets.UTF_8), type)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun deleteDownload(chapterKey: String) = withContext(Dispatchers.IO) {
        val entity = downloadDao.getByChapterKey(chapterKey)
        if (entity != null) {
            File(entity.directoryPath).deleteRecursively()
            downloadDao.deleteByChapterKey(chapterKey)
        }
        val next = _activeTasks.value.toMutableMap()
        next.remove(chapterKey)
        _activeTasks.value = next
    }

    suspend fun deleteDownloadsBatch(chapterKeys: Collection<String>) = withContext(Dispatchers.IO) {
        if (chapterKeys.isEmpty()) return@withContext
        val next = _activeTasks.value.toMutableMap()
        for (chapterKey in chapterKeys) {
            val entity = downloadDao.getByChapterKey(chapterKey)
            if (entity != null) {
                runCatching { File(entity.directoryPath).deleteRecursively() }
                downloadDao.deleteByChapterKey(chapterKey)
            }
            next.remove(chapterKey)
        }
        _activeTasks.value = next
    }

    suspend fun deleteAllDownloadsForManga(mangaKeys: Collection<String>) = withContext(Dispatchers.IO) {
        if (mangaKeys.isEmpty()) return@withContext
        val next = _activeTasks.value.toMutableMap()
        for (mangaKey in mangaKeys) {
            val list = downloadDao.getForManga(mangaKey)
            for (entity in list) {
                runCatching { File(entity.directoryPath).deleteRecursively() }
                next.remove(entity.chapterKey)
            }
            downloadDao.deleteForManga(mangaKey)
        }
        _activeTasks.value = next
    }

    fun dismissTask(chapterKey: String) {
        val next = _activeTasks.value.toMutableMap()
        next.remove(chapterKey)
        _activeTasks.value = next
    }

    private fun updateTask(state: DownloadTaskState) {
        val next = _activeTasks.value.toMutableMap()
        next[state.chapterKey] = state
        _activeTasks.value = next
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
}
