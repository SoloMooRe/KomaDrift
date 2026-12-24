package com.mangaflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.DownloadStatus
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CategoryPickerSheet
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.MangaCoverImage
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.AmberWarn
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaDetailsScreen(
    mangaKey: String,
    repository: MangaRepository,
    onBack: () -> Unit,
    onOpenReader: (mangaKey: String, chapterId: String) -> Unit
) {
    val selectedGlobalLang by repository.preferences.selectedLanguage.collectAsState()
    val offlineOnly by repository.preferences.offlineOnlyMode.collectAsState()
    var activeMangaKey by remember(mangaKey) { mutableStateOf(mangaKey) }
    val allLibraryItems by repository.observeLibrary().collectAsState(initial = emptyList())
    val directLibraryEntity by repository.observeLibraryManga(activeMangaKey).collectAsState(initial = null)
    val progressList by repository.observeProgressForManga(activeMangaKey).collectAsState(initial = emptyList())
    val downloadedList by repository.observeDownloadsForManga(activeMangaKey).collectAsState(initial = emptyList())
    val activeTasks by repository.downloadManager.activeTasks.collectAsState()
    val scope = rememberCoroutineScope()

    var details by remember(mangaKey) { mutableStateOf<MangaDetails?>(null) }
    var sourceVariants by remember(mangaKey) {
        mutableStateOf<List<MangaItem>>(repository.getGroupedVariants(mangaKey))
    }
    var fallbackNotice by remember(mangaKey) { mutableStateOf<String?>(null) }
    var isSearchingSources by remember(mangaKey) { mutableStateOf(false) }
    var isLoading by remember(mangaKey) { mutableStateOf(true) }
    var errorMsg by remember(mangaKey) { mutableStateOf<String?>(null) }
    var expandDescription by remember { mutableStateOf(false) }
    var reverseOrder by remember { mutableStateOf(false) }
    var chapterLangFilter by remember { mutableStateOf(MangaLanguage.ALL) }
    var selectedTranslator by remember { mutableStateOf<String?>(null) } // null = Все переводчики
    var showCategorySheet by remember { mutableStateOf(false) }
    var showTranslatorSheet by remember { mutableStateOf(false) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var showDownloadSheet by remember { mutableStateOf(false) }

    // Cross-site synced Library status (matches by uniqueKey OR same original/main title!)
    val libraryEntity = remember(directLibraryEntity, allLibraryItems, details, activeMangaKey, sourceVariants) {
        val dManga = details?.manga ?: repository.getCachedManga(activeMangaKey)
        repository.findMatchingLibraryEntry(
            uniqueKey = activeMangaKey,
            title = dManga?.title.orEmpty(),
            altTitle = dManga?.altTitle.orEmpty(),
            libraryItems = allLibraryItems,
            alternateSources = sourceVariants
        ) ?: directLibraryEntity
    }

    val readChapterIds = remember(progressList) {
        progressList.filter { it.isRead }.map { it.chapterId }.toSet()
    }
    val downloadedKeys = remember(downloadedList) {
        downloadedList.map { it.chapterKey }.toSet()
    }

    fun loadDetails(targetKey: String = activeMangaKey, autoFallback: Boolean = false) {
        scope.launch {
            isLoading = true
            errorMsg = null
            if (!autoFallback) fallbackNotice = null
            selectedTranslator = null

            var primaryDetails: MangaDetails? = null
            var primaryError: Exception? = null
            try {
                primaryDetails = repository.getMangaDetails(targetKey, selectedGlobalLang)
            } catch (e: Exception) {
                primaryError = e
            }

            val primaryHasFreeChapters = primaryDetails != null && primaryDetails.chapters.any { !it.isPaid }
            val primaryAllPaid = primaryDetails != null && primaryDetails.chapters.isNotEmpty() && !primaryHasFreeChapters

            if (primaryHasFreeChapters) {
                activeMangaKey = targetKey
                details = primaryDetails
                val known = repository.getGroupedVariants(targetKey)
                sourceVariants = if (known.isNotEmpty()) known else listOf(primaryDetails!!.manga)
                isLoading = false
                return@launch
            }

            // Automatic fallback when current site fails, has 0 chapters, OR ALL chapters are paid!
            if (autoFallback && !offlineOnly) {
                val baseManga = primaryDetails?.manga
                    ?: repository.getCachedManga(targetKey)
                    ?: sourceVariants.firstOrNull { it.uniqueKey == targetKey }
                if (baseManga != null) {
                    val reasonText = if (primaryAllPaid) "главы платные" else "нет глав"
                    val triedIds = mutableSetOf(baseManga.sourceId)
                    val groupedCandidates = repository.getGroupedVariants(targetKey).filter { it.sourceId !in triedIds }

                    // 1. Try already-grouped variants first
                    for (cand in groupedCandidates) {
                        triedIds.add(cand.sourceId)
                        try {
                            repository.cacheManga(cand)
                            val altDetails = repository.getMangaDetails(cand.uniqueKey, selectedGlobalLang)
                            if (altDetails.chapters.any { !it.isPaid }) {
                                activeMangaKey = cand.uniqueKey
                                details = altDetails
                                sourceVariants = repository.getGroupedVariants(cand.uniqueKey)
                                fallbackNotice = "На ${baseManga.sourceName} $reasonText — автоматически выбран ${cand.sourceName}"
                                isLoading = false
                                return@launch
                            }
                        } catch (_: Exception) {
                        }
                    }

                    // 2. Search other enabled sites automatically for the same title with free chapters
                    val discovered = repository.findAlternativeSources(baseManga, selectedGlobalLang)
                    sourceVariants = discovered
                    for (cand in discovered) {
                        if (cand.sourceId in triedIds) continue
                        triedIds.add(cand.sourceId)
                        try {
                            repository.cacheManga(cand)
                            val altDetails = repository.getMangaDetails(cand.uniqueKey, selectedGlobalLang)
                            if (altDetails.chapters.any { !it.isPaid }) {
                                activeMangaKey = cand.uniqueKey
                                details = altDetails
                                fallbackNotice = "На ${baseManga.sourceName} $reasonText — автоматически выбран ${cand.sourceName}"
                                isLoading = false
                                return@launch
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            // Fallback didn't find free chapters either — display primary result or error
            activeMangaKey = targetKey
            if (primaryDetails != null) {
                details = primaryDetails
                if (sourceVariants.none { it.uniqueKey == primaryDetails.manga.uniqueKey }) {
                    sourceVariants = (sourceVariants + primaryDetails.manga).distinctBy { it.sourceId }
                }
            } else {
                errorMsg = primaryError?.message ?: "Не удалось загрузить информацию"
            }
            isLoading = false
        }
    }

    LaunchedEffect(mangaKey) {
        loadDetails(targetKey = mangaKey, autoFallback = true)
    }

    val translatorsWithCounts = remember(details) {
        details?.chapters.orEmpty()
            .filter { it.scanlator.isNotBlank() }
            .groupingBy { it.scanlator }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }
    val hasMultipleTranslators = translatorsWithCounts.size > 1

    val displayedChapters = remember(details, reverseOrder, chapterLangFilter, selectedTranslator) {
        // Default: ascending order starting from Chapter 1!
        val filtered = details?.chapters.orEmpty().filter { ch ->
            (chapterLangFilter == MangaLanguage.ALL || ch.language == chapterLangFilter) &&
                (selectedTranslator == null || ch.scanlator == selectedTranslator)
        }
        val ascending = filtered.sortedWith(
            compareBy<ChapterItem>(
                { it.volume.toDoubleOrNull() ?: Double.MAX_VALUE },
                { it.number.toDoubleOrNull() ?: Double.MAX_VALUE }
            )
        )
        if (reverseOrder) ascending.reversed() else ascending
    }

    val lastReadId = libraryEntity?.lastReadChapterId
    val continueChapter: ChapterItem? = remember(displayedChapters, details, lastReadId, readChapterIds) {
        val all = details?.chapters.orEmpty()
        if (all.isEmpty()) null
        else {
            all.firstOrNull { it.id == lastReadId }
                ?: displayedChapters.firstOrNull { it.id !in readChapterIds }
                ?: displayedChapters.firstOrNull()
                ?: all.last()
        }
    }
    val safeBottom = LocalSystemBarSafeInsets.current.bottom

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            CompactTopBar(
                title = details?.manga?.title ?: "Загрузка...",
                leading = {
                    IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", modifier = Modifier.size(20.dp))
                    }
                }
            )
        },
        floatingActionButton = {
            if (continueChapter != null) {
                ExtendedFloatingActionButton(
                    onClick = { onOpenReader(activeMangaKey, continueChapter.id) },
                    icon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                    text = {
                        Text(
                            text = if (lastReadId != null) {
                                "Продолжить"
                            } else {
                                "Читать"
                            }
                        )
                    },
                    modifier = Modifier.padding(bottom = safeBottom)
                )
            }
        }
    ) { innerPadding ->
        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            errorMsg != null && details == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Ошибка загрузки", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(errorMsg!!, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { loadDetails(activeMangaKey, autoFallback = true) }) { Text("Повторить") }
                    }
                }
            }

            details != null -> {
                val d = details!!
                val inLib = libraryEntity?.inLibrary == true

                LazyColumn(
                    contentPadding = PaddingValues(bottom = 96.dp + safeBottom),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MangaCoverImage(
                                coverPathOrUrl = libraryEntity?.localCoverPath?.takeIf { it.isNotBlank() }
                                    ?: d.manga.coverUrl,
                                contentDescription = d.manga.title,
                                modifier = Modifier
                                    .width(104.dp)
                                    .aspectRatio(0.68f)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = d.manga.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (d.manga.altTitle.isNotBlank() && d.manga.altTitle != d.manga.title) {
                                    Text(
                                        text = d.manga.altTitle,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    SmallBadge(
                                        text = d.manga.contentType.labelRu,
                                        containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f),
                                        contentColor = MaterialTheme.colorScheme.tertiary
                                    )
                                    SmallBadge(
                                        text = d.manga.sourceName,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    SmallBadge(
                                        text = d.manga.language.badge,
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                if (d.author.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Автор: ${d.author}",
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (d.status.isNotBlank()) {
                                    Text(
                                        text = "Статус: ${d.status}",
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val lastChTitle = libraryEntity?.lastReadChapterTitle
                                if (!lastChTitle.isNullOrBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = "Последняя: $lastChTitle",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Action row: Library Category + Download Chapters Picker + Translator Picker
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { showCategorySheet = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                ) {
                                    Icon(
                                        imageVector = if (inLib) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (inLib) libraryEntity!!.category.labelRu else "В библиотеку",
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                OutlinedButton(
                                    enabled = d.chapters.isNotEmpty(),
                                    onClick = { showDownloadSheet = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Скачать главы", fontSize = 13.sp, maxLines = 1)
                                }
                            }

                            if (!fallbackNotice.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = fallbackNotice!!,
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            val paidCount = remember(d.chapters) { d.chapters.count { it.isPaid } }
                            val allPaid = d.chapters.isNotEmpty() && paidCount == d.chapters.size
                            if (paidCount > 0) {
                                Surface(
                                    color = AmberWarn.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = AmberWarn,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = if (allPaid) {
                                                "Все главы на ${d.manga.sourceName} платные ($paidCount гл.)"
                                            } else {
                                                "На ${d.manga.sourceName} есть платные главы ($paidCount из ${d.chapters.size})"
                                            },
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (!offlineOnly) {
                                            TextButton(
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                onClick = {
                                                    showSourceSheet = true
                                                    if (sourceVariants.size <= 1 && !isSearchingSources) {
                                                        scope.launch {
                                                            isSearchingSources = true
                                                            try {
                                                                sourceVariants = repository.findAlternativeSources(d.manga, selectedGlobalLang)
                                                            } finally {
                                                                isSearchingSources = false
                                                            }
                                                        }
                                                    }
                                                }
                                            ) {
                                                Text("Другой сайт", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }

                            if (!offlineOnly) {
                                OutlinedButton(
                                    onClick = {
                                        showSourceSheet = true
                                        if (sourceVariants.size <= 1 && !isSearchingSources) {
                                            scope.launch {
                                                isSearchingSources = true
                                                try {
                                                    sourceVariants = repository.findAlternativeSources(d.manga, selectedGlobalLang)
                                                } finally {
                                                    isSearchingSources = false
                                                }
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(36.dp)
                                ) {
                                    Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (sourceVariants.size > 1) {
                                            "Сайт: ${d.manga.sourceName} (доступно ${sourceVariants.size})"
                                        } else {
                                            "Сайт: ${d.manga.sourceName} • Выбрать другой"
                                        },
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (hasMultipleTranslators) {
                                OutlinedButton(
                                    onClick = { showTranslatorSheet = true },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(36.dp)
                                ) {
                                    Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Переводчик: ${selectedTranslator ?: "Все (${translatorsWithCounts.size})"}",
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = d.description,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (expandDescription) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable { expandDescription = !expandDescription }
                            )
                            if (d.genres.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    d.genres.forEach { genre ->
                                        CompactChip(label = genre, selected = false, onClick = {})
                                    }
                                }
                            }
                        }
                    }

                    item {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Главы (${displayedChapters.size})",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val langs = d.chapters.map { it.language }.distinct()
                                if (langs.size > 1) {
                                    MangaLanguage.entries.forEach { lang ->
                                        CompactChip(
                                            label = lang.badge,
                                            selected = chapterLangFilter == lang,
                                            onClick = { chapterLangFilter = lang }
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { reverseOrder = !reverseOrder },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Rounded.SwapVert, contentDescription = "Порядок глав", modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }

                    if (displayedChapters.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Главы не найдены.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            }
                        }
                    } else {
                        items(displayedChapters, key = { it.uniqueKey }) { chapter ->
                            val isRead = chapter.id in readChapterIds
                            val isLastRead = chapter.id == lastReadId
                            val isDownloaded = chapter.uniqueKey in downloadedKeys
                            val task = activeTasks[chapter.uniqueKey]
                            val isDownloading = task != null &&
                                (task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.DOWNLOADING)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isLastRead) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                        else MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                    )
                                    .clickable { onOpenReader(activeMangaKey, chapter.id) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isRead) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "Прочитано",
                                                tint = MintSuccess.copy(alpha = 0.75f),
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .padding(end = 3.dp)
                                            )
                                        }
                                        if (chapter.isPaid) {
                                            Icon(
                                                imageVector = Icons.Rounded.Lock,
                                                contentDescription = null,
                                                tint = AmberWarn,
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .padding(end = 3.dp)
                                            )
                                        }
                                        Text(
                                            text = chapter.displayTitle,
                                            fontSize = 13.5.sp,
                                            fontWeight = when {
                                                isLastRead -> FontWeight.Bold
                                                isRead -> FontWeight.Normal
                                                else -> FontWeight.Medium
                                            },
                                            color = when {
                                                isLastRead -> MaterialTheme.colorScheme.primary
                                                isRead -> MaterialTheme.colorScheme.onSurfaceVariant
                                                else -> MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(chapter.language.badge, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                        if (chapter.isPaid) {
                                            SmallBadge(
                                                text = "Платная",
                                                containerColor = AmberWarn.copy(alpha = 0.22f),
                                                contentColor = AmberWarn
                                            )
                                        }
                                        if (isRead) {
                                            SmallBadge(
                                                text = "Прочитано",
                                                containerColor = MintSuccess.copy(alpha = 0.2f),
                                                contentColor = MintSuccess
                                            )
                                        }
                                        if (isLastRead) {
                                            Text("Последняя", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.secondary)
                                        }
                                        if (chapter.date.isNotBlank()) {
                                            Text(chapter.date, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (chapter.scanlator.isNotBlank()) {
                                            Text(
                                                text = chapter.scanlator,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                when {
                                    isDownloading -> {
                                        Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        }
                                    }
                                    isDownloaded -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.DownloadDone,
                                                contentDescription = "Скачано",
                                                tint = MintSuccess,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            IconButton(
                                                onClick = {
                                                    scope.launch {
                                                        repository.downloadManager.deleteDownload(chapter.uniqueKey)
                                                    }
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Удалить",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        IconButton(
                                            onClick = { repository.downloadManager.enqueueDownload(d.manga, chapter) },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = "Скачать",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
                        }
                    }
                }
            }
        }
    }

    if (showCategorySheet && details != null) {
        CategoryPickerSheet(
            currentCategory = libraryEntity?.takeIf { it.inLibrary }?.category,
            onSelectCategory = { cat -> scope.launch { repository.saveToLibrary(details!!, cat) } },
            onRemove = {
                scope.launch {
                    repository.removeFromLibrarySynced(
                        uniqueKey = activeMangaKey,
                        title = details!!.manga.title,
                        altTitle = details!!.manga.altTitle
                    )
                }
            },
            onDismiss = { showCategorySheet = false }
        )
    }

    if (showSourceSheet && details != null) {
        val currentManga = details!!.manga
        ModalBottomSheet(
            onDismissRequest = { showSourceSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = safeBottom + 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Выбрать сайт для чтения",
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(
                        enabled = !isSearchingSources,
                        onClick = {
                            scope.launch {
                                isSearchingSources = true
                                try {
                                    sourceVariants = repository.findAlternativeSources(currentManga, selectedGlobalLang)
                                } finally {
                                    isSearchingSources = false
                                }
                            }
                        }
                    ) {
                        if (isSearchingSources) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Поиск...", fontSize = 12.sp)
                        } else {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Найти ещё", fontSize = 12.sp)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                val displayVariants = remember(sourceVariants, currentManga) {
                    if (sourceVariants.any { it.sourceId == currentManga.sourceId }) {
                        sourceVariants
                    } else {
                        listOf(currentManga) + sourceVariants
                    }
                }

                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(displayVariants, key = { it.uniqueKey }) { variant ->
                        val isCurrent = variant.uniqueKey == activeMangaKey || variant.sourceId == currentManga.sourceId
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = variant.sourceName,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = variant.title,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                if (isCurrent) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            modifier = Modifier.clickable {
                                showSourceSheet = false
                                if (!isCurrent) {
                                    repository.cacheManga(variant)
                                    loadDetails(targetKey = variant.uniqueKey, autoFallback = false)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showTranslatorSheet && hasMultipleTranslators) {
        TranslatorPickerSheet(
            translators = translatorsWithCounts,
            selected = selectedTranslator,
            totalChapters = details?.chapters?.size ?: 0,
            onSelect = { selectedTranslator = it },
            onDismiss = { showTranslatorSheet = false }
        )
    }

    if (showDownloadSheet && details != null) {
        DownloadChaptersSheet(
            allChapters = details!!.chapters.filter {
                chapterLangFilter == MangaLanguage.ALL || it.language == chapterLangFilter
            },
            translators = translatorsWithCounts,
            initialTranslator = selectedTranslator,
            downloadedKeys = downloadedKeys,
            onDownload = { chosen ->
                repository.downloadManager.enqueueBatch(details!!.manga, chosen)
                showDownloadSheet = false
            },
            onDismiss = { showDownloadSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranslatorPickerSheet(
    translators: List<Pair<String, Int>>,
    selected: String?,
    totalChapters: Int,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = "Выбор переводчика",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            ListItem(
                headlineContent = {
                    Text(
                        text = "Все переводчики ($totalChapters гл.)",
                        fontWeight = if (selected == null) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                },
                trailingContent = {
                    if (selected == null) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                },
                modifier = Modifier.clickable {
                    onSelect(null)
                    onDismiss()
                }
            )
            translators.forEach { (name, count) ->
                val isSel = selected == name
                ListItem(
                    headlineContent = {
                        Text(
                            text = "$name ($count гл.)",
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    trailingContent = {
                        if (isSel) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    modifier = Modifier.clickable {
                        onSelect(name)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadChaptersSheet(
    allChapters: List<ChapterItem>,
    translators: List<Pair<String, Int>>,
    initialTranslator: String?,
    downloadedKeys: Set<String>,
    onDownload: (List<ChapterItem>) -> Unit,
    onDismiss: () -> Unit
) {
    var chosenTranslator by remember {
        mutableStateOf(
            initialTranslator ?: translators.firstOrNull()?.first?.takeIf { translators.size > 1 }
        )
    }

    val availableChapters = remember(allChapters, chosenTranslator, downloadedKeys) {
        allChapters
            .filter { ch ->
                !ch.isPaid &&
                    ch.uniqueKey !in downloadedKeys &&
                    (chosenTranslator == null || ch.scanlator == chosenTranslator)
            }
            .reversed() // chronological order: Chapter 1 -> latest
    }

    val selectedKeys = remember(chosenTranslator) { mutableStateListOf<String>() }
    var customCount by remember(availableChapters.size) {
        mutableIntStateOf(minOf(10, availableChapters.size.coerceAtLeast(1)))
    }

    fun selectFirstN(n: Int) {
        selectedKeys.clear()
        availableChapters.take(n.coerceIn(0, availableChapters.size)).forEach {
            selectedKeys.add(it.uniqueKey)
        }
    }

    LaunchedEffect(availableChapters) {
        selectFirstN(minOf(10, availableChapters.size))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            Text(
                text = "Скачать главы (оффлайн)",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(6.dp))

            // Translator filter inside download sheet
            if (translators.size > 1) {
                Text("Переводчик:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactChip(
                        label = "Все",
                        selected = chosenTranslator == null,
                        onClick = { chosenTranslator = null }
                    )
                    translators.forEach { (name, count) ->
                        CompactChip(
                            label = "$name ($count)",
                            selected = chosenTranslator == name,
                            onClick = { chosenTranslator = name }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (availableChapters.isEmpty()) {
                Text(
                    text = "Все доступные бесплатные главы уже скачаны!",
                    fontSize = 13.sp,
                    color = MintSuccess,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                // Quick count presets + Выбрать все
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5, 10, 25, 50).filter { it < availableChapters.size }.forEach { preset ->
                        CompactChip(
                            label = "$preset гл.",
                            selected = selectedKeys.size == preset,
                            onClick = {
                                customCount = preset
                                selectFirstN(preset)
                            }
                        )
                    }
                    CompactChip(
                        label = "Выбрать все (${availableChapters.size})",
                        selected = selectedKeys.size == availableChapters.size,
                        onClick = {
                            if (selectedKeys.size == availableChapters.size) {
                                selectedKeys.clear()
                            } else {
                                customCount = availableChapters.size
                                selectFirstN(availableChapters.size)
                            }
                        }
                    )
                }

                Spacer(Modifier.height(8.dp))

                // Custom count stepper
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Количество глав:", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                customCount = (customCount - 1).coerceAtLeast(1)
                                selectFirstN(customCount)
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Меньше", modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = "${selectedKeys.size} / ${availableChapters.size}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(
                            onClick = {
                                customCount = (customCount + 1).coerceAtMost(availableChapters.size)
                                selectFirstN(customCount)
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Больше", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                // Manual chapter selection list
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    items(availableChapters, key = { it.uniqueKey }) { ch ->
                        val checked = ch.uniqueKey in selectedKeys
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedKeys.remove(ch.uniqueKey)
                                    else selectedKeys.add(ch.uniqueKey)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) {
                                        if (ch.uniqueKey !in selectedKeys) selectedKeys.add(ch.uniqueKey)
                                    } else {
                                        selectedKeys.remove(ch.uniqueKey)
                                    }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ch.displayTitle,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (ch.scanlator.isNotBlank()) {
                                    Text(
                                        text = ch.scanlator,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Отмена")
                    }
                    Button(
                        enabled = selectedKeys.isNotEmpty(),
                        onClick = {
                            val chosenSet = selectedKeys.toSet()
                            onDownload(availableChapters.filter { it.uniqueKey in chosenSet })
                        },
                        modifier = Modifier.weight(2f)
                    ) {
                        Text("Скачать (${selectedKeys.size})")
                    }
                }
            }
        }
    }
}
