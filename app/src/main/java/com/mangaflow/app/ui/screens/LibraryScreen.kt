package com.mangaflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.local.LibraryMangaEntity
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.MangaLibImportResult
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CategoryPickerSheet
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactSearchBar
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.MangaCoverImage
import com.mangaflow.app.ui.components.MangaGridCard
import com.mangaflow.app.ui.components.NewChaptersRedBadge
import com.mangaflow.app.ui.theme.AmberWarn
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

private enum class LibrarySortOption(val key: String, val label: String) {
    TITLE_AZ("title_az", "По названию (A-Z)"),
    TITLE_RU("title_ru", "По названию (А-Я)"),
    ADDED_DATE("added_date", "По дате добавления"),
    READ_DATE("read_date", "Дате чтения");

    companion object {
        fun fromKey(key: String?): LibrarySortOption =
            entries.firstOrNull { it.key == key } ?: READ_DATE
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    repository: MangaRepository,
    onOpenManga: (String) -> Unit
) {
    val rawLibraryItems by repository.observeLibrary().collectAsState(initial = emptyList())
    val allDownloads by repository.observeAllDownloads().collectAsState(initial = emptyList())
    val offlineOnlyMode by repository.preferences.offlineOnlyMode.collectAsState()
    val authStates by repository.preferences.authStates.collectAsState()
    val viewMode by repository.preferences.libraryViewMode.collectAsState()
    val sortKey by repository.preferences.librarySortBy.collectAsState()
    val sortDesc by repository.preferences.librarySortDesc.collectAsState()
    val scope = rememberCoroutineScope()
    val safeInsets = LocalSystemBarSafeInsets.current

    val sortOption = remember(sortKey) { LibrarySortOption.fromKey(sortKey) }

    // Deduplicate any legacy entries with the same normalized original/main title into a single card!
    val libraryItems = remember(rawLibraryItems) {
        val seenKeys = HashSet<String>()
        val result = mutableListOf<LibraryMangaEntity>()
        for (entity in rawLibraryItems) {
            val origKey = MangaRepository.normalizeTitleKey(entity.altTitle)
            val mainKey = MangaRepository.normalizeTitleKey(entity.title)
            val dedupKey = when {
                origKey.length >= 3 -> origKey
                mainKey.length >= 3 -> mainKey
                else -> entity.uniqueKey
            }
            if (seenKeys.add(dedupKey)) {
                result.add(entity)
            }
        }
        result
    }

    var selectedCategory by remember { mutableStateOf<LibraryCategory?>(null) }
    var selectedType by remember { mutableStateOf<ContentType?>(null) }
    var selectedGenreFilter by remember { mutableStateOf<String?>(null) }
    var onlyDownloaded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showGenrePickerInSettings by remember { mutableStateOf(false) }
    var singleActionTarget by remember { mutableStateOf<LibraryMangaEntity?>(null) }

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
    val accentOrange = AmberWarn

    val downloadsByManga = remember(allDownloads) {
        allDownloads.groupBy { it.mangaKey }.mapValues { it.value.size }
    }

    val availableLibraryGenres = remember(libraryItems) {
        libraryItems
            .flatMap { it.genresCsv.split(",") }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(24)
    }

    val baseFiltered = remember(libraryItems, selectedType, selectedGenreFilter, onlyDownloaded, downloadsByManga) {
        libraryItems.filter { item ->
            (selectedType == null || item.contentType == selectedType) &&
                (!onlyDownloaded || (downloadsByManga[item.uniqueKey] ?: 0) > 0) &&
                (selectedGenreFilter == null || item.genresCsv.contains(selectedGenreFilter!!, ignoreCase = true))
        }
    }

    val countsByCategory = remember(baseFiltered) {
        LibraryCategory.entries.associateWith { cat ->
            baseFiltered.count { it.category == cat }
        }
    }

    val filtered = remember(baseFiltered, selectedCategory, searchQuery, sortOption, sortDesc) {
        baseFiltered
            .filter { item ->
                (selectedCategory == null || item.category == selectedCategory) &&
                    (searchQuery.isBlank() ||
                        item.title.contains(searchQuery, ignoreCase = true) ||
                        item.altTitle.contains(searchQuery, ignoreCase = true))
            }
            .let { list ->
                val sorted = when (sortOption) {
                    LibrarySortOption.TITLE_AZ -> list.sortedBy {
                        it.altTitle.ifBlank { it.title }.lowercase()
                    }
                    LibrarySortOption.TITLE_RU -> list.sortedBy { it.title.lowercase() }
                    LibrarySortOption.ADDED_DATE -> list.sortedByDescending { it.addedAt }
                    LibrarySortOption.READ_DATE -> list.sortedByDescending { maxOf(it.lastReadAt, it.addedAt) }
                }
                val ordered = if (sortDesc) sorted else sorted.reversed()
                // Always pin titles with newly released chapters at the very top of the Library list
                ordered.sortedByDescending { if (it.newChaptersCount > 0) 1 else 0 }
            }
    }

    val currentTabName = selectedCategory?.labelRu ?: "Все"

    fun toggleSelection(key: String) {
        selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // TOP BAR: either Selection mode OR Screenshot #2 Search + Settings + Import (no pencil!)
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
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(safeInsets.top))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CompactSearchBar(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "Поиск в «$currentTabName»",
                            onSearch = {},
                            onClear = { searchQuery = "" },
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                showGenrePickerInSettings = false
                                showSettingsSheet = true
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Настройки библиотеки",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        if (!offlineOnlyMode) {
                            IconButton(
                                onClick = {
                                    importError = null
                                    importResult = null
                                    importProgress = ""
                                    showImportDialog = true
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = "Импорт с MangaLib",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sleek horizontal underline tab bar matching Screenshot #2: Все N | Читаю N | В планах N | Брошено N | Прочитано N
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    LibraryUnderlineTab(
                        label = "Все",
                        count = baseFiltered.size,
                        selected = selectedCategory == null,
                        indicatorColor = accentOrange,
                        onClick = { selectedCategory = null }
                    )
                    listOf(
                        LibraryCategory.READING,
                        LibraryCategory.PLANNED,
                        LibraryCategory.DROPPED,
                        LibraryCategory.COMPLETED
                    ).forEach { cat ->
                        LibraryUnderlineTab(
                            label = cat.labelRu,
                            count = countsByCategory[cat] ?: 0,
                            selected = selectedCategory == cat,
                            indicatorColor = accentOrange,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
            }
        }

        // Content area (Empty state / List view matching Screenshot #2 / Grid view)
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
                        text = "Добавляйте тайтлы из каталога или импортируйте закладки с MangaLib. Долгое нажатие включает выбор.",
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
        } else if (viewMode == "grid") {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 100.dp),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 8.dp,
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
                        newChaptersCount = entity.newChaptersCount,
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
                        onLongClick = { toggleSelection(entity.uniqueKey) }
                    )
                }
            }
        } else {
            // Default LIST layout matching Screenshot #2!
            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = if (selectionMode) 12.dp else 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                items(filtered, key = { it.uniqueKey }) { entity ->
                    val isSelected = entity.uniqueKey in selectedKeys
                    val dlCount = downloadsByManga[entity.uniqueKey] ?: 0
                    LibraryListRow(
                        entity = entity,
                        downloadedCount = dlCount,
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
                        onLongClick = { toggleSelection(entity.uniqueKey) },
                        onMoreClick = { singleActionTarget = entity }
                    )
                }
            }
        }

        // Batch action bar during long-press multi-selection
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

    // LIBRARY SETTINGS SHEET (exact Screenshot #3 layout!)
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = safeInsets.bottom + 18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Настройки",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    )
                    IconButton(
                        onClick = { showSettingsSheet = false },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Закрыть", modifier = Modifier.size(20.dp))
                    }
                }

                // Section: Вид
                SettingsSectionHeader("Вид")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ViewModeOptionRow(
                        label = "Список",
                        selected = viewMode != "grid",
                        icon = { Icon(Icons.AutoMirrored.Rounded.ViewList, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = { repository.preferences.setLibraryViewMode("list") }
                    )
                    ViewModeOptionRow(
                        label = "Плитка",
                        selected = viewMode == "grid",
                        icon = { Icon(Icons.Rounded.GridView, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = { repository.preferences.setLibraryViewMode("grid") }
                    )
                }

                // Section: Фильтр
                SettingsSectionHeader("Фильтр")
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingsKeyValueRow(
                        label = "Тип тайтла",
                        value = when (selectedType) {
                            null -> "Все типы"
                            ContentType.MANGA -> "Манга"
                            ContentType.RANOBE -> "Ранобэ"
                        },
                        onClick = {
                            selectedType = when (selectedType) {
                                null -> ContentType.MANGA
                                ContentType.MANGA -> ContentType.RANOBE
                                ContentType.RANOBE -> null
                            }
                        }
                    )
                    SettingsKeyValueRow(
                        label = "Жанры",
                        value = selectedGenreFilter ?: "Любые",
                        onClick = { showGenrePickerInSettings = !showGenrePickerInSettings }
                    )
                    if (showGenrePickerInSettings && availableLibraryGenres.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CompactChip(
                                label = "Любые",
                                selected = selectedGenreFilter == null,
                                onClick = { selectedGenreFilter = null }
                            )
                            availableLibraryGenres.forEach { g ->
                                CompactChip(
                                    label = g,
                                    selected = selectedGenreFilter == g,
                                    onClick = { selectedGenreFilter = if (selectedGenreFilter == g) null else g }
                                )
                            }
                        }
                    }
                    SettingsKeyValueRow(
                        label = "Только оффлайн",
                        value = if (onlyDownloaded) "Да" else "Нет",
                        onClick = { onlyDownloaded = !onlyDownloaded }
                    )
                    if (!offlineOnlyMode) {
                        SettingsKeyValueRow(
                            label = "Импорт с MangaLib",
                            value = if (mangaLibLoggedIn) "Подключён" else "Открыть",
                            onClick = {
                                showSettingsSheet = false
                                importError = null
                                importResult = null
                                importProgress = ""
                                showImportDialog = true
                            }
                        )
                    }
                }

                // Section: Сортировка
                SettingsSectionHeader("Сортировка")
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    LibrarySortOption.entries.forEach { opt ->
                        SettingsRadioRow(
                            label = opt.label,
                            selected = sortOption == opt,
                            accentColor = accentOrange,
                            onClick = { repository.preferences.setLibrarySortBy(opt.key) }
                        )
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                    SettingsRadioRow(
                        label = "Сначала новые",
                        selected = sortDesc,
                        accentColor = accentOrange,
                        onClick = { repository.preferences.setLibrarySortDesc(true) }
                    )
                    SettingsRadioRow(
                        label = "Сначала старые",
                        selected = !sortDesc,
                        accentColor = accentOrange,
                        onClick = { repository.preferences.setLibrarySortDesc(false) }
                    )
                }
            }
        }
    }

    // Single-item quick category/remove menu (from "..." button on list row)
    singleActionTarget?.let { target ->
        CategoryPickerSheet(
            currentCategory = target.category,
            onSelectCategory = { newCat ->
                scope.launch { repository.updateCategory(target.uniqueKey, newCat) }
            },
            onRemove = {
                scope.launch {
                    repository.removeFromLibrarySynced(target.uniqueKey, target.title, target.altTitle)
                }
            },
            onDismiss = { singleActionTarget = null }
        )
    }

    // Batch category picker sheet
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

    // MangaLib bookmarks import dialog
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

