package com.mangaflow.app.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.gson.JsonParser
import com.mangaflow.app.data.download.ChapterDownloadManager
import com.mangaflow.app.data.download.ReaderFrameCacheManager
import com.mangaflow.app.data.local.AppPreferences
import com.mangaflow.app.data.local.ChapterProgressEntity
import com.mangaflow.app.data.local.DownloadDao
import com.mangaflow.app.data.local.DownloadedChapterEntity
import com.mangaflow.app.data.local.LibraryDao
import com.mangaflow.app.data.local.LibraryMangaEntity
import com.mangaflow.app.data.local.ProgressDao
import com.mangaflow.app.data.model.CatalogFilter
import com.mangaflow.app.data.model.ChapterContent
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.MangaLibImportResult
import com.mangaflow.app.data.network.WebViewCookieJar
import com.mangaflow.app.data.source.SourceRegistry
import com.mangaflow.app.data.source.getString
import com.mangaflow.app.data.source.obj
import com.mangaflow.app.data.source.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

data class CatalogResult(
    val items: List<MangaItem>,
    val sourceErrors: Map<String, String>
)

data class CatalogCacheEntry(
    val query: String,
    val language: MangaLanguage,
    val enabledSources: Set<String>,
    val filter: CatalogFilter,
    val items: List<MangaItem>,
    val sourceErrors: Map<String, String>,
    val page: Int,
    val savedAtMillis: Long
)

/**
 * O(1) pre-indexed lookup structure for matching catalog items against the user's Library
 * without running O(N*M) regex scans on the Compose UI thread.
 */
class LibraryLookupIndex(
    val items: List<LibraryMangaEntity>
) {
    private val byUniqueKey: Map<String, LibraryMangaEntity>
    private val byNormTitle: Map<String, LibraryMangaEntity>

    init {
        val keyMap = HashMap<String, LibraryMangaEntity>(items.size * 2)
        val titleMap = HashMap<String, LibraryMangaEntity>(items.size * 3)
        for (entity in items) {
            keyMap[entity.uniqueKey] = entity
            val altNorm = MangaRepository.normalizeTitleKey(entity.altTitle)
            if (altNorm.length >= 3) titleMap.putIfAbsent(altNorm, entity)
            val mainNorm = MangaRepository.normalizeTitleKey(entity.title)
            if (mainNorm.length >= 3) titleMap.putIfAbsent(mainNorm, entity)
        }
        byUniqueKey = keyMap
        byNormTitle = titleMap
    }

    fun find(
        uniqueKey: String,
        title: String,
        altTitle: String,
        alternateSources: List<MangaItem> = emptyList()
    ): LibraryMangaEntity? {
        if (items.isEmpty()) return null
        byUniqueKey[uniqueKey]?.let { return it }
        for (alt in alternateSources) {
            byUniqueKey[alt.uniqueKey]?.let { return it }
        }
        val altNorm = MangaRepository.normalizeTitleKey(altTitle)
        if (altNorm.length >= 3) byNormTitle[altNorm]?.let { return it }
        val mainNorm = MangaRepository.normalizeTitleKey(title)
        if (mainNorm.length >= 3) byNormTitle[mainNorm]?.let { return it }
        for (alt in alternateSources) {
            val aOrig = MangaRepository.normalizeTitleKey(alt.altTitle)
            if (aOrig.length >= 3) byNormTitle[aOrig]?.let { return it }
            val aMain = MangaRepository.normalizeTitleKey(alt.title)
            if (aMain.length >= 3) byNormTitle[aMain]?.let { return it }
        }
        return null
    }

    companion object {
        val EMPTY = LibraryLookupIndex(emptyList())
    }
}

