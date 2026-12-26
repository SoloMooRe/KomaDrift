package com.mangaflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.mangaflow.app.data.model.CatalogFilter
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.FilterTriState
import com.mangaflow.app.data.model.MangaGenreFilter
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.MangaTypeFilter
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactSearchBar
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.MangaGridCard
import com.mangaflow.app.ui.components.SourcesPickerSheet
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CatalogScreen(
    repository: MangaRepository,
    contentType: ContentType = ContentType.MANGA,
    onOpenManga: (String) -> Unit
) {
    val enabledSources by repository.preferences.enabledSources.collectAsState()
    val selectedLanguage by if (contentType == ContentType.MANGA) {
        repository.preferences.selectedLanguage.collectAsState()
    } else {
        repository.preferences.ranobeLanguage.collectAsState()
    }
    val offlineOnly by repository.preferences.offlineOnlyMode.collectAsState()
    val libraryIndex by repository.libraryLookupIndex.collectAsState()
    val typeSources = remember(contentType) { repository.sourceRegistry.getInfoByType(contentType) }
    val enabledCountForType = remember(enabledSources, typeSources) {
        typeSources.count { it.id in enabledSources }
    }
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()

    val initialCache = remember(contentType) {
        repository.getValidCatalogCache(contentType, selectedLanguage, enabledSources)
    }

    var query by remember(contentType) { mutableStateOf(initialCache?.query.orEmpty()) }
    var submittedQuery by remember(contentType) { mutableStateOf(initialCache?.query.orEmpty()) }
    var catalogFilter by remember(contentType) { mutableStateOf(initialCache?.filter ?: CatalogFilter()) }
    var items by remember(contentType) { mutableStateOf(initialCache?.items.orEmpty()) }
    var sourceErrors by remember(contentType) { mutableStateOf(initialCache?.sourceErrors.orEmpty()) }
    var isLoading by remember(contentType) { mutableStateOf(false) }
    var isLoadingMore by remember(contentType) { mutableStateOf(false) }
    var hasMorePages by remember(contentType) { mutableStateOf(true) }
    var currentPage by remember(contentType) { mutableIntStateOf(initialCache?.page ?: 1) }
    var showSourcesSheet by remember(contentType) { mutableStateOf(false) }
    var showFilterSheet by remember(contentType) { mutableStateOf(false) }
    var activeLoadJob by remember(contentType) { mutableStateOf<Job?>(null) }

    fun load(page: Int, append: Boolean) {
        if (offlineOnly) {
            activeLoadJob?.cancel()
            items = emptyList()
            sourceErrors = emptyMap()
            isLoading = false
            isLoadingMore = false
            return
        }
        if (append && (isLoadingMore || isLoading)) return
        if (!append) {
            activeLoadJob?.cancel()
        }
        activeLoadJob = scope.launch {
            if (append) {
                isLoadingMore = true
            } else {
                isLoading = true
                isLoadingMore = false
                hasMorePages = true
            }
            try {
                val result = repository.loadCatalog(
                    query = submittedQuery,
                    language = selectedLanguage,
                    enabledSourceIds = enabledSources,
                    contentType = contentType,
                    page = page,
                    filter = catalogFilter
                )
                if (append) {
                    val combined = (items + result.items).distinctBy { it.uniqueKey }
                    val merged = if (enabledCountForType > 1) {
                        repository.groupItemsAcrossSites(combined)
                    } else {
                        combined
                    }
                    val addedNew = merged.size > items.size
                    items = merged
                    sourceErrors = result.sourceErrors
                    if (addedNew) {
                        currentPage = page
                        hasMorePages = true
                    } else if (result.sourceErrors.isEmpty()) {
                        hasMorePages = false
                    }
                } else {
                    items = result.items.distinctBy { it.uniqueKey }
                    sourceErrors = result.sourceErrors
                    currentPage = page
                    hasMorePages = items.isNotEmpty()
                }
                repository.saveCatalogCache(
                    contentType = contentType,
                    query = submittedQuery,
                    language = selectedLanguage,
                    enabledSources = enabledSources,
                    filter = catalogFilter,
                    items = items,
                    sourceErrors = sourceErrors,
                    page = currentPage
                )
            } finally {
                isLoading = false
                isLoadingMore = false
            }
        }
    }

    LaunchedEffect(enabledSources, selectedLanguage, submittedQuery, catalogFilter, offlineOnly, contentType) {
        if (offlineOnly) {
            activeLoadJob?.cancel()
            items = emptyList()
            sourceErrors = emptyMap()
            isLoading = false
            isLoadingMore = false
            return@LaunchedEffect
        }
        val cached = repository.getValidCatalogCache(contentType, selectedLanguage, enabledSources, catalogFilter)
        if (cached != null && cached.query == submittedQuery && cached.items.isNotEmpty()) {
            if (items !== cached.items) items = cached.items
            if (sourceErrors != cached.sourceErrors) sourceErrors = cached.sourceErrors
            if (currentPage != cached.page) currentPage = cached.page
            hasMorePages = true
            isLoading = false
            isLoadingMore = false
        } else {
            load(page = 1, append = false)
        }
    }

    val titleText = if (contentType == ContentType.MANGA) "Каталог манги" else "Каталог ранобэ"
    val searchPlaceholder = if (contentType == ContentType.MANGA) {
        "Поиск манги"
    } else {
        "Поиск ранобэ"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Ultra-compact top bar (44dp)
        CompactTopBar(
            title = titleText,
            actions = {
                CompactChip(
                    label = "Сайты ($enabledCountForType)",
                    selected = false,
                    onClick = { showSourcesSheet = true },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                )
                IconButton(
                    onClick = {
                        repository.clearCatalogCache(contentType)
                        load(page = 1, append = false)
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        )

        // Compact single-line search bar + Filter/Settings button on the right
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            CompactSearchBar(
                value = query,
                onValueChange = { query = it },
                placeholder = searchPlaceholder,
                onSearch = {
                    val trimmed = query.trim()
                    if (trimmed == submittedQuery) {
                        repository.clearCatalogCache(contentType)
                        load(page = 1, append = false)
                    } else {
                        submittedQuery = trimmed
                    }
                },
                onClear = {
                    query = ""
                    submittedQuery = ""
                    repository.clearCatalogCache(contentType)
                },
                modifier = Modifier.weight(1f)
            )

            val filterActive = !catalogFilter.isEmpty
            Surface(
                color = if (filterActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (filterActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                ),
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showFilterSheet = true }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = if (filterActive) 9.dp else 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Фильтры каталога",
                        tint = if (filterActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    if (filterActive) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${catalogFilter.activeCount}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Tiny single-line status strip if any source timed out
        if (sourceErrors.isNotEmpty() && !offlineOnly) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "Не ответили: ${sourceErrors.keys.joinToString(", ")}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        when {
            offlineOnly -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(46.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Оффлайн-режим активен", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Читайте скачанные главы во вкладке «Загрузки» или отключите оффлайн-режим.",
                            textAlign = TextAlign.Center,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { repository.preferences.setOfflineOnlyMode(false) }) {
                            Text("Выйти из оффлайн-режима")
                        }
                    }
                }
            }

            enabledCountForType == 0 -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Не выбраны сайты", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Отметьте галочками нужные сайты для прогрузки.",
                            textAlign = TextAlign.Center,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { showSourcesSheet = true }) {
                            Text("Выбрать сайты")
                        }
                    }
                }
            }

            isLoading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Загрузка тайтлов...",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Ничего не найдено", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Попробуйте другой запрос, смените язык или выберите другие сайты.",
                            textAlign = TextAlign.Center,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = { load(page = 1, append = false) }) {
                            Text("Повторить")
                        }
                    }
                }
            }

            else -> {
                // Dense 3-column adaptive grid with O(1) library index & item recycling for locked 120Hz scrolling
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 100.dp),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = items,
                        key = { it.uniqueKey },
                        contentType = { "manga_card" }
                    ) { item ->
                        val sourceLabel = if (item.alternateSources.size > 1) {
                            "${item.sourceName} +${item.alternateSources.size - 1}"
                        } else {
                            item.sourceName
                        }
                        val syncedLib = libraryIndex.find(
                            uniqueKey = item.uniqueKey,
                            title = item.title,
                            altTitle = item.altTitle,
                            alternateSources = item.alternateSources
                        )
                        MangaGridCard(
                            title = item.title,
                            coverUrl = item.coverUrl,
                            sourceBadge = sourceLabel,
                            langBadge = item.language.badge,
                            rating = item.rating,
                            categoryBadge = syncedLib?.category?.labelRu,
                            newChaptersCount = syncedLib?.newChaptersCount ?: 0,
                            onClick = {
                                repository.cacheManga(item)
                                // Refresh 10-minute TTL right when user opens a title from search/catalog
                                repository.saveCatalogCache(
                                    contentType = contentType,
                                    query = submittedQuery,
                                    language = selectedLanguage,
                                    enabledSources = enabledSources,
                                    filter = catalogFilter,
                                    items = items,
                                    sourceErrors = sourceErrors,
                                    page = currentPage
                                )
                                onOpenManga(item.uniqueKey)
                            }
                        )
                    }
                    item(key = "load_more_footer", span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isLoadingMore -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                                        Text(
                                            text = "Загрузка стр. ${currentPage + 1}...",
                                            fontSize = 12.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                hasMorePages -> {
                                    OutlinedButton(
                                        onClick = { load(page = currentPage + 1, append = true) },
                                        modifier = Modifier.height(40.dp)
                                    ) {
                                        Text("Загрузить ещё", fontSize = 13.sp)
                                    }
                                }
                                else -> {
                                    Text(
                                        text = "Все доступные тайтлы загружены",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSourcesSheet) {
        SourcesPickerSheet(
            title = if (contentType == ContentType.MANGA) "Сайты манги" else "Сайты ранобэ",
            sources = typeSources,
            enabledSources = enabledSources,
            onToggle = { id, checked -> repository.preferences.setSourceEnabled(id, checked) },
            onDismiss = { showSourcesSheet = false }
        )
    }

    if (showFilterSheet) {
        var draftFilter by remember(showFilterSheet) { mutableStateOf(catalogFilter) }
        val safeBottom = LocalSystemBarSafeInsets.current.bottom

        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = safeBottom + 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Настройки и фильтры", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "1 клик — искать (зелёный), 2 — убрать (красный), 3 — сброс",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!draftFilter.isEmpty) {
                        TextButton(onClick = { draftFilter = CatalogFilter() }) {
                            Text("Сбросить", fontSize = 12.5.sp)
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 390.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (contentType == ContentType.MANGA) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Тип", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MangaTypeFilter.entries.forEach { type ->
                                    TriStateFilterChip(
                                        label = type.labelRu,
                                        state = draftFilter.typeState(type),
                                        onClick = { draftFilter = draftFilter.cycleType(type) }
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Жанры", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MangaGenreFilter.entries.forEach { genre ->
                                TriStateFilterChip(
                                    label = genre.labelRu,
                                    state = draftFilter.genreState(genre),
                                    onClick = { draftFilter = draftFilter.cycleGenre(genre) }
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Язык сайтов", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MangaLanguage.entries.forEach { lang ->
                                CompactChip(
                                    label = lang.labelRu,
                                    selected = selectedLanguage == lang,
                                    onClick = {
                                        if (contentType == ContentType.MANGA) {
                                            repository.preferences.setLanguage(lang)
                                        } else {
                                            repository.preferences.setRanobeLanguage(lang)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            draftFilter = CatalogFilter()
                            catalogFilter = CatalogFilter()
                            repository.clearCatalogCache(contentType)
                            showFilterSheet = false
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Сбросить", fontSize = 13.sp)
                    }
                    Button(
                        onClick = {
                            val changed = draftFilter != catalogFilter
                            catalogFilter = draftFilter
                            showFilterSheet = false
                            if (!changed) {
                                repository.clearCatalogCache(contentType)
                                load(page = 1, append = false)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Применить", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TriStateFilterChip(
    label: String,
    state: FilterTriState,
    onClick: () -> Unit
) {
    val includeGreen = Color(0xFF2ECC71)
    val excludeRed = Color(0xFFFF4D67)
    val bg = when (state) {
        FilterTriState.NONE -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        FilterTriState.INCLUDE -> includeGreen.copy(alpha = 0.22f)
        FilterTriState.EXCLUDE -> excludeRed.copy(alpha = 0.22f)
    }
    val fg = when (state) {
        FilterTriState.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
        FilterTriState.INCLUDE -> includeGreen
        FilterTriState.EXCLUDE -> excludeRed
    }
    val border = when (state) {
        FilterTriState.NONE -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        FilterTriState.INCLUDE -> includeGreen.copy(alpha = 0.85f)
        FilterTriState.EXCLUDE -> excludeRed.copy(alpha = 0.85f)
    }
    val prefix = when (state) {
        FilterTriState.NONE -> ""
        FilterTriState.INCLUDE -> "+ "
        FilterTriState.EXCLUDE -> "− "
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .height(29.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 9.dp)
        ) {
            Text(
                text = "$prefix$label",
                fontSize = 11.5.sp,
                fontWeight = if (state == FilterTriState.NONE) FontWeight.Medium else FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
