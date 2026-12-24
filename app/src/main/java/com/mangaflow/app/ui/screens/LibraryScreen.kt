package com.mangaflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.MangaLibImportResult
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CategoryPickerSheet
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactSearchBar
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.MangaGridCard
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

private enum class LibrarySort(val label: String) {
    RECENT("Недавние"),
    TITLE("По названию"),
    ADDED("По дате добавления")
}

@Composable
fun LibraryScreen(
    repository: MangaRepository,
    onOpenManga: (String) -> Unit
) {
    val libraryItems by repository.observeLibrary().collectAsState(initial = emptyList())
    val allDownloads by repository.observeAllDownloads().collectAsState(initial = emptyList())
    val offlineOnlyMode by repository.preferences.offlineOnlyMode.collectAsState()
    val authStates by repository.preferences.authStates.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedCategory by remember { mutableStateOf<LibraryCategory?>(null) }
    var selectedType by remember { mutableStateOf<ContentType?>(null) } // null = Все, MANGA, RANOBE
    var onlyDownloaded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(LibrarySort.RECENT) }
    var showSortMenu by remember { mutableStateOf(false) }

    // Long-press multi-select state
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchCategorySheet by remember { mutableStateOf(false) }

    // MangaLib import dialog state
    var showImportDialog by remember { mutableStateOf(false) }
    var importUserInput by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var importResult by remember { mutableStateOf<MangaLibImportResult?>(null) }

    val selectionMode = selectedKeys.isNotEmpty()
    val mangaLibLoggedIn = authStates["mangalib"]?.isLoggedIn == true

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

    fun toggleSelection(key: String) {
        selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selectionMode) {
            CompactTopBar(
                title = "Выбрано: ${selectedKeys.size}",
                leading = {
                    IconButton(
                        onClick = { selectedKeys = emptySet() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Отмена", modifier = Modifier.size(20.dp))
                    }
                },
                actions = {
                    val allVisibleSelected = filtered.isNotEmpty() && filtered.all { it.uniqueKey in selectedKeys }
                    IconButton(
                        onClick = {
                            selectedKeys = if (allVisibleSelected) {
                                emptySet()
                            } else {
                                filtered.map { it.uniqueKey }.toSet()
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = "Выбрать все",
                            tint = if (allVisibleSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        } else {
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
                    if (!offlineOnlyMode) {
                        CompactChip(
                            label = "MangaLib",
                            selected = false,
                            onClick = {
                                importError = null
                                importResult = null
                                importProgress = ""
                                showImportDialog = true
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = "Импорт с MangaLib",
                                    modifier = Modifier.size(13.dp)
                                )
                            }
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
        }

        if (showSearch && !selectionMode) {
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
                    .weight(1f)
                    .fillMaxWidth()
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
                        text = "Добавляйте тайтлы из каталога или импортируйте свои закладки с MangaLib. Долгое нажатие запускает выбор.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (libraryItems.isEmpty() && !offlineOnlyMode) {
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = {
                                importError = null
                                importResult = null
                                importProgress = ""
                                showImportDialog = true
                            }
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Импорт с MangaLib", fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 100.dp),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 6.dp,
                    bottom = if (selectionMode) 12.dp else 10.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                items(filtered, key = { it.uniqueKey }) { entity ->
                    val langBadge = MangaLanguage.entries.firstOrNull { it.code == entity.languageCode }?.badge ?: "RU"
                    val isSelected = entity.uniqueKey in selectedKeys
                    MangaGridCard(
                        title = entity.title,
                        coverUrl = entity.localCoverPath?.takeIf { it.isNotBlank() } ?: entity.coverUrl,
                        sourceBadge = entity.sourceName,
                        langBadge = langBadge,
                        categoryBadge = entity.category.labelRu,
                        downloadedCount = downloadsByManga[entity.uniqueKey] ?: 0,
                        selectionMode = selectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (selectionMode) {
                                toggleSelection(entity.uniqueKey)
                            } else {
                                repository.cacheManga(entity.toMangaItem())
                                onOpenManga(entity.uniqueKey)
                            }
                        },
                        onLongClick = {
                            toggleSelection(entity.uniqueKey)
                        }
                    )
                }
            }
        }

        // Batch action bar shown during long-press multi-selection
        if (selectionMode) {
            val removeRed = Color(0xFFFF4D67)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { showBatchCategorySheet = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("В категорию", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val toRemove = selectedKeys.toList()
                                selectedKeys = emptySet()
                                scope.launch {
                                    repository.removeFromLibraryBatch(toRemove)
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = removeRed),
                            border = BorderStroke(1.dp, removeRed.copy(alpha = 0.85f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Убрать (${selectedKeys.size})", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    if (showBatchCategorySheet && selectedKeys.isNotEmpty()) {
        val targets = selectedKeys.toList()
        CategoryPickerSheet(
            currentCategory = null,
            onSelectCategory = { newCat ->
                selectedKeys = emptySet()
                scope.launch { repository.updateCategoriesBatch(targets, newCat) }
            },
            onRemove = null,
            onDismiss = { showBatchCategorySheet = false }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { if (!isImporting) showImportDialog = false },
            title = { Text("Импорт с MangaLib") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Переносит ваши списки с MangaLib в библиотеку KomaDrift. Тайтлы из «Любимые» автоматически добавляются в «Прочитано».",
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (mangaLibLoggedIn) {
                        Surface(
                            color = MintSuccess.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Аккаунт MangaLib подключён — можно оставить поле пустым для авто-импорта.",
                                fontSize = 12.sp,
                                color = MintSuccess,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = importUserInput,
                        onValueChange = { importUserInput = it },
                        enabled = !isImporting,
                        singleLine = true,
                        label = { Text(if (mangaLibLoggedIn) "ID или ссылка (необязательно)" else "ID или ссылка профиля MangaLib") },
                        placeholder = { Text("Например: 123456 или mangalib.me/ru/user/123456", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (isImporting) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = importProgress.ifBlank { "Загрузка закладок..." },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (!importError.isNullOrBlank()) {
                        Text(
                            text = importError!!,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }

                    importResult?.let { res ->
                        Surface(
                            color = MintSuccess.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Импортировано: ${res.totalImported}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = MintSuccess
                                )
                                Text(
                                    text = "Читаю: ${res.readingCount} • В планах: ${res.plannedCount}\nПрочитано: ${res.completedCount}" +
                                        (if (res.favoritesAsCompleted > 0) " (в т.ч. Любимые: ${res.favoritesAsCompleted})" else "") +
                                        " • Брошено: ${res.droppedCount}",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isImporting && (mangaLibLoggedIn || importUserInput.isNotBlank()),
                    onClick = {
                        scope.launch {
                            isImporting = true
                            importError = null
                            importResult = null
                            val res = repository.importFromMangaLib(
                                userIdOrUrl = importUserInput,
                                onProgress = { msg -> importProgress = msg }
                            )
                            isImporting = false
                            if (res.isSuccess) {
                                importResult = res.getOrNull()
                            } else {
                                importError = res.exceptionOrNull()?.message ?: "Ошибка импорта"
                            }
                        }
                    }
                ) {
                    Text(if (isImporting) "Импорт..." else "Импортировать")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isImporting,
                    onClick = { showImportDialog = false }
                ) {
                    Text("Закрыть")
                }
            }
        )
    }
}
