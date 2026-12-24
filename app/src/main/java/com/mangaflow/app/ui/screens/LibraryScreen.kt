package com.mangaflow.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.local.LibraryMangaEntity
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CategoryPickerSheet
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactSearchBar
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.MangaGridCard
import kotlinx.coroutines.launch

private enum class LibrarySort(val label: String) {
    RECENT("Недавние"),
    TITLE("По названию"),
    ADDED("По дате добавления")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    repository: MangaRepository,
    onOpenManga: (String) -> Unit
) {
    val libraryItems by repository.observeLibrary().collectAsState(initial = emptyList())
    val allDownloads by repository.observeAllDownloads().collectAsState(initial = emptyList())
    val offlineOnlyMode by repository.preferences.offlineOnlyMode.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedCategory by remember { mutableStateOf<LibraryCategory?>(null) }
    var selectedType by remember { mutableStateOf<ContentType?>(null) } // null = Все, MANGA, RANOBE
    var onlyDownloaded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(LibrarySort.RECENT) }
    var showSortMenu by remember { mutableStateOf(false) }
    var categoryEditTarget by remember { mutableStateOf<LibraryMangaEntity?>(null) }

    val downloadsByManga = remember(allDownloads) {
        allDownloads.groupBy { it.mangaKey }.mapValues { it.value.size }
    }

    val typeFiltered = remember(libraryItems, selectedType) {
        libraryItems.filter { selectedType == null || it.contentType == selectedType }
    }

    val countsByCategory = remember(typeFiltered) {
        LibraryCategory.entries.associateWith { cat ->
            typeFiltered.count { it.category == cat }
        }
    }

    val filtered = remember(typeFiltered, selectedCategory, onlyDownloaded, searchQuery, sortMode, downloadsByManga) {
        typeFiltered
            .filter { item ->
                (selectedCategory == null || item.category == selectedCategory) &&
                    (!onlyDownloaded || (downloadsByManga[item.uniqueKey] ?: 0) > 0) &&
                    (searchQuery.isBlank() || item.title.contains(searchQuery, ignoreCase = true) ||
                        item.altTitle.contains(searchQuery, ignoreCase = true))
            }
            .let { list ->
                when (sortMode) {
                    LibrarySort.RECENT -> list.sortedByDescending { maxOf(it.lastReadAt, it.addedAt) }
                    LibrarySort.TITLE -> list.sortedBy { it.title.lowercase() }
                    LibrarySort.ADDED -> list.sortedByDescending { it.addedAt }
                }
            }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactTopBar(
            title = if (offlineOnlyMode) "Библиотека • Оффлайн" else "Библиотека",
            actions = {
                if (offlineOnlyMode) {
                    Icon(
                        imageVector = Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = "Поиск", modifier = Modifier.size(19.dp))
                }
                Box {
                    IconButton(
                        onClick = { showSortMenu = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Сортировка", modifier = Modifier.size(19.dp))
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        LibrarySort.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label) },
                                onClick = {
                                    sortMode = mode
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }
        )

        if (showSearch) {
            CompactSearchBar(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Фильтр по названию...",
                onSearch = {},
                onClear = { searchQuery = "" },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        // Compact categories row: Все, Читаю, В планах, Прочитано, Брошено
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactChip(
                label = "Все (${typeFiltered.size})",
                selected = selectedCategory == null,
                onClick = { selectedCategory = null }
            )
            LibraryCategory.entries.forEach { cat ->
                val count = countsByCategory[cat] ?: 0
                CompactChip(
                    label = "${cat.labelRu} ($count)",
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat }
                )
            }
        }

        // Compact type + offline filter row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactChip(
                label = "Всё",
                selected = selectedType == null,
                onClick = { selectedType = null }
            )
            CompactChip(
                label = "Манга",
                selected = selectedType == ContentType.MANGA,
                onClick = { selectedType = if (selectedType == ContentType.MANGA) null else ContentType.MANGA }
            )
            CompactChip(
                label = "Ранобэ",
                selected = selectedType == ContentType.RANOBE,
                onClick = { selectedType = if (selectedType == ContentType.RANOBE) null else ContentType.RANOBE }
            )
            CompactChip(
                label = "Оффлайн",
                selected = onlyDownloaded,
                onClick = { onlyDownloaded = !onlyDownloaded },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                }
            )
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkBorder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (libraryItems.isEmpty()) "В библиотеке пока пусто" else "В этой категории нет тайтлов",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Добавляйте мангу или ранобэ в «Читаю», «В планах», «Прочитано» или «Брошено». Удерживайте карточку для смены категории.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 100.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.uniqueKey }) { entity ->
                    val langBadge = MangaLanguage.entries.firstOrNull { it.code == entity.languageCode }?.badge ?: "RU"
                    Box(
                        modifier = Modifier.combinedClickable(
                            onClick = {
                                repository.cacheManga(entity.toMangaItem())
                                onOpenManga(entity.uniqueKey)
                            },
                            onLongClick = { categoryEditTarget = entity }
                        )
                    ) {
                        MangaGridCard(
                            title = entity.title,
                            coverUrl = entity.localCoverPath?.takeIf { it.isNotBlank() } ?: entity.coverUrl,
                            sourceBadge = entity.sourceName,
                            langBadge = langBadge,
                            categoryBadge = entity.category.labelRu,
                            downloadedCount = downloadsByManga[entity.uniqueKey] ?: 0,
                            onClick = {
                                repository.cacheManga(entity.toMangaItem())
                                onOpenManga(entity.uniqueKey)
                            }
                        )
                    }
                }
            }
        }
    }

    categoryEditTarget?.let { target ->
        CategoryPickerSheet(
            currentCategory = target.category,
            onSelectCategory = { newCat ->
                scope.launch { repository.updateCategory(target.uniqueKey, newCat) }
            },
            onRemove = {
                scope.launch { repository.removeFromLibrary(target.uniqueKey) }
            },
            onDismiss = { categoryEditTarget = null }
        )
    }
}
