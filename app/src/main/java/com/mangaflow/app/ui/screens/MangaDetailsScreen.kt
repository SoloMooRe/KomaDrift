package com.mangaflow.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.DownloadStatus
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CategoryPickerSheet
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.MangaCoverImage
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.AmberWarn
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

@Composable
fun MangaDetailsScreen(
    mangaKey: String,
    repository: MangaRepository,
    onBack: () -> Unit,
    onOpenReader: (mangaKey: String, chapterId: String) -> Unit
) {
    val selectedGlobalLang by repository.preferences.selectedLanguage.collectAsState()
    val libraryEntity by repository.observeLibraryManga(mangaKey).collectAsState(initial = null)
    val progressList by repository.observeProgressForManga(mangaKey).collectAsState(initial = emptyList())
    val downloadedList by repository.observeDownloadsForManga(mangaKey).collectAsState(initial = emptyList())
    val activeTasks by repository.downloadManager.activeTasks.collectAsState()
    val scope = rememberCoroutineScope()

    var details by remember { mutableStateOf<MangaDetails?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var expandDescription by remember { mutableStateOf(false) }
    var reverseOrder by remember { mutableStateOf(false) }
    var chapterLangFilter by remember { mutableStateOf(MangaLanguage.ALL) }
    var showCategorySheet by remember { mutableStateOf(false) }

    val readChapterIds = remember(progressList) {
        progressList.filter { it.isRead }.map { it.chapterId }.toSet()
    }
    val downloadedKeys = remember(downloadedList) {
        downloadedList.map { it.chapterKey }.toSet()
    }

    fun loadDetails() {
        scope.launch {
            isLoading = true
            errorMsg = null
            try {
                details = repository.getMangaDetails(mangaKey, selectedGlobalLang)
            } catch (e: Exception) {
                errorMsg = e.message ?: "Не удалось загрузить информацию"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(mangaKey) { loadDetails() }

    val displayedChapters = remember(details, reverseOrder, chapterLangFilter) {
        val base = details?.chapters.orEmpty().filter { ch ->
            chapterLangFilter == MangaLanguage.ALL || ch.language == chapterLangFilter
        }
        if (reverseOrder) base.reversed() else base
    }

    val continueChapter: ChapterItem? = remember(details, libraryEntity, readChapterIds) {
        val list = details?.chapters.orEmpty()
        if (list.isEmpty()) null
        else {
            val lastId = libraryEntity?.lastReadChapterId
            list.firstOrNull { it.id == lastId }
                ?: list.lastOrNull { it.id !in readChapterIds }
                ?: list.last()
        }
    }

    Scaffold(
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
                    onClick = { onOpenReader(mangaKey, continueChapter.id) },
                    icon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                    text = {
                        Text(if (libraryEntity?.lastReadChapterId != null) "Продолжить" else "Читать")
                    }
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
                        Button(onClick = { loadDetails() }) { Text("Повторить") }
                    }
                }
            }

            details != null -> {
                val d = details!!
                val inLib = libraryEntity?.inLibrary == true

                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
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
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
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
                                enabled = displayedChapters.isNotEmpty(),
                                onClick = {
                                    val toDownload = displayedChapters
                                        .filter { it.uniqueKey !in downloadedKeys && !it.isPaid }
                                        .take(10)
                                    repository.downloadManager.enqueueBatch(d.manga, toDownload)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Скачать (10)", fontSize = 13.sp, maxLines = 1)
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
                            val isDownloaded = chapter.uniqueKey in downloadedKeys
                            val task = activeTasks[chapter.uniqueKey]
                            val isDownloading = task != null &&
                                (task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.DOWNLOADING)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenReader(mangaKey, chapter.id) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isRead) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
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
                                            fontWeight = if (isRead) FontWeight.Normal else FontWeight.Medium,
                                            color = if (isRead) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(chapter.language.badge, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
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
            onRemove = { scope.launch { repository.removeFromLibrary(mangaKey) } },
            onDismiss = { showCategorySheet = false }
        )
    }
}