@Composable
private fun LibraryUnderlineTab(
    label: String,
    count: Int,
    selected: Boolean,
    indicatorColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(top = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(bottom = 8.dp)
        ) {
            Text(
                text = label,
                fontSize = 13.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "$count",
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
            )
        }
        Box(
            modifier = Modifier
                .width(if (selected) 34.dp else 0.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                .background(if (selected) indicatorColor else Color.Transparent)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryListRow(
    entity: LibraryMangaEntity,
    downloadedCount: Int,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                else Color.Transparent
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
            Box(
                modifier = Modifier
                    .width(62.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(8.dp))
            ) {
                MangaCoverImage(
                    coverPathOrUrl = entity.localCoverPath?.takeIf { it.isNotBlank() } ?: entity.coverUrl,
                    contentDescription = entity.title,
                    modifier = Modifier.fillMaxSize()
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                    )
                }
                if (selectionMode) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else Color.Black.copy(alpha = 0.55f)
                            )
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Выбрано",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Surface(
                                color = Color.Transparent,
                                shape = CircleShape,
                                border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.85f)),
                                modifier = Modifier.size(13.dp)
                            ) {}
                        }
                    }
                } else if (entity.newChaptersCount > 0) {
                    NewChaptersRedBadge(
                        count = entity.newChaptersCount,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 84.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = entity.title,
                        fontSize = 14.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val middleInfo = buildString {
                        append(entity.sourceName)
                        if (entity.status.isNotBlank()) {
                            append(" • ")
                            append(entity.status)
                        }
                    }
                    Text(
                        text = middleInfo,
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val progressLine = if (!entity.lastReadChapterTitle.isNullOrBlank()) {
                            "Продолжить • ${entity.lastReadChapterTitle}"
                        } else {
                            "Начать • ${entity.category.labelRu}"
                        }
                        Text(
                            text = progressLine,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (entity.newChaptersCount > 0) {
                            Surface(
                                color = Color(0xFFE53935).copy(alpha = 0.18f),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "+${entity.newChaptersCount} нов.",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFF5252),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        if (downloadedCount > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(MintSuccess.copy(alpha = 0.18f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadDone,
                                    contentDescription = null,
                                    tint = MintSuccess,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    text = "$downloadedCount",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MintSuccess
                                )
                            }
                        }
                    }

                    if (!selectionMode) {
                        IconButton(
                            onClick = onMoreClick,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = "Действия",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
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

@Composable
private fun SettingsSectionHeader(title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
    ) {
        Text(
            text = title,
            fontSize = 12.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ViewModeOptionRow(
    label: String,
    selected: Boolean,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f) else Color.Transparent,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            icon()
            Text(
                text = label,
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SettingsKeyValueRow(
    label: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 14.5.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(text = value, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsRadioRow(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            fontSize = 14.5.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
