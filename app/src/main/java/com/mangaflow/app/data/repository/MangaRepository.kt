package com.mangaflow.app.data.repository

import com.mangaflow.app.data.download.ChapterDownloadManager
import com.mangaflow.app.data.local.AppPreferences
import com.mangaflow.app.data.local.ChapterProgressEntity
import com.mangaflow.app.data.local.DownloadDao
import com.mangaflow.app.data.local.DownloadedChapterEntity
import com.mangaflow.app.data.local.LibraryDao
import com.mangaflow.app.data.local.LibraryMangaEntity
import com.mangaflow.app.data.local.ProgressDao
import com.mangaflow.app.data.model.ChapterContent
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.network.WebViewCookieJar
import com.mangaflow.app.data.source.SourceRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.ConcurrentHashMap

data class CatalogResult(
    val items: List<MangaItem>,
    val sourceErrors: Map<String, String>
)

data class CatalogCacheEntry(
    val query: String,
    val language: MangaLanguage,
    val enabledSources: Set<String>,
    val items: List<MangaItem>,
    val sourceErrors: Map<String, String>,
    val page: Int,
    val savedAtMillis: Long
)

class MangaRepository(
    val preferences: AppPreferences,
    val sourceRegistry: SourceRegistry,
    val downloadManager: ChapterDownloadManager,
    private val cookieJar: WebViewCookieJar,
    private val libraryDao: LibraryDao,
    private val progressDao: ProgressDao,
    private val downloadDao: DownloadDao
) {
    companion object {
        const val CATALOG_CACHE_TTL_MS = 10L * 60L * 1000L
    }

    private val mangaMemoryCache = ConcurrentHashMap<String, MangaItem>()
    private val detailsMemoryCache = ConcurrentHashMap<String, MangaDetails>()
    private val chaptersMemoryCache = ConcurrentHashMap<String, List<ChapterItem>>()
    private val catalogCache = ConcurrentHashMap<ContentType, CatalogCacheEntry>()

    fun getValidCatalogCache(
        contentType: ContentType,
        language: MangaLanguage,
        enabledSources: Set<String>
    ): CatalogCacheEntry? {
        val entry = catalogCache[contentType] ?: return null
        val age = System.currentTimeMillis() - entry.savedAtMillis
        if (age < 0L || age >= CATALOG_CACHE_TTL_MS) {
            catalogCache.remove(contentType)
            return null
        }
        if (entry.language != language || entry.enabledSources != enabledSources) {
            return null
        }
        return entry
    }

    fun saveCatalogCache(
        contentType: ContentType,
        query: String,
        language: MangaLanguage,
        enabledSources: Set<String>,
        items: List<MangaItem>,
        sourceErrors: Map<String, String>,
        page: Int
    ) {
        catalogCache[contentType] = CatalogCacheEntry(
            query = query,
            language = language,
            enabledSources = enabledSources.toSet(),
            items = items,
            sourceErrors = sourceErrors,
            page = page,
            savedAtMillis = System.currentTimeMillis()
        )
    }

    fun clearCatalogCache(contentType: ContentType) {
        catalogCache.remove(contentType)
    }

    suspend fun getAvailableImageServers(sourceId: String): List<ImageServerOption> {
        return try {
            sourceRegistry.getById(sourceId)?.getAvailableImageServers().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun cacheManga(manga: MangaItem) {
        mangaMemoryCache[manga.uniqueKey] = manga
    }

    fun getCachedManga(uniqueKey: String): MangaItem? = mangaMemoryCache[uniqueKey]

    fun getCachedChapters(mangaKey: String): List<ChapterItem> = chaptersMemoryCache[mangaKey].orEmpty()

    fun observeLibrary(): Flow<List<LibraryMangaEntity>> = libraryDao.observeLibrary()

    fun observeLibraryManga(uniqueKey: String): Flow<LibraryMangaEntity?> = libraryDao.observeManga(uniqueKey)

    fun observeProgressForManga(mangaKey: String): Flow<List<ChapterProgressEntity>> =
        progressDao.observeForManga(mangaKey)

    fun observeAllDownloads(): Flow<List<DownloadedChapterEntity>> = downloadDao.observeAll()

    fun observeDownloadsForManga(mangaKey: String): Flow<List<DownloadedChapterEntity>> =
        downloadDao.observeForManga(mangaKey)

    suspend fun loadCatalog(
        query: String,
        language: MangaLanguage,
        enabledSourceIds: Set<String>,
        contentType: ContentType = ContentType.MANGA,
        page: Int = 1
    ): CatalogResult = coroutineScope {
        val activeSources = sourceRegistry.getActiveSources(enabledSourceIds, language, contentType)
        if (activeSources.isEmpty()) {
            return@coroutineScope CatalogResult(emptyList(), emptyMap())
        }

        val errors = ConcurrentHashMap<String, String>()
        val perSourceLists = activeSources.map { source ->
            async {
                try {
                    val items = if (query.isBlank()) {
                        source.getPopular(language, page)
                    } else {
                        source.search(query, language, page)
                    }
                    items.forEach { cacheManga(it) }
                    items
                } catch (e: Exception) {
                    errors[source.info.name] = e.message ?: "Ошибка сети"
                    emptyList()
                }
            }
        }.awaitAll()

        val merged = mutableListOf<MangaItem>()
        val maxLen = perSourceLists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in perSourceLists) {
                if (i < list.size) merged.add(list[i])
            }
        }
        val finalItems = if (query.isBlank()) {
            merged.sortedByDescending { parseRatingScore(it.rating) }
        } else {
            merged
        }
        CatalogResult(finalItems, errors)
    }

    private fun parseRatingScore(raw: String): Double {
        if (raw.isBlank()) return -1.0
        val cleaned = raw.trim().replace(",", ".").replace(Regex("[^0-9.]"), "")
        return cleaned.toDoubleOrNull() ?: -1.0
    }

    suspend fun getMangaDetails(uniqueKey: String, language: MangaLanguage): MangaDetails {
        val dbEntity = libraryDao.getManga(uniqueKey)
        val baseManga = mangaMemoryCache[uniqueKey]
            ?: dbEntity?.toMangaItem()
            ?: throw IllegalStateException("Тайтл не найден")

        val source = sourceRegistry.getById(baseManga.sourceId)
        val offlineOnly = preferences.offlineOnlyMode.value

        if (!offlineOnly && source != null) {
            try {
                val details = source.getMangaDetails(baseManga, language)
                cacheManga(details.manga)
                detailsMemoryCache[uniqueKey] = details
                chaptersMemoryCache[uniqueKey] = details.chapters

                if (dbEntity != null) {
                    libraryDao.upsert(
                        dbEntity.copy(
                            title = details.manga.title,
                            coverUrl = details.manga.coverUrl.ifBlank { dbEntity.coverUrl },
                            contentTypeKey = details.manga.contentType.key,
                            description = details.description,
                            author = details.author,
                            status = details.status,
                            genresCsv = details.genres.joinToString(",")
                        )
                    )
                }
                return details
            } catch (e: Exception) {
                val offlineDetails = buildOfflineDetails(baseManga, dbEntity)
                if (offlineDetails.chapters.isNotEmpty() || dbEntity != null) {
                    return offlineDetails
                }
                throw e
            }
        }

        return buildOfflineDetails(baseManga, dbEntity)
    }

    private suspend fun buildOfflineDetails(
        baseManga: MangaItem,
        dbEntity: LibraryMangaEntity?
    ): MangaDetails {
        val downloaded = downloadDao.getForManga(baseManga.uniqueKey)
        val offlineChapters = downloaded.map { d ->
            ChapterItem(
                sourceId = d.sourceId,
                mangaId = d.mangaId,
                id = d.chapterId,
                title = d.chapterTitle,
                number = d.chapterNumber,
                volume = d.chapterVolume,
                language = MangaLanguage.entries.firstOrNull { it.code == d.languageCode } ?: MangaLanguage.RU,
                contentType = d.contentType
            )
        }
        chaptersMemoryCache[baseManga.uniqueKey] = offlineChapters
        return MangaDetails(
            manga = dbEntity?.toMangaItem() ?: baseManga,
            description = dbEntity?.description?.takeIf { it.isNotBlank() }
                ?: "Оффлайн-режим: доступны скачанные главы (${offlineChapters.size}).",
            author = dbEntity?.author.orEmpty(),
            status = dbEntity?.status.orEmpty(),
            genres = dbEntity?.genresCsv?.split(",")?.filter { it.isNotBlank() }.orEmpty(),
            chapters = offlineChapters
        )
    }

    suspend fun getChapterContent(chapter: ChapterItem): ChapterContent {
        val source = sourceRegistry.getById(chapter.sourceId)
        val isRanobe = chapter.contentType == ContentType.RANOBE || source?.info?.contentType == ContentType.RANOBE

        if (isRanobe) {
            val offlineText = downloadManager.getOfflineNovelText(chapter.uniqueKey)
            if (!offlineText.isNullOrEmpty()) {
                return ChapterContent.NovelText(chapter.displayTitle, offlineText, isOffline = true)
            }
            if (preferences.offlineOnlyMode.value) {
                throw IllegalStateException("Включён оффлайн-режим. Сначала скачайте эту главу.")
            }
            val src = source ?: throw IllegalStateException("Источник не найден")
            val paragraphs = src.getChapterText(chapter)
            if (paragraphs.isEmpty()) {
                throw IllegalStateException("Текст главы недоступен. Возможно, глава платная или требуется вход в аккаунт.")
            }
            return ChapterContent.NovelText(chapter.displayTitle, paragraphs, isOffline = false)
        }

        val offlinePages = downloadManager.getOfflinePages(chapter.uniqueKey)
        if (!offlinePages.isNullOrEmpty()) {
            return ChapterContent.Pages(offlinePages, isOffline = true)
        }
        if (preferences.offlineOnlyMode.value) {
            throw IllegalStateException("Включён оффлайн-режим. Сначала скачайте эту главу.")
        }
        val src = source ?: throw IllegalStateException("Источник не найден")
        val preferredServer = preferences.getImageServer(chapter.sourceId)
        val onlinePages = src.getChapterPages(chapter, preferredServer)
        if (onlinePages.isEmpty()) {
            throw IllegalStateException("Не удалось загрузить страницы. Возможно, глава платная или требуется вход в аккаунт.")
        }
        return ChapterContent.Pages(onlinePages, isOffline = false)
    }

    suspend fun saveToLibrary(
        details: MangaDetails,
        category: LibraryCategory
    ) {
        val existing = libraryDao.getManga(details.manga.uniqueKey)
        libraryDao.upsert(
            LibraryMangaEntity(
                uniqueKey = details.manga.uniqueKey,
                sourceId = details.manga.sourceId,
                sourceName = details.manga.sourceName,
                mangaId = details.manga.id,
                title = details.manga.title,
                altTitle = details.manga.altTitle,
                coverUrl = details.manga.coverUrl,
                localCoverPath = existing?.localCoverPath,
                languageCode = details.manga.language.code,
                contentTypeKey = details.manga.contentType.key,
                categoryKey = category.key,
                description = details.description,
                author = details.author,
                status = details.status,
                genresCsv = details.genres.joinToString(","),
                extraRef = details.manga.extraRef,
                inLibrary = true,
                addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                lastReadAt = existing?.lastReadAt ?: 0L,
                lastReadChapterId = existing?.lastReadChapterId,
                lastReadChapterTitle = existing?.lastReadChapterTitle
            )
        )
    }

    suspend fun updateCategory(uniqueKey: String, category: LibraryCategory) {
        libraryDao.updateCategory(uniqueKey, category.key)
    }

    suspend fun removeFromLibrary(uniqueKey: String) {
        libraryDao.removeFromLibrary(uniqueKey)
    }

    /**
     * Automatically adds an opened title to Library under "Читаю" (or moves from "В планах" to "Читаю"),
     * records the last opened/read chapter, and keeps every previously read chapter preserved.
     */
    suspend fun markChapterOpened(
        mangaKey: String,
        chapter: ChapterItem
    ) {
        val now = System.currentTimeMillis()
        val existing = libraryDao.getManga(mangaKey)
        val cachedDetails = detailsMemoryCache[mangaKey]
        val cachedManga = cachedDetails?.manga ?: mangaMemoryCache[mangaKey]

        if (existing == null && cachedManga != null) {
            libraryDao.upsert(
                LibraryMangaEntity(
                    uniqueKey = cachedManga.uniqueKey,
                    sourceId = cachedManga.sourceId,
                    sourceName = cachedManga.sourceName,
                    mangaId = cachedManga.id,
                    title = cachedManga.title,
                    altTitle = cachedManga.altTitle,
                    coverUrl = cachedManga.coverUrl,
                    languageCode = cachedManga.language.code,
                    contentTypeKey = cachedManga.contentType.key,
                    categoryKey = LibraryCategory.READING.key,
                    description = cachedDetails?.description.orEmpty(),
                    author = cachedDetails?.author.orEmpty(),
                    status = cachedDetails?.status ?: cachedManga.status,
                    genresCsv = cachedDetails?.genres?.joinToString(",").orEmpty(),
                    extraRef = cachedManga.extraRef,
                    inLibrary = true,
                    addedAt = now,
                    lastReadAt = now,
                    lastReadChapterId = chapter.id,
                    lastReadChapterTitle = chapter.displayTitle
                )
            )
        } else if (existing != null) {
            val shouldMoveToReading = !existing.inLibrary || existing.category == LibraryCategory.PLANNED
            val nextCategory = if (shouldMoveToReading) LibraryCategory.READING.key else existing.categoryKey
            libraryDao.upsert(
                existing.copy(
                    inLibrary = true,
                    categoryKey = nextCategory,
                    lastReadAt = now,
                    lastReadChapterId = chapter.id,
                    lastReadChapterTitle = chapter.displayTitle
                )
            )
        }

        // Preserve existing read flag if already read; record chapter in progress immediately
        val prevProgress = progressDao.getProgress(chapter.uniqueKey)
        progressDao.upsert(
            ChapterProgressEntity(
                chapterKey = chapter.uniqueKey,
                mangaKey = mangaKey,
                chapterId = chapter.id,
                lastPage = prevProgress?.lastPage ?: 0,
                totalPages = prevProgress?.totalPages ?: 0,
                isRead = prevProgress?.isRead ?: false,
                updatedAt = now
            )
        )
    }

    suspend fun saveReadingProgress(
        mangaKey: String,
        chapter: ChapterItem,
        pageIndex: Int,
        totalPages: Int
    ) {
        val now = System.currentTimeMillis()
        // Mark chapter read once user opens/scrolls past 40% or last 2 pages; never unmark read chapters!
        val reachedThreshold = totalPages > 0 && (
            pageIndex >= (totalPages - 2).coerceAtLeast(0) ||
                (totalPages <= 3) ||
                (pageIndex.toFloat() / totalPages.toFloat() >= 0.5f)
            )
        val existing = progressDao.getProgress(chapter.uniqueKey)
        progressDao.upsert(
            ChapterProgressEntity(
                chapterKey = chapter.uniqueKey,
                mangaKey = mangaKey,
                chapterId = chapter.id,
                lastPage = pageIndex,
                totalPages = totalPages,
                isRead = reachedThreshold || (existing?.isRead == true),
                updatedAt = now
            )
        )
        val lib = libraryDao.getManga(mangaKey)
        if (lib != null) {
            libraryDao.updateLastRead(
                uniqueKey = mangaKey,
                timestamp = now,
                chapterId = chapter.id,
                chapterTitle = chapter.displayTitle
            )
        } else {
            markChapterOpened(mangaKey, chapter)
        }
    }

    suspend fun getSavedPage(chapterKey: String): Int {
        return progressDao.getProgress(chapterKey)?.lastPage ?: 0
    }

    suspend fun directLogin(sourceId: String, username: String, password: String): Result<String> {
        val source = sourceRegistry.getById(sourceId)
            ?: return Result.failure(IllegalArgumentException("Источник не найден"))
        val res = source.directLogin(username, password)
        return res.map { (user, token) ->
            preferences.saveSourceAuth(sourceId, isLoggedIn = true, username = user, bearerToken = token)
            user
        }
    }

    fun saveTokenLogin(sourceId: String, token: String, label: String) {
        preferences.saveSourceAuth(
            sourceId = sourceId,
            isLoggedIn = true,
            username = label.ifBlank { "Токен активен" },
            bearerToken = token.trim()
        )
    }

    fun markWebViewLoggedIn(sourceId: String, label: String, extractedToken: String = "") {
        val existingToken = preferences.getBearerToken(sourceId)
        preferences.saveSourceAuth(
            sourceId = sourceId,
            isLoggedIn = true,
            username = label.ifBlank { "Вход через браузер" },
            bearerToken = extractedToken.ifBlank { existingToken }
        )
    }

    fun logoutSource(sourceId: String) {
        val source = sourceRegistry.getById(sourceId)
        if (source != null) {
            cookieJar.clearCookiesForDomains(source.cookieDomains())
        }
        preferences.clearSourceAuth(sourceId)
    }
}
