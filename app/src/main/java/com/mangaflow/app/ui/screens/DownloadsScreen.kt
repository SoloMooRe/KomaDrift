package com.mangaflow.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.local.AppCacheCleaner
import com.mangaflow.app.data.local.DownloadedChapterEntity
import com.mangaflow.app.data.local.LibraryMangaEntity
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.DownloadStatus
import com.mangaflow.app.data.model.DownloadTaskState
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.MangaCoverImage
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

private data class DownloadedMangaGroup(
    val mangaKey: String,
    val title: String,
    val coverPathOrUrl: String,
    val sourceName: String,
    val status: String,
    val contentType: ContentType,
    val langBadge: String,
    val lastReadChapterId: String?,
    val lastReadChapterTitle: String?,
    val chapters: List<DownloadedChapterEntity>,
    val totalSizeBytes: Long,
    val latestDownloadAt: Long
)

private fun parseDownloadChapterNum(raw: String): Double {
    val clean = raw.trim().replace(',', '.')
    clean.toDoubleOrNull()?.let { return it }
    return Regex("(\\d+(?:\\.\\d+)?)").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.MAX_VALUE
}

private fun sortDownloadedChaptersAscending(list: List<DownloadedChapterEntity>): List<DownloadedChapterEntity> {
    if (list.size <= 1) return list
    val numToVols = HashMap<Double, MutableSet<Double>>()
    list.forEach { e ->
        val n = parseDownloadChapterNum(e.chapterNumber)
        val v = parseDownloadChapterNum(e.chapterVolume)
        if (n < Double.MAX_VALUE && v < Double.MAX_VALUE && v > 0.0) {
            numToVols.getOrPut(n) { HashSet() }.add(v)
        }
    }
    val resetPerVol = numToVols.values.any { it.size > 1 }
    return if (resetPerVol) {
        list.sortedWith(
            compareBy(
                { parseDownloadChapterNum(it.chapterVolume) },
                { parseDownloadChapterNum(it.chapterNumber) },
                { it.chapterId }
            )
        )
    } else {
        list.sortedWith(
            compareBy(
                { parseDownloadChapterNum(it.chapterNumber) },
                { parseDownloadChapterNum(it.chapterVolume) },
                { it.chapterId }
            )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    repository: MangaRepository,
    onOpenReader: (mangaKey: String, chapterId: String) -> Unit,
    onOpenManga: (mangaKey: String) -> Unit
) {
    val activeTasksMap by repository.downloadManager.activeTasks.collectAsState()
    val rawDownloaded by repository.observeAllDownloads().collectAsState(initial = emptyList())
    val allMangaMeta by repository.observeAllMangaMetadata().collectAsState(initial = emptyList())
    val libraryViewMode by repository.preferences.libraryViewMode.collectAsState()
    val scope = rememberCoroutineScope()

    val metaByKey = remember(allMangaMeta) {
        allMangaMeta.associateBy { it.uniqueKey }
    }

    val activeTasks = remember(activeTasksMap) {
        activeTasksMap.values.filter { it.status != DownloadStatus.COMPLETED }
    }

    // Group all downloaded chapters by manga, matching Library offline preview style!
    val downloadedGroups = remember(rawDownloaded, metaByKey) {
        if (rawDownloaded.isEmpty()) return@remember emptyList()
        rawDownloaded.groupBy { it.mangaKey }
            .map { (mKey, list) ->
                val meta: LibraryMangaEntity? = metaByKey[mKey]
                val sortedChapters = sortDownloadedChaptersAscending(list)
                val first = sortedChapters.first()
                val sourceInfo = repository.sourceRegistry.getById(first.sourceId)?.info
                val cover = meta?.localCoverPath?.takeIf { it.isNotBlank() }
                    ?: meta?.coverUrl?.takeIf { it.isNotBlank() }
                    ?: ""
                val langBadge = MangaLanguage.entries
                    .firstOrNull { it.code == (meta?.languageCode ?: first.languageCode) }?.badge ?: "RU"
                DownloadedMangaGroup(
                    mangaKey = mKey,
                    title = meta?.title?.takeIf { it.isNotBlank() } ?: first.mangaTitle,
                    coverPathOrUrl = cover,
                    sourceName = meta?.sourceName?.takeIf { it.isNotBlank() } ?: sourceInfo?.name ?: first.sourceId,
                    status = meta?.status.orEmpty(),
                    contentType = meta?.contentType ?: first.contentType,
                    langBadge = langBadge,
                    lastReadChapterId = meta?.lastReadChapterId,
                    lastReadChapterTitle = meta?.lastReadChapterTitle,
                    chapters = sortedChapters,
                    totalSizeBytes = sortedChapters.sumOf { it.sizeBytes },
                    latestDownloadAt = sortedChapters.maxOfOrNull { it.downloadedAt } ?: 0L
                )
            }
            .sortedByDescending { it.latestDownloadAt }
    }

    val totalSizeBytes = remember(rawDownloaded) {
        rawDownloaded.sumOf { it.sizeBytes }
    }

    // Level 2 state: currently opened downloaded title (null = grouped titles list)
    var openedMangaKey by remember { mutableStateOf<String?>(null) }

    // Selection states (Level 1 = whole titles, Level 2 = individual chapters inside a title)
    var titleSelectionMode by remember { mutableStateOf(false) }
    var selectedMangaKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirmDeleteTitles by remember { mutableStateOf(false) }

    var chapterSelectionMode by remember { mutableStateOf(false) }
    var selectedChapterKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirmDeleteChapters by remember { mutableStateOf(false) }

    val openedGroup = remember(openedMangaKey, downloadedGroups) {
        openedMangaKey?.let { key -> downloadedGroups.firstOrNull { it.mangaKey == key } }
    }

    // If all chapters of the opened title were deleted, return cleanly to titles list
    LaunchedEffect(openedMangaKey, openedGroup) {
        if (openedMangaKey != null && openedGroup == null) {
            openedMangaKey = null
            chapterSelectionMode = false
            selectedChapterKeys = emptySet()
        }
    }

    // Handle Android Back button cleanly across selection modes and Level 2 detail view
    BackHandler(enabled = openedGroup != null || titleSelectionMode || chapterSelectionMode) {
        when {
            chapterSelectionMode -> {
                chapterSelectionMode = false
                selectedChapterKeys = emptySet()
            }
            openedGroup != null -> {
                openedMangaKey = null
                chapterSelectionMode = false
                selectedChapterKeys = emptySet()
            }
            titleSelectionMode -> {
                titleSelectionMode = false
                selectedMangaKeys = emptySet()
            }
        }
    }

    fun toggleMangaSelection(mKey: String) {
        titleSelectionMode = true
        val next = if (mKey in selectedMangaKeys) selectedMangaKeys - mKey else selectedMangaKeys + mKey
        selectedMangaKeys = next
        if (next.isEmpty()) titleSelectionMode = false
    }

    fun toggleChapterSelection(chKey: String) {
        chapterSelectionMode = true
        val next = if (chKey in selectedChapterKeys) selectedChapterKeys - chKey else selectedChapterKeys + chKey
        selectedChapterKeys = next
        if (next.isEmpty()) chapterSelectionMode = false
    }

    val dangerRed = Color(0xFFFF4D67)

    // =========================================================================
    // LEVEL 2: DOWNLOADED CHAPTERS INSIDE A SPECIFIC TITLE
    // =========================================================================
    if (openedGroup != null) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (chapterSelectionMode) {
                CompactTopBar(
                    title = "Выбрано глав: ${selectedChapterKeys.size}",
                    leading = {
                        IconButton(
                            onClick = {
                                chapterSelectionMode = false
                                selectedChapterKeys = emptySet()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Отмена", modifier = Modifier.size(20.dp))
                        }
                    },
                    actions = {
                        val allSelected = openedGroup.chapters.isNotEmpty() &&
                            openedGroup.chapters.all { it.chapterKey in selectedChapterKeys }
                        IconButton(
                            onClick = {
                                selectedChapterKeys = if (allSelected) {
                                    emptySet()
                                } else {
                                    openedGroup.chapters.map { it.chapterKey }.toSet()
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SelectAll,
                                contentDescription = "Выбрать все главы",
                                tint = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )
            } else {
                CompactTopBar(
                    title = openedGroup.title,
                    leading = {
                        IconButton(
                            onClick = {
                                openedMangaKey = null
                                chapterSelectionMode = false
                                selectedChapterKeys = emptySet()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                chapterSelectionMode = true
                                selectedChapterKeys = emptySet()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = "Выделить главы для удаления",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { onOpenManga(openedGroup.mangaKey) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Открыть страницу тайтла",
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                )
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Offline preview header card for this downloaded title
                item(key = "header_${openedGroup.mangaKey}") {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(64.dp)
                                    .height(92.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            ) {
                                MangaCoverImage(
                                    coverPathOrUrl = openedGroup.coverPathOrUrl,
                                    contentDescription = openedGroup.title,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = openedGroup.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${openedGroup.sourceName} • ${openedGroup.contentType.labelRu}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Скачано: ${openedGroup.chapters.size} гл. • ${AppCacheCleaner.formatBytes(openedGroup.totalSizeBytes)}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MintSuccess
                                )
                                Spacer(Modifier.height(2.dp))
                                val targetChapter = openedGroup.chapters.firstOrNull {
                                    it.chapterId == openedGroup.lastReadChapterId
                                } ?: openedGroup.chapters.first()
                                Button(
                                    onClick = { onOpenReader(openedGroup.mangaKey, targetChapter.chapterId) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (openedGroup.lastReadChapterId != null) "Продолжить оффлайн" else "Читать оффлайн",
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "chapters_section_label") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Скачанные главы (${openedGroup.chapters.size})",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!chapterSelectionMode) {
                            TextButton(
                                onClick = {
                                    chapterSelectionMode = true
                                    selectedChapterKeys = emptySet()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Выделить", fontSize = 12.sp)
                            }
                        }
                    }
                }

                items(openedGroup.chapters, key = { it.chapterKey }) { ch ->
                    val isSelected = ch.chapterKey in selectedChapterKeys
                    val unit = if (ch.contentType == ContentType.RANOBE) "абз." else "стр."
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        border = if (isSelected) BorderStroke(1.5.dp, dangerRed) else null,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                dangerRed.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = {
                                    if (chapterSelectionMode) {
                                        toggleChapterSelection(ch.chapterKey)
                                    } else {
                                        onOpenReader(ch.mangaKey, ch.chapterId)
                                    }
                                },
                                onLongClick = { toggleChapterSelection(ch.chapterKey) }
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Selection toggle button right on each chapter row
                            IconButton(
                                onClick = { toggleChapterSelection(ch.chapterKey) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSelected) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.RadioButtonUnchecked
                                    },
                                    contentDescription = "Выделить главу",
                                    tint = if (isSelected) {
                                        dangerRed
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (chapterSelectionMode) 0.9f else 0.5f)
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ch.chapterTitle,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ch.pageCount} $unit • ${AppCacheCleaner.formatBytes(ch.sizeBytes)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!chapterSelectionMode) {
                                IconButton(
                                    onClick = { onOpenReader(ch.mangaKey, ch.chapterId) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Читать",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch { repository.downloadManager.deleteDownload(ch.chapterKey) }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Удалить главу",
                                        tint = dangerRed,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (chapterSelectionMode) {
                val selectedBytes = openedGroup.chapters
                    .filter { it.chapterKey in selectedChapterKeys }
                    .sumOf { it.sizeBytes }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val allSelected = openedGroup.chapters.all { it.chapterKey in selectedChapterKeys }
                                    selectedChapterKeys = if (allSelected) {
                                        emptySet()
                                    } else {
                                        openedGroup.chapters.map { it.chapterKey }.toSet()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                val allSelected = openedGroup.chapters.all { it.chapterKey in selectedChapterKeys }
                                Text(if (allSelected) "Снять все" else "Выбрать все", fontSize = 12.5.sp)
                            }
                            Button(
                                enabled = selectedChapterKeys.isNotEmpty(),
                                onClick = { showConfirmDeleteChapters = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = dangerRed,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(38.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (selectedChapterKeys.isNotEmpty()) {
                                        "Удалить (${selectedChapterKeys.size}) • ${AppCacheCleaner.formatBytes(selectedBytes)}"
                                    } else {
                                        "Удалить главы"
                                    },
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showConfirmDeleteChapters) {
            val count = selectedChapterKeys.size
            val bytes = openedGroup.chapters.filter { it.chapterKey in selectedChapterKeys }.sumOf { it.sizeBytes }
            AlertDialog(
                onDismissRequest = { showConfirmDeleteChapters = false },
                title = { Text("Удалить выбранные главы?") },
                text = {
                    Text("Будет удалено глав: $count (${AppCacheCleaner.formatBytes(bytes)}). Тайтл останется в библиотеке.")
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = dangerRed, contentColor = Color.White),
                        onClick = {
                            val toDelete = selectedChapterKeys.toList()
                            showConfirmDeleteChapters = false
                            chapterSelectionMode = false
                            selectedChapterKeys = emptySet()
                            scope.launch {
                                repository.downloadManager.deleteDownloadsBatch(toDelete)
                            }
                        }
                    ) {
                        Text("Удалить")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirmDeleteChapters = false }) {
                        Text("Отмена")
                    }
                }
            )
        }
        return
    }

    // =========================================================================
    // LEVEL 1: GROUPED DOWNLOADED TITLES (LIBRARY-STYLE PREVIEWS + ACTIVE QUEUE)
    // =========================================================================
    Column(modifier = Modifier.fillMaxSize()) {
        if (titleSelectionMode) {
            CompactTopBar(
                title = "Выбрано тайтлов: ${selectedMangaKeys.size}",
                leading = {
                    IconButton(
                        onClick = {
                            titleSelectionMode = false
                            selectedMangaKeys = emptySet()
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Отмена", modifier = Modifier.size(20.dp))
                    }
                },
                actions = {
                    val allSelected = downloadedGroups.isNotEmpty() &&
                        downloadedGroups.all { it.mangaKey in selectedMangaKeys }
                    IconButton(
                        onClick = {
                            selectedMangaKeys = if (allSelected) {
                                emptySet()
                            } else {
                                downloadedGroups.map { it.mangaKey }.toSet()
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = "Выбрать все тайтлы",
                            tint = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        } else {
            CompactTopBar(
                title = "Загрузки (Оффлайн)",
                actions = {
                    if (downloadedGroups.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                val nextMode = if (libraryViewMode == "grid") "list" else "grid"
                                repository.preferences.setLibraryViewMode(nextMode)
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (libraryViewMode == "grid") {
                                    Icons.AutoMirrored.Rounded.ViewList
                                } else {
                                    Icons.Rounded.GridView
                                },
                                contentDescription = "Вид списка",
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                titleSelectionMode = true
                                selectedMangaKeys = emptySet()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = "Выделить тайтлы для удаления",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(7.dp)
                    ) {
                        Text(
                            text = AppCacheCleaner.formatBytes(totalSizeBytes),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            )
        }

        if (activeTasks.isEmpty() && downloadedGroups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadForOffline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Нет скачанных глав", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Скачивайте главы манги или ранобэ, чтобы читать их полностью оффлайн.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            Column(modifier = Modifier.weight(1f)) {
                // Active download queue section (always visible at top when active)
                if (activeTasks.isNotEmpty()) {
                    ActiveQueueSection(
                        activeTasks = activeTasks,
                        dangerRed = dangerRed,
                        onCancelAll = { repository.downloadManager.cancelAllDownloads() },
                        onCancelTask = { repository.downloadManager.cancelDownload(it) }
                    )
                }

                if (downloadedGroups.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Скачанные тайтлы (${downloadedGroups.size} • ${rawDownloaded.size} гл.)",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (libraryViewMode == "grid") {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 104.dp),
                            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            items(downloadedGroups, key = { it.mangaKey }) { group ->
                                val isSelected = group.mangaKey in selectedMangaKeys
                                DownloadedMangaGridPreview(
                                    group = group,
                                    selectionMode = titleSelectionMode,
                                    isSelected = isSelected,
                                    dangerRed = dangerRed,
                                    onClick = {
                                        if (titleSelectionMode) {
                                            toggleMangaSelection(group.mangaKey)
                                        } else {
                                            openedMangaKey = group.mangaKey
                                        }
                                    },
                                    onLongClick = { toggleMangaSelection(group.mangaKey) },
                                    onToggleSelect = { toggleMangaSelection(group.mangaKey) }
                                )
                            }
                        }
                    } else {
                        // Library-style compact list with cover previews + direct selection button on each preview!
                        LazyColumn(
                            contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            items(downloadedGroups, key = { it.mangaKey }) { group ->
                                val isSelected = group.mangaKey in selectedMangaKeys
                                DownloadedMangaListPreview(
                                    group = group,
                                    selectionMode = titleSelectionMode,
                                    isSelected = isSelected,
                                    dangerRed = dangerRed,
                                    onClick = {
                                        if (titleSelectionMode) {
                                            toggleMangaSelection(group.mangaKey)
                                        } else {
                                            openedMangaKey = group.mangaKey
                                        }
                                    },
                                    onLongClick = { toggleMangaSelection(group.mangaKey) },
                                    onToggleSelect = { toggleMangaSelection(group.mangaKey) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom batch-delete bar when selecting whole downloaded titles
        if (titleSelectionMode) {
            val selectedGroups = downloadedGroups.filter { it.mangaKey in selectedMangaKeys }
            val selectedBytes = selectedGroups.sumOf { it.totalSizeBytes }
            val selectedChaptersTotal = selectedGroups.sumOf { it.chapters.size }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val allSelected = downloadedGroups.all { it.mangaKey in selectedMangaKeys }
                                selectedMangaKeys = if (allSelected) {
                                    emptySet()
                                } else {
                                    downloadedGroups.map { it.mangaKey }.toSet()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                        ) {
                            val allSelected = downloadedGroups.all { it.mangaKey in selectedMangaKeys }
                            Text(if (allSelected) "Снять все" else "Выбрать все", fontSize = 12.5.sp)
                        }
                        Button(
                            enabled = selectedMangaKeys.isNotEmpty(),
                            onClick = { showConfirmDeleteTitles = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = dangerRed,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1.5f)
                                .height(38.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (selectedMangaKeys.isNotEmpty()) {
                                    "Удалить (${selectedGroups.size} • $selectedChaptersTotal гл.)"
                                } else {
                                    "Удалить тайтлы"
                                },
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (selectedBytes > 0L) {
                        Text(
                            text = "Будет освобождено: ${AppCacheCleaner.formatBytes(selectedBytes)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 6.dp)
                        )
                    }
                }
            }
        }
    }

    if (showConfirmDeleteTitles) {
        val selectedGroups = downloadedGroups.filter { it.mangaKey in selectedMangaKeys }
        val totalCh = selectedGroups.sumOf { it.chapters.size }
        val totalB = selectedGroups.sumOf { it.totalSizeBytes }
        AlertDialog(
            onDismissRequest = { showConfirmDeleteTitles = false },
            title = { Text("Удалить скачанные тайтлы?") },
            text = {
                Text(
                    "Будут удалены все скачанные главы для выбранных тайтлов (${selectedGroups.size} шт., всего $totalCh гл., ${AppCacheCleaner.formatBytes(totalB)}). Тайтлы останутся в библиотеке."
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = dangerRed, contentColor = Color.White),
                    onClick = {
                        val toDelete = selectedMangaKeys.toList()
                        showConfirmDeleteTitles = false
                        titleSelectionMode = false
                        selectedMangaKeys = emptySet()
                        scope.launch {
                            repository.downloadManager.deleteAllDownloadsForManga(toDelete)
                        }
                    }
                ) {
                    Text("Удалить целиком")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDeleteTitles = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun ActiveQueueSection(
    activeTasks: List<DownloadTaskState>,
    dangerRed: Color,
    onCancelAll: () -> Unit,
    onCancelTask: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Очередь загрузки (${activeTasks.size})",
                style = MaterialTheme.typography.titleMedium
            )
            OutlinedButton(
                onClick = onCancelAll,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = dangerRed),
                border = BorderStroke(1.dp, dangerRed.copy(alpha = 0.85f)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Отменить все", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 210.dp)
        ) {
            items(activeTasks, key = { "task_${it.chapterKey}" }) { task ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.mangaTitle,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = task.chapterTitle,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onCancelTask(task.chapterKey) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Отменить",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        when (task.status) {
                            DownloadStatus.QUEUED -> {
                                Text("В очереди...", fontSize = 11.sp)
                                Spacer(Modifier.height(3.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            DownloadStatus.DOWNLOADING -> {
                                val progress = if (task.totalPages > 0) {
                                    task.currentPage.toFloat() / task.totalPages.toFloat()
                                } else 0f
                                Text(
                                    text = if (task.totalPages > 0) {
                                        "Загрузка: ${task.currentPage} / ${task.totalPages}"
                                    } else {
                                        "Загрузка данных..."
                                    },
                                    fontSize = 11.sp
                                )
                                Spacer(Modifier.height(3.dp))
                                if (task.totalPages > 0) {
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                            DownloadStatus.FAILED -> {
                                Text(
                                    text = "Ошибка: ${task.error ?: "не удалось скачать"}",
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 11.sp
                                )
                            }
                            DownloadStatus.COMPLETED -> Unit
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadedMangaListPreview(
    group: DownloadedMangaGroup,
    selectionMode: Boolean,
    isSelected: Boolean,
    dangerRed: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) dangerRed.copy(alpha = 0.14f) else Color.Transparent
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Cover preview (matching LibraryListRow 62x88dp) with direct selection circle button
            Box(
                modifier = Modifier
                    .width(62.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(8.dp))
            ) {
                MangaCoverImage(
                    coverPathOrUrl = group.coverPathOrUrl,
                    contentDescription = group.title,
                    modifier = Modifier.fillMaxSize()
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(dangerRed.copy(alpha = 0.28f))
                    )
                }
                // Selection button right on the preview cover!
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSelected) dangerRed
                            else Color.Black.copy(alpha = if (selectionMode) 0.65f else 0.45f)
                        )
                        .clickable(onClick = onToggleSelect)
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Выбрано",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    } else {
                        Surface(
                            color = Color.Transparent,
                            shape = CircleShape,
                            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.88f)),
                            modifier = Modifier.size(13.dp)
                        ) {}
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 84.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = group.title,
                        fontSize = 14.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${group.sourceName} • ${group.contentType.labelRu} • ${AppCacheCleaner.formatBytes(group.totalSizeBytes)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val rangeText = if (group.chapters.size == 1) {
                        group.chapters.first().chapterTitle
                    } else {
                        val firstNum = group.chapters.first().chapterNumber.ifBlank { group.chapters.first().chapterTitle }
                        val lastNum = group.chapters.last().chapterNumber.ifBlank { group.chapters.last().chapterTitle }
                        "Гл. $firstNum — $lastNum"
                    }
                    Text(
                        text = rangeText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(MintSuccess.copy(alpha = 0.18f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = MintSuccess,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = "${group.chapters.size} гл.",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MintSuccess
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f),
            modifier = Modifier.padding(start = 86.dp, end = 12.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadedMangaGridPreview(
    group: DownloadedMangaGroup,
    selectionMode: Boolean,
    isSelected: Boolean,
    dangerRed: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(10.dp),
        border = if (isSelected) BorderStroke(2.dp, dangerRed) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) dangerRed.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.68f)
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
            ) {
                MangaCoverImage(
                    coverPathOrUrl = group.coverPathOrUrl,
                    contentDescription = group.title,
                    modifier = Modifier.fillMaxSize()
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(dangerRed.copy(alpha = 0.25f))
                    )
                }

                // Top bar: source badge + direct selection toggle button on preview!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    SmallBadge(
                        text = group.sourceName,
                        containerColor = Color.Black.copy(alpha = 0.72f),
                        contentColor = Color.White,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(3.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) dangerRed
                                else Color.Black.copy(alpha = if (selectionMode) 0.65f else 0.45f)
                            )
                            .clickable(onClick = onToggleSelect)
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Выбрано",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Surface(
                                color = Color.Transparent,
                                shape = CircleShape,
                                border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.88f)),
                                modifier = Modifier.size(13.dp)
                            ) {}
                        }
                    }
                }

                // Bottom scrim: size + downloaded chapters count badge
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
                            )
                        )
                        .padding(horizontal = 5.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = AppCacheCleaner.formatBytes(group.totalSizeBytes),
                            color = Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(MintSuccess.copy(alpha = 0.92f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(10.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = "${group.chapters.size}",
                                color = Color.Black,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Text(
                text = group.title,
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = 6.dp, vertical = 5.dp)
                    .height(30.dp)
            )
        }
    }
}