class MangaRepository(
    val preferences: AppPreferences,
    val sourceRegistry: SourceRegistry,
    val downloadManager: ChapterDownloadManager,
    val frameCacheManager: ReaderFrameCacheManager? = null,
    private val cookieJar: WebViewCookieJar,
    private val okHttpClient: OkHttpClient,
    private val libraryDao: LibraryDao,
    private val progressDao: ProgressDao,
    private val downloadDao: DownloadDao
) {
    companion object {
        const val CATALOG_CACHE_TTL_MS = 10L * 60L * 1000L

        fun normalizeTitleKey(raw: String): String {
            if (raw.isBlank()) return ""
            val sb = StringBuilder(raw.length)
            for (i in raw.indices) {
                val c = raw[i].lowercaseChar()
                if (c == 'ё') {
                    sb.append('е')
                } else if (c.isLetterOrDigit()) {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        fun isTitleOngoing(status: String): Boolean {
            val s = status.trim().lowercase()
            if (s.isBlank()) return true
            val finishedKeywords = listOf(
                "заверш", "законч", "completed", "finished", "ended",
                "cancelled", "canceled", "dropped", "заморож", "приостанов",
                "hiatus", "прекращ", "сингл", "ваншот", "oneshot", "one-shot"
            )
            if (finishedKeywords.any { s.contains(it) }) return false
            val ongoingKeywords = listOf(
                "онгоинг", "продолж", "выходит", "ongoing", "releasing",
                "publishing", "в процессе", "анонс", "выпускается"
            )
            return ongoingKeywords.any { s.contains(it) } || true
        }

        fun countUniqueChapters(chapters: List<ChapterItem>): Int {
            if (chapters.isEmpty()) return 0
            return chapters.distinctBy { ch ->
                val v = ch.volume.trim()
                val n = ch.number.trim()
                if (n.isNotBlank()) "${v}_${n}" else ch.id
            }.size
        }
    }

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Hot background-indexed library StateFlows so Catalog & Library open on frame 0 with zero UI jank
    val libraryItemsFlow: StateFlow<List<LibraryMangaEntity>> = libraryDao.observeLibrary()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val libraryLookupIndex: StateFlow<LibraryLookupIndex> = libraryItemsFlow
        .map { LibraryLookupIndex(it) }
        .stateIn(repoScope, SharingStarted.Eagerly, LibraryLookupIndex.EMPTY)

    private val mangaMemoryCache = ConcurrentHashMap<String, MangaItem>()
    private val detailsMemoryCache = ConcurrentHashMap<String, MangaDetails>()
    private val chaptersMemoryCache = ConcurrentHashMap<String, List<ChapterItem>>()
    private val catalogCache = ConcurrentHashMap<ContentType, CatalogCacheEntry>()
    private val titleGroups = ConcurrentHashMap<String, List<MangaItem>>()

    fun getValidCatalogCache(
        contentType: ContentType,
        language: MangaLanguage,
        enabledSources: Set<String>,
        filter: CatalogFilter? = null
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
        if (filter != null && entry.filter != filter) {
            return null
        }
        return entry
    }

    fun saveCatalogCache(
        contentType: ContentType,
        query: String,
        language: MangaLanguage,
        enabledSources: Set<String>,
        filter: CatalogFilter = CatalogFilter(),
        items: List<MangaItem>,
        sourceErrors: Map<String, String>,
        page: Int
    ) {
        catalogCache[contentType] = CatalogCacheEntry(
            query = query,
            language = language,
            enabledSources = enabledSources.toSet(),
            filter = filter,
            items = items,
            sourceErrors = sourceErrors,
            page = page,
            savedAtMillis = System.currentTimeMillis()
        )
    }

    fun clearCatalogCache(contentType: ContentType) {
        catalogCache.remove(contentType)
    }

    fun clearMemoryCaches() {
        catalogCache.clear()
        detailsMemoryCache.clear()
        chaptersMemoryCache.clear()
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
        if (manga.alternateSources.size > 1) {
            registerTitleGroup(manga.alternateSources)
        }
    }

    fun getCachedManga(uniqueKey: String): MangaItem? = mangaMemoryCache[uniqueKey]

    fun getCachedChapters(mangaKey: String): List<ChapterItem> = chaptersMemoryCache[mangaKey].orEmpty()

    fun registerTitleGroup(variants: List<MangaItem>) {
        val uniqueBySource = variants.distinctBy { it.sourceId }
        if (uniqueBySource.isEmpty()) return
        uniqueBySource.forEach { item ->
            mangaMemoryCache[item.uniqueKey] = item
            titleGroups[item.uniqueKey] = uniqueBySource
        }
    }

    fun findMatchingLibraryEntry(
        uniqueKey: String,
        title: String,
        altTitle: String,
        libraryItems: List<LibraryMangaEntity>,
        alternateSources: List<MangaItem> = emptyList()
    ): LibraryMangaEntity? {
        if (libraryItems.isEmpty()) return null
        libraryItems.firstOrNull { it.uniqueKey == uniqueKey }?.let { return it }
        if (alternateSources.isNotEmpty()) {
            val altKeys = alternateSources.map { it.uniqueKey }.toSet()
            libraryItems.firstOrNull { it.uniqueKey in altKeys }?.let { return it }
        }
        val targetKeys = buildSet {
            normalizeTitleKey(altTitle).takeIf { it.length >= 3 }?.let { add(it) }
            normalizeTitleKey(title).takeIf { it.length >= 3 }?.let { add(it) }
            alternateSources.forEach { alt ->
                normalizeTitleKey(alt.altTitle).takeIf { it.length >= 3 }?.let { add(it) }
                normalizeTitleKey(alt.title).takeIf { it.length >= 3 }?.let { add(it) }
            }
        }
        if (targetKeys.isEmpty()) return null
        return libraryItems.firstOrNull { entity ->
            val eOrig = normalizeTitleKey(entity.altTitle)
            val eMain = normalizeTitleKey(entity.title)
            (eOrig.length >= 3 && eOrig in targetKeys) || (eMain.length >= 3 && eMain in targetKeys)
        }
    }

    private suspend fun findExistingUnifiedLibraryEntry(
        uniqueKey: String,
        title: String,
        altTitle: String
    ): LibraryMangaEntity? {
        val direct = libraryDao.getManga(uniqueKey)
        if (direct != null && direct.inLibrary) return direct
        val allInLib = libraryDao.getAllLibraryOnce()
        return findMatchingLibraryEntry(uniqueKey, title, altTitle, allInLib) ?: direct
    }

    fun groupItemsAcrossSites(items: List<MangaItem>): List<MangaItem> =
        groupByOriginalTitle(items)

    fun getGroupedVariants(uniqueKey: String): List<MangaItem> {
        val existing = titleGroups[uniqueKey]
        if (!existing.isNullOrEmpty()) return existing
        val single = mangaMemoryCache[uniqueKey]
        return if (single != null) listOf(single) else emptyList()
    }

    /**
     * Groups titles from multiple selected sites by their original title (altTitle)
     * or matching normalized title when original title isn't exposed on catalog cards.
     */
    private fun groupByOriginalTitle(items: List<MangaItem>): List<MangaItem> {
        if (items.size <= 1) return items
        val groups = mutableListOf<MutableList<MangaItem>>()
        val keyToGroupIndex = HashMap<String, Int>()

        fun candidateKeys(item: MangaItem): List<String> {
            val keys = mutableListOf<String>()
            val orig = normalizeTitleKey(item.altTitle)
            val main = normalizeTitleKey(item.title)
            if (orig.length >= 3) keys.add(orig)
            if (main.length >= 3 && main != orig) keys.add(main)
            return keys
        }

        for (item in items) {
            val keys = candidateKeys(item)
            var matchedGroupIdx = -1
            for (k in keys) {
                val idx = keyToGroupIndex[k]
                if (idx != null) {
                    val grp = groups[idx]
                    // Only merge across different sites (don't collapse distinct works from the same site)
                    if (grp.none { it.sourceId == item.sourceId }) {
                        matchedGroupIdx = idx
                        break
                    }
                }
            }
            if (matchedGroupIdx >= 0) {
                val grp = groups[matchedGroupIdx]
                grp.add(item)
                keys.forEach { k -> keyToGroupIndex.putIfAbsent(k, matchedGroupIdx) }
            } else {
                val newIdx = groups.size
                groups.add(mutableListOf(item))
                keys.forEach { k -> keyToGroupIndex.putIfAbsent(k, newIdx) }
            }
        }

        return groups.map { members ->
            if (members.size == 1) {
                members.first()
            } else {
                val primary = members.first()
                val bestCover = primary.coverUrl.ifBlank {
                    members.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                }
                val bestAlt = primary.altTitle.ifBlank {
                    members.firstOrNull { it.altTitle.isNotBlank() }?.altTitle.orEmpty()
                }
                val bestRating = primary.rating.ifBlank {
                    members.firstOrNull { it.rating.isNotBlank() }?.rating.orEmpty()
                }
                val cleanMembers = members.map { it.copy(alternateSources = emptyList()) }
                val mergedPrimary = primary.copy(
                    coverUrl = bestCover,
                    altTitle = bestAlt,
                    rating = bestRating,
                    alternateSources = cleanMembers
                )
                registerTitleGroup(cleanMembers)
                mangaMemoryCache[mergedPrimary.uniqueKey] = mergedPrimary
                mergedPrimary
            }
        }
    }

    /**
     * Searches other enabled sites for the same title (by original/main title)
     * so the user can switch sites or automatically fall back when a site has 0 chapters.
     */
    suspend fun findAlternativeSources(
        baseManga: MangaItem,
        language: MangaLanguage
    ): List<MangaItem> = coroutineScope {
        val currentGroup = getGroupedVariants(baseManga.uniqueKey).toMutableList()
        if (currentGroup.none { it.sourceId == baseManga.sourceId }) {
            currentGroup.add(0, baseManga)
        }
        val alreadyHave = currentGroup.map { it.sourceId }.toSet()

        val enabledIds = preferences.enabledSources.value
        val candidateSources = sourceRegistry.sources.filter { src ->
            src.info.contentType == baseManga.contentType &&
                src.info.id !in alreadyHave &&
                (src.info.id in enabledIds || src.info.id in setOf("mangalib", "remanga", "mangabuff", "senkuro", "readmanga"))
        }

        val targetKeys = buildSet {
            normalizeTitleKey(baseManga.altTitle).takeIf { it.length >= 3 }?.let { add(it) }
            normalizeTitleKey(baseManga.title).takeIf { it.length >= 3 }?.let { add(it) }
        }
        if (targetKeys.isEmpty() || candidateSources.isEmpty()) {
            return@coroutineScope currentGroup.distinctBy { it.sourceId }
        }

        val searchQueries = listOf(baseManga.title.trim(), baseManga.altTitle.trim())
            .filter { it.length >= 2 }
            .distinct()

        val found = candidateSources.map { src ->
            async {
                val queryForSource = if (MangaLanguage.RU in src.info.languages) {
                    searchQueries.firstOrNull() ?: return@async null
                } else {
                    baseManga.altTitle.trim().takeIf { it.length >= 2 } ?: searchQueries.firstOrNull() ?: return@async null
                }
                val searchLang = if (MangaLanguage.RU in src.info.languages) MangaLanguage.RU else MangaLanguage.EN
                try {
                    val primaryHits = src.search(queryForSource, searchLang, 1)
                    val match1 = pickBestTitleMatch(primaryHits, targetKeys)
                    if (match1 != null) return@async match1
                    val secondQuery = searchQueries.firstOrNull { it != queryForSource }
                    if (secondQuery != null) {
                        val secondHits = src.search(secondQuery, searchLang, 1)
                        return@async pickBestTitleMatch(secondHits, targetKeys)
                    }
                    null
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll().filterNotNull()

        val combined = (currentGroup + found).distinctBy { it.sourceId }
        registerTitleGroup(combined)
        combined
    }

    private fun pickBestTitleMatch(candidates: List<MangaItem>, targetKeys: Set<String>): MangaItem? {
        // 1. Exact normalized match on original or main title
        for (c in candidates) {
            val cOrig = normalizeTitleKey(c.altTitle)
            val cMain = normalizeTitleKey(c.title)
            if ((cOrig.isNotBlank() && cOrig in targetKeys) || (cMain.isNotBlank() && cMain in targetKeys)) {
                return c
            }
        }
        // 2. Strong prefix/containment match (e.g. subtitle suffix differences)
        for (c in candidates) {
            val cKeys = listOf(normalizeTitleKey(c.altTitle), normalizeTitleKey(c.title)).filter { it.length >= 5 }
            for (ck in cKeys) {
                for (tk in targetKeys) {
                    if (tk.length < 5) continue
                    val shorter = minOf(ck.length, tk.length).toFloat()
                    val longer = maxOf(ck.length, tk.length).toFloat()
                    if ((ck.contains(tk) || tk.contains(ck)) && shorter / longer >= 0.78f) {
                        return c
                    }
                }
            }
        }
        return null
    }

    fun observeLibrary(): Flow<List<LibraryMangaEntity>> = libraryDao.observeLibrary()

    fun observeAllMangaMetadata(): Flow<List<LibraryMangaEntity>> = libraryDao.observeAllEntries()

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
        page: Int = 1,
        filter: CatalogFilter = CatalogFilter()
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
                        source.getPopular(language, page, filter)
                    } else {
                        source.search(query, language, page, filter)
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
        val finalItems = if (activeSources.size > 1) {
            groupByOriginalTitle(merged)
        } else {
            merged
        }
        CatalogResult(finalItems, errors)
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
        val offlineChapters = ChapterItem.sortAscending(
            downloaded.map { d ->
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
        )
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
        val allInLib = libraryDao.getAllLibraryOnce()
        val matched = findMatchingLibraryEntry(
            uniqueKey = details.manga.uniqueKey,
            title = details.manga.title,
            altTitle = details.manga.altTitle,
            libraryItems = allInLib,
            alternateSources = getGroupedVariants(details.manga.uniqueKey)
        )
        val existing = matched ?: libraryDao.getManga(details.manga.uniqueKey)
        val targetKey = existing?.uniqueKey ?: details.manga.uniqueKey

        // Keep ONE unified card per original title: remove any stale duplicates
        val targetTitleKeys = buildSet {
            normalizeTitleKey(details.manga.altTitle).takeIf { it.length >= 3 }?.let { add(it) }
            normalizeTitleKey(details.manga.title).takeIf { it.length >= 3 }?.let { add(it) }
        }
        if (targetTitleKeys.isNotEmpty()) {
            allInLib.forEach { entry ->
                if (entry.uniqueKey != targetKey) {
                    val eo = normalizeTitleKey(entry.altTitle)
                    val em = normalizeTitleKey(entry.title)
                    if ((eo.length >= 3 && eo in targetTitleKeys) || (em.length >= 3 && em in targetTitleKeys)) {
                        libraryDao.removeFromLibrary(entry.uniqueKey)
                    }
                }
            }
        }

        libraryDao.upsert(
            LibraryMangaEntity(
                uniqueKey = targetKey,
                sourceId = existing?.sourceId ?: details.manga.sourceId,
                sourceName = existing?.sourceName ?: details.manga.sourceName,
                mangaId = existing?.mangaId ?: details.manga.id,
                title = details.manga.title.ifBlank { existing?.title.orEmpty() },
                altTitle = details.manga.altTitle.ifBlank { existing?.altTitle.orEmpty() },
                coverUrl = details.manga.coverUrl.ifBlank { existing?.coverUrl.orEmpty() },
                localCoverPath = existing?.localCoverPath,
                languageCode = existing?.languageCode ?: details.manga.language.code,
                contentTypeKey = details.manga.contentType.key,
                categoryKey = category.key,
                description = details.description.ifBlank { existing?.description.orEmpty() },
                author = details.author.ifBlank { existing?.author.orEmpty() },
                status = details.status.ifBlank { existing?.status.orEmpty() },
                genresCsv = details.genres.joinToString(",").ifBlank { existing?.genresCsv.orEmpty() },
                extraRef = existing?.extraRef?.ifBlank { details.manga.extraRef } ?: details.manga.extraRef,
                inLibrary = true,
                addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                lastReadAt = existing?.lastReadAt ?: 0L,
                lastReadChapterId = existing?.lastReadChapterId,
                lastReadChapterTitle = existing?.lastReadChapterTitle,
                trackNewChapters = existing?.trackNewChapters ?: false,
                lastKnownChapterCount = existing?.lastKnownChapterCount ?: 0,
                newChaptersCount = existing?.newChaptersCount ?: 0
            )
        )
    }

    suspend fun removeFromLibrarySynced(uniqueKey: String, title: String = "", altTitle: String = "") {
        libraryDao.removeFromLibrary(uniqueKey)
        val allInLib = libraryDao.getAllLibraryOnce()
        val matched = findMatchingLibraryEntry(uniqueKey, title, altTitle, allInLib)
        if (matched != null) {
            libraryDao.removeFromLibrary(matched.uniqueKey)
        }
    }

    suspend fun updateCategory(uniqueKey: String, category: LibraryCategory) {
        libraryDao.updateCategory(uniqueKey, category.key)
    }

    suspend fun removeFromLibrary(uniqueKey: String) {
        libraryDao.removeFromLibrary(uniqueKey)
    }

    suspend fun updateCategoriesBatch(keys: Collection<String>, category: LibraryCategory) {
        keys.forEach { key -> libraryDao.updateCategory(key, category.key) }
    }

    suspend fun removeFromLibraryBatch(keys: Collection<String>) {
        keys.forEach { key -> libraryDao.removeFromLibrary(key) }
    }

    /**
     * Imports user's MangaLib bookmarks into the local Library.
     * Supports both logged-in MangaLib account (auto user_id via /api/auth/me)
     * and manual public profile ID / URL (e.g. https://mangalib.me/ru/user/123456).
     * Maps "Любимые" (id=5 / name contains "любим") directly to LibraryCategory.COMPLETED ("Прочитано").
     */
    suspend fun importFromMangaLib(
        userIdOrUrl: String,
        onProgress: (String) -> Unit = {}
    ): Result<MangaLibImportResult> = withContext(Dispatchers.IO) {
        try {
            val mlHeaders = mapOf(
                "Site-Id" to "1",
                "Accept" to "application/json",
                "Referer" to "https://mangalib.me/",
                "Origin" to "https://mangalib.me"
            )

            // 1. Resolve numeric MangaLib user_id
            var userId = Regex("(\\d{1,12})").find(userIdOrUrl.trim())?.groupValues?.get(1).orEmpty()
            if (userId.isBlank()) {
                onProgress("Определяем аккаунт MangaLib...")
                try {
                    val meRaw = okHttpClient.getString("https://api.cdnlibs.org/api/auth/me", mlHeaders)
                    val meData = JsonParser.parseString(meRaw).asJsonObject.obj("data")
                    userId = meData?.str("id").orEmpty()
                } catch (_: Exception) {
                }
            }
            if (userId.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Не удалось определить профиль MangaLib. Войдите в аккаунт MangaLib в Меню → Аккаунты или введите ID / ссылку профиля.")
                )
            }

            // 2. Fetch bookmark folders for user (fallback to standard IDs 1..5)
            onProgress("Загружаем списки закладок...")
            val folders = mutableListOf<Pair<Int, String>>()
            try {
                val fRaw = okHttpClient.getString("https://api.cdnlibs.org/api/bookmarks/folder/$userId", mlHeaders)
                val arr = JsonParser.parseString(fRaw).asJsonObject.getAsJsonArray("data")
                arr?.forEach { el ->
                    val o = el.asJsonObject
                    val fid = o.str("id").toIntOrNull() ?: return@forEach
                    val fname = o.str("name")
                    val count = o.str("count").toIntOrNull() ?: -1
                    val siteIds = o.getAsJsonArray("site_ids")
                    val hasMangaSite = siteIds == null || siteIds.any { it.asInt == 1 || it.asInt == 0 }
                    // Exclude anime-only folders (id >= 20 like Смотрю/Просмотрено)
                    if (fid < 20 && hasMangaSite && count != 0) {
                        folders.add(fid to fname)
                    }
                }
            } catch (_: Exception) {
            }
            if (folders.isEmpty()) {
                folders.addAll(
                    listOf(
                        1 to "Читаю",
                        2 to "В планах",
                        3 to "Брошено",
                        4 to "Прочитано",
                        5 to "Любимые"
                    )
                )
            }

            var totalImported = 0
            var readingCount = 0
            var plannedCount = 0
            var completedCount = 0
            var droppedCount = 0
            var favoritesAsCompleted = 0
            val now = System.currentTimeMillis()

            for ((folderId, folderName) in folders) {
                val lowerName = folderName.lowercase()
                val isFavorites = folderId == 5 || lowerName.contains("любим")
                val targetCategory = when {
                    folderId == 1 || lowerName.contains("читаю") -> LibraryCategory.READING
                    folderId == 3 || lowerName.contains("брош") -> LibraryCategory.DROPPED
                    folderId == 4 || isFavorites || lowerName.contains("прочит") -> LibraryCategory.COMPLETED
                    else -> LibraryCategory.PLANNED
                }

                var page = 1
                while (page <= 40) {
                    onProgress("Импорт «$folderName» (стр. $page) • всего $totalImported...")
                    val raw = try {
                        okHttpClient.getString(
                            "https://api.cdnlibs.org/api/bookmarks?user_id=$userId&status=$folderId&page=$page",
                            mlHeaders
                        )
                    } catch (_: Exception) {
                        break
                    }
                    val root = try {
                        JsonParser.parseString(raw).asJsonObject
                    } catch (_: Exception) {
                        break
                    }
                    val dataEl = root.get("data")
                    if (dataEl == null || !dataEl.isJsonArray) break
                    val arr = dataEl.asJsonArray
                    if (arr.size() == 0) break

                    for (el in arr) {
                        if (!el.isJsonObject) continue
                        val media = el.asJsonObject.obj("media") ?: continue
                        val slugUrl = media.str("slug_url").ifBlank { media.str("slug") }
                        if (slugUrl.isBlank()) continue
                        val rusName = media.str("rus_name")
                        val origName = media.str("name")
                        val engName = media.str("eng_name")
                        val displayTitle = rusName.ifBlank { origName.ifBlank { engName } }
                        if (displayTitle.isBlank()) continue
                        val altTitle = engName.ifBlank { origName }
                        val coverObj = media.obj("cover")
                        val coverUrl = coverObj?.str("default")?.ifBlank { coverObj.str("thumbnail") }.orEmpty()
                        val statusLabel = media.obj("status")?.str("label").orEmpty()
                        val siteNum = media.str("site").toIntOrNull() ?: 1
                        val (sourceId, sourceName, contentType) = when (siteNum) {
                            4 -> Triple("hentailib", "HentaiLib", ContentType.MANGA)
                            2 -> Triple("slashlib", "SlashLib", ContentType.MANGA)
                            3 -> Triple("ranobelib", "RanobeLib", ContentType.RANOBE)
                            else -> Triple("mangalib", "MangaLib", ContentType.MANGA)
                        }
                        val uniqueKey = "$sourceId::$slugUrl"
                        val existing = libraryDao.getManga(uniqueKey)
                        libraryDao.upsert(
                            LibraryMangaEntity(
                                uniqueKey = uniqueKey,
                                sourceId = sourceId,
                                sourceName = sourceName,
                                mangaId = slugUrl,
                                title = displayTitle,
                                altTitle = altTitle,
                                coverUrl = coverUrl.ifBlank { existing?.coverUrl.orEmpty() },
                                localCoverPath = existing?.localCoverPath,
                                languageCode = MangaLanguage.RU.code,
                                contentTypeKey = contentType.key,
                                categoryKey = targetCategory.key,
                                description = existing?.description.orEmpty(),
                                author = existing?.author.orEmpty(),
                                status = statusLabel.ifBlank { existing?.status.orEmpty() },
                                genresCsv = existing?.genresCsv.orEmpty(),
                                extraRef = slugUrl,
                                inLibrary = true,
                                addedAt = existing?.addedAt ?: now,
                                lastReadAt = existing?.lastReadAt ?: 0L,
                                lastReadChapterId = existing?.lastReadChapterId,
                                lastReadChapterTitle = existing?.lastReadChapterTitle,
                                trackNewChapters = existing?.trackNewChapters ?: false,
                                lastKnownChapterCount = existing?.lastKnownChapterCount ?: 0,
                                newChaptersCount = existing?.newChaptersCount ?: 0
                            )
                        )
                        totalImported++
                        when (targetCategory) {
                            LibraryCategory.READING -> readingCount++
                            LibraryCategory.PLANNED -> plannedCount++
                            LibraryCategory.COMPLETED -> {
                                completedCount++
                                if (isFavorites) favoritesAsCompleted++
                            }
                            LibraryCategory.DROPPED -> droppedCount++
                        }
                    }

                    val hasNext = root.obj("links")?.get("next")?.let { !it.isJsonNull && it.asString.isNotBlank() } == true
                    if (!hasNext) break
                    page++
                }
            }

            if (totalImported == 0) {
                return@withContext Result.failure(
                    IllegalStateException("Закладки не найдены (возможно, профиль приватный — войдите в MangaLib в Меню → Аккаунты или откройте видимость закладок).")
                )
            }

            Result.success(
                MangaLibImportResult(
                    totalImported = totalImported,
                    readingCount = readingCount,
                    plannedCount = plannedCount,
                    completedCount = completedCount,
                    droppedCount = droppedCount,
                    favoritesAsCompleted = favoritesAsCompleted
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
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
        val cachedDetails = detailsMemoryCache[mangaKey]
        val cachedManga = cachedDetails?.manga ?: mangaMemoryCache[mangaKey]
        val existing = findExistingUnifiedLibraryEntry(
            uniqueKey = mangaKey,
            title = cachedManga?.title.orEmpty(),
            altTitle = cachedManga?.altTitle.orEmpty()
        )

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
                    altTitle = existing.altTitle.ifBlank { cachedManga?.altTitle.orEmpty() },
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

    suspend fun isChapterDownloaded(chapterKey: String): Boolean {
        return downloadDao.getByChapterKey(chapterKey) != null
    }

    fun isAutoDownloadNetworkAllowed(context: Context): Boolean {
        val allowWifi = preferences.autoDownloadOnWifi.value
        val allowMobile = preferences.autoDownloadOnMobile.value
        if (!allowWifi && !allowMobile) return false
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        val isWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isMobile = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        return (isWifiOrEthernet && allowWifi) || (isMobile && allowMobile)
    }

    /**
     * Called when the user finishes reading the last available chapter of a title.
     * If the title is still ongoing, sets the internal `trackNewChapters` flag so startup
     * automatically checks for newly released chapters.
     */
    suspend fun onFinishedLatestChapter(
        mangaKey: String,
        allChapters: List<ChapterItem>
    ) {
        val cachedDetails = detailsMemoryCache[mangaKey]
        val cachedManga = cachedDetails?.manga ?: mangaMemoryCache[mangaKey]
        val existing = findExistingUnifiedLibraryEntry(
            uniqueKey = mangaKey,
            title = cachedManga?.title.orEmpty(),
            altTitle = cachedManga?.altTitle.orEmpty()
        ) ?: return

        val effectiveStatus = cachedDetails?.status?.ifBlank { existing.status }
            ?: cachedManga?.status?.ifBlank { existing.status }
            ?: existing.status
        val uniqueCount = countUniqueChapters(allChapters).coerceAtLeast(existing.lastKnownChapterCount)
        val ongoing = isTitleOngoing(effectiveStatus)

        libraryDao.updateChapterTracking(
            uniqueKey = existing.uniqueKey,
            track = ongoing,
            knownCount = uniqueCount,
            newCount = 0
        )
    }

    /**
     * Decrements or clears the red new-chapter badge as the user reads through newly released chapters.
     */
    suspend fun syncNewChaptersOnRead(
        mangaKey: String,
        currentIdxInSorted: Int,
        sortedChapters: List<ChapterItem>
    ) {
        if (sortedChapters.isEmpty() || currentIdxInSorted < 0) return
        val cachedManga = detailsMemoryCache[mangaKey]?.manga ?: mangaMemoryCache[mangaKey]
        val existing = findExistingUnifiedLibraryEntry(
            uniqueKey = mangaKey,
            title = cachedManga?.title.orEmpty(),
            altTitle = cachedManga?.altTitle.orEmpty()
        ) ?: return

        if (existing.newChaptersCount <= 0) return
        val remainingAfter = (sortedChapters.lastIndex - currentIdxInSorted).coerceAtLeast(0)
        val updatedCount = minOf(existing.newChaptersCount, remainingAfter)
        if (updatedCount != existing.newChaptersCount) {
            if (updatedCount == 0) {
                val uniqueCount = countUniqueChapters(sortedChapters).coerceAtLeast(existing.lastKnownChapterCount)
                libraryDao.updateChapterTracking(
                    uniqueKey = existing.uniqueKey,
                    track = isTitleOngoing(existing.status),
                    knownCount = uniqueCount,
                    newCount = 0
                )
            } else {
                libraryDao.updateNewChaptersCount(existing.uniqueKey, updatedCount)
            }
        }
    }

    /**
     * Runs once at app startup to check all ongoing titles marked with `trackNewChapters = true`
     * for newly released chapters.
     */
    suspend fun checkTrackedTitlesForNewChapters() = withContext(Dispatchers.IO) {
        if (preferences.offlineOnlyMode.value) return@withContext
        val tracked = libraryDao.getTrackedForNewChapters()
        if (tracked.isEmpty()) return@withContext

        val sem = Semaphore(3)
        coroutineScope {
            tracked.map { entity ->
                async {
                    sem.withPermit {
                        try {
                            val source = sourceRegistry.getById(entity.sourceId) ?: return@withPermit
                            val lang = MangaLanguage.entries.firstOrNull { it.code == entity.languageCode }
                                ?: MangaLanguage.RU
                            val details = source.getMangaDetails(entity.toMangaItem(), lang)
                            if (details.chapters.isEmpty()) return@withPermit

                            val currentUniqueCount = countUniqueChapters(details.chapters)
                            val newStatus = details.status.ifBlank { entity.status }
                            val stillOngoing = isTitleOngoing(newStatus)
                            val baseline = if (entity.lastKnownChapterCount > 0) {
                                entity.lastKnownChapterCount
                            } else {
                                currentUniqueCount
                            }
                            val newDiff = (currentUniqueCount - baseline).coerceAtLeast(0)

                            if (newStatus != entity.status) {
                                libraryDao.upsert(
                                    entity.copy(
                                        status = newStatus,
                                        trackNewChapters = stillOngoing,
                                        lastKnownChapterCount = baseline,
                                        newChaptersCount = newDiff
                                    )
                                )
                            } else if (newDiff != entity.newChaptersCount || stillOngoing != entity.trackNewChapters) {
                                libraryDao.updateChapterTracking(
                                    uniqueKey = entity.uniqueKey,
                                    track = stillOngoing,
                                    knownCount = baseline,
                                    newCount = newDiff
                                )
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            }.awaitAll()
        }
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
