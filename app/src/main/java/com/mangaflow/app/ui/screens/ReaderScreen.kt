package com.mangaflow.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.mangaflow.app.data.model.ChapterContent
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.NovelTheme
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.ReaderMode
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    mangaKey: String,
    initialChapterId: String,
    repository: MangaRepository,
    onBack: () -> Unit
) {
    // All reader settings come straight from AppPreferences — persisted across chapters & titles!
    val readerMode by repository.preferences.readerMode.collectAsState()
    val readerDarkTheme by repository.preferences.readerDarkTheme.collectAsState()
    val readerBrightness by repository.preferences.readerBrightness.collectAsState()
    val imageServersMap by repository.preferences.imageServers.collectAsState()
    val novelFontSize by repository.preferences.novelFontSize.collectAsState()
    val novelTheme by repository.preferences.novelTheme.collectAsState()
    val appDarkTheme by repository.preferences.darkTheme.collectAsState()
    val libraryEntity by repository.observeLibraryManga(mangaKey).collectAsState(initial = null)
    val progressList by repository.observeProgressForManga(mangaKey).collectAsState(initial = emptyList())

    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val activity = LocalContext.current.findActivity()
    val safeInsets = LocalSystemBarSafeInsets.current

    var rawChapters by remember { mutableStateOf(repository.getCachedChapters(mangaKey)) }
    var currentChapterId by remember { mutableStateOf(initialChapterId) }
    var currentChapter by remember { mutableStateOf<ChapterItem?>(null) }
    var availableServers by remember { mutableStateOf<List<ImageServerOption>>(emptyList()) }
    var content by remember { mutableStateOf<ChapterContent?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Both top bar, bottom bar, and system bars hide smoothly on scroll and toggle on tap!
    var showReaderUi by remember { mutableStateOf(true) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var currentPageIndex by remember { mutableIntStateOf(0) }

    val mangaTitle = libraryEntity?.title
        ?: repository.getCachedManga(mangaKey)?.title
        ?: "Читалка"

    val readChapterIds = remember(progressList) {
        progressList.filter { it.isRead }.map { it.chapterId }.toSet()
    }

    val currentSourceId = currentChapter?.sourceId.orEmpty()
    val selectedServerId = imageServersMap[currentSourceId]

    // Apply reader-only brightness (default 100%, restored to system on exit), status bar theme, AND true full-screen system bar hide/show!
    DisposableEffect(readerBrightness, readerDarkTheme, showReaderUi, activity, view) {
        val window = activity?.window
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = readerBrightness.coerceIn(0.05f, 1.0f)
            window.attributes = lp

            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showReaderUi) {
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.isAppearanceLightStatusBars = !readerDarkTheme
                controller.isAppearanceLightNavigationBars = !readerDarkTheme
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {}
    }

    DisposableEffect(Unit) {
        onDispose {
            val window = activity?.window
            if (window != null) {
                val lp = window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp

                val controller = WindowCompat.getInsetsController(window, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.isAppearanceLightStatusBars = !appDarkTheme
                controller.isAppearanceLightNavigationBars = !appDarkTheme
            }
        }
    }

    LaunchedEffect(currentSourceId) {
        availableServers = if (currentSourceId.isNotBlank()) {
            repository.getAvailableImageServers(currentSourceId)
        } else {
            emptyList()
        }
    }

    LaunchedEffect(mangaKey, currentChapterId, selectedServerId) {
        val isServerSwitchReload = currentChapter?.id == currentChapterId && content != null
        val pageBeforeReload = currentPageIndex
        isLoading = true
        errorMsg = null
        try {
            if (rawChapters.isEmpty()) {
                val lang = repository.preferences.selectedLanguage.value
                val d = repository.getMangaDetails(mangaKey, lang)
                rawChapters = d.chapters
            }
            val target = rawChapters.firstOrNull { it.id == currentChapterId }
                ?: throw IllegalStateException("Глава не найдена")
            currentChapter = target

            // Auto-add to "Читаю" and save last opened chapter
            repository.markChapterOpened(mangaKey, target)

            val loaded = repository.getChapterContent(target)
            content = loaded
            val totalItems = when (loaded) {
                is ChapterContent.Pages -> loaded.pages.size
                is ChapterContent.NovelText -> loaded.paragraphs.size
            }
            val restoredPage = if (isServerSwitchReload) pageBeforeReload else repository.getSavedPage(target.uniqueKey)
            currentPageIndex = restoredPage.coerceIn(0, (totalItems - 1).coerceAtLeast(0))
        } catch (e: Exception) {
            errorMsg = e.message ?: "Ошибка загрузки главы"
            content = null
        } finally {
            isLoading = false
        }
    }

    // Sort chapters ascending (from Chapter 1) and keep same translator when navigating chapters
    val sortedChapters = remember(rawChapters, currentChapter) {
        val curScan = currentChapter?.scanlator.orEmpty()
        val scoped = if (curScan.isNotBlank()) {
            val same = rawChapters.filter { it.scanlator == curScan }
            if (same.size > 1) same else rawChapters
        } else {
            rawChapters
        }
        scoped.sortedWith(
            compareBy<ChapterItem>(
                { it.volume.toDoubleOrNull() ?: Double.MAX_VALUE },
                { it.number.toDoubleOrNull() ?: Double.MAX_VALUE }
            )
        )
    }

    val currentIdxInList = sortedChapters.indexOfFirst { it.id == currentChapterId }
    val prevChapter: ChapterItem? = if (currentIdxInList > 0) sortedChapters[currentIdxInList - 1] else null
    val nextChapter: ChapterItem? =
        if (currentIdxInList in 0 until sortedChapters.lastIndex) sortedChapters[currentIdxInList + 1] else null

    fun switchToChapter(target: ChapterItem, markCurrentFinished: Boolean) {
        scope.launch {
            val cur = currentChapter
            val total = when (val c = content) {
                is ChapterContent.Pages -> c.pages.size
                is ChapterContent.NovelText -> c.paragraphs.size
                null -> 0
            }
            if (markCurrentFinished && cur != null && total > 0) {
                repository.saveReadingProgress(mangaKey, cur, total - 1, total)
            }
            currentChapterId = target.id
        }
    }

    val isNovel = content is ChapterContent.NovelText
    val isOfflineChapter = when (val c = content) {
        is ChapterContent.Pages -> c.isOffline
        is ChapterContent.NovelText -> c.isOffline
        null -> false
    }
    val totalCount = when (val c = content) {
        is ChapterContent.Pages -> c.pages.size
        is ChapterContent.NovelText -> c.paragraphs.size
        null -> 0
    }

    val readerBgColor = when {
        isNovel && novelTheme == NovelTheme.SEPIA -> Color(0xFFF3E8D2)
        readerDarkTheme -> Color(0xFF0E1015)
        else -> Color(0xFFF7F8FC)
    }
    val barBgColor = if (readerDarkTheme) Color(0xF0141720) else Color(0xF2FFFFFF)
    val barContentColor = if (readerDarkTheme) Color(0xFFF2F4FA) else Color(0xFF141720)
    val barSubtleColor = if (readerDarkTheme) Color(0xFFA2AABF) else Color(0xFF5A6275)
    val novelTextColor = when {
        novelTheme == NovelTheme.SEPIA -> Color(0xFF3A2D1D)
        readerDarkTheme -> Color(0xFFE6E8EE)
        else -> Color(0xFF181B22)
    }

    val listState = rememberLazyListState()
    val pagesList = (content as? ChapterContent.Pages)?.pages.orEmpty()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pagesList.size.coerceAtLeast(1) })
    val isVerticalMode = isNovel || readerMode == ReaderMode.WEBTOON || readerMode == ReaderMode.BOTTOM_TO_TOP

    // Auto-close top bar, bottom bar, AND status bar immediately when user starts scrolling/swiping!
    LaunchedEffect(listState.isScrollInProgress, pagerState.isScrollInProgress) {
        if ((listState.isScrollInProgress || pagerState.isScrollInProgress) && showReaderUi) {
            showReaderUi = false
        }
    }

    LaunchedEffect(content, readerMode) {
        if (totalCount > 0) {
            val safe = currentPageIndex.coerceIn(0, totalCount - 1)
            if (isVerticalMode) {
                listState.scrollToItem(safe)
            } else {
                pagerState.scrollToPage(safe)
            }
        }
    }

    LaunchedEffect(listState, content, currentChapter, readerMode) {
        if (isVerticalMode && totalCount > 0 && currentChapter != null) {
            snapshotFlow { listState.firstVisibleItemIndex }.collect { idx ->
                val clamped = idx.coerceIn(0, totalCount - 1)
                currentPageIndex = clamped
                repository.saveReadingProgress(mangaKey, currentChapter!!, clamped, totalCount)
            }
        }
    }

    LaunchedEffect(pagerState, content, currentChapter, readerMode) {
        if (!isVerticalMode && pagesList.isNotEmpty() && currentChapter != null) {
            snapshotFlow { pagerState.currentPage }.collect { idx ->
                currentPageIndex = idx
                repository.saveReadingProgress(mangaKey, currentChapter!!, idx, pagesList.size)
            }
        }
    }

    // FULL-SCREEN BOX: manga fills 100% of screen including status bar & cutout area!
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(readerBgColor)
    ) {
        when {
            isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("Загрузка главы...", color = barSubtleColor, fontSize = 13.sp)
                    }
                }
            }

            errorMsg != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorMsg!!, color = barContentColor, fontSize = 14.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onBack) { Text("Назад") }
                    }
                }
            }

            content is ChapterContent.NovelText -> {
                val novel = content as ChapterContent.NovelText
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        top = safeInsets.top + 24.dp,
                        bottom = 86.dp + safeInsets.bottom,
                        start = 18.dp,
                        end = 18.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy((novelFontSize * 0.65f).dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { showReaderUi = !showReaderUi })
                        }
                ) {
                    item {
                        Text(
                            text = novel.title,
                            fontSize = (novelFontSize + 4).sp,
                            lineHeight = (novelFontSize + 10).sp,
                            fontWeight = FontWeight.Bold,
                            color = novelTextColor,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    itemsIndexed(novel.paragraphs, key = { idx, _ -> "p_$idx" }) { _, paragraph ->
                        Text(
                            text = paragraph,
                            fontSize = novelFontSize.sp,
                            lineHeight = (novelFontSize * 1.55f).sp,
                            color = novelTextColor
                        )
                    }
                    item {
                        ChapterEndFooter(
                            nextChapter = nextChapter,
                            subtleColor = barSubtleColor,
                            onNext = { switchToChapter(it, markCurrentFinished = true) }
                        )
                    }
                }
            }

            content is ChapterContent.Pages -> {
                val pages = (content as ChapterContent.Pages).pages
                if (isVerticalMode) {
                    LazyColumn(
                        state = listState,
                        reverseLayout = (readerMode == ReaderMode.BOTTOM_TO_TOP),
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { showReaderUi = !showReaderUi })
                            }
                    ) {
                        itemsIndexed(pages, key = { idx, p -> "${idx}_${p.imageUrl}" }) { _, page ->
                            ReaderPageImage(
                                page = page,
                                fillHeight = false,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        item {
                            ChapterEndFooter(
                                nextChapter = nextChapter,
                                subtleColor = barSubtleColor,
                                onNext = { switchToChapter(it, markCurrentFinished = true) }
                            )
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        reverseLayout = (readerMode == ReaderMode.RTL),
                        modifier = Modifier.fillMaxSize()
                    ) { pageIdx ->
                        ZoomablePage(
                            page = pages[pageIdx],
                            onSingleTap = { showReaderUi = !showReaderUi }
                        )
                    }
                }
            }
        }

        // OVERLAY TOP BAR: hides smoothly with fade + slide-up in sync with bottom bar & status bar!
        androidx.compose.animation.AnimatedVisibility(
            visible = showReaderUi,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = barBgColor,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(safeInsets.top))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад",
                                tint = barContentColor
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Text(
                                text = mangaTitle,
                                color = barContentColor,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = currentChapter?.displayTitle ?: "Загрузка...",
                                    color = barSubtleColor,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isOfflineChapter) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudOff,
                                        contentDescription = "Оффлайн",
                                        tint = MintSuccess,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = barSubtleColor.copy(alpha = 0.16f))
                }
            }
        }

        // OVERLAY BOTTOM BAR: hides smoothly with fade + slide-down in sync with top bar & status bar!
        androidx.compose.animation.AnimatedVisibility(
            visible = showReaderUi && totalCount > 0,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Compact page counter pill floating right above bottom bar
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Text(
                        text = if (isNovel) {
                            "${((currentPageIndex + 1) * 100 / totalCount.coerceAtLeast(1))}%"
                        } else {
                            "${currentPageIndex + 1} / $totalCount"
                        },
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }

                Surface(
                    color = barBgColor,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = barSubtleColor.copy(alpha = 0.16f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // LEFT: Chapters list button
                            IconButton(
                                onClick = { showChaptersSheet = true },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                    contentDescription = "Список глав",
                                    tint = barContentColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // CENTER: Sleek slim custom page slider
                            SlimReaderSlider(
                                value = currentPageIndex,
                                maxIndex = (totalCount - 1).coerceAtLeast(0),
                                activeColor = MaterialTheme.colorScheme.primary,
                                inactiveColor = barSubtleColor.copy(alpha = 0.35f),
                                onValueChange = { idx ->
                                    currentPageIndex = idx
                                    scope.launch {
                                        if (isVerticalMode) {
                                            listState.scrollToItem(idx)
                                        } else {
                                            pagerState.scrollToPage(idx)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp)
                            )

                            // RIGHT: Settings button
                            IconButton(
                                onClick = { showSettingsSheet = true },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Настройки ридера",
                                    tint = barContentColor,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(safeInsets.bottom))
                    }
                }
            }
        }
    }

    // CHAPTERS PICKER SHEET (left bottom icon)
    if (showChaptersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChaptersSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = safeInsets.bottom + 12.dp)
            ) {
                Text(
                    text = "Главы (${sortedChapters.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(sortedChapters, key = { it.uniqueKey }) { ch ->
                        val isCurrent = ch.id == currentChapterId
                        val isRead = ch.id in readChapterIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    showChaptersSheet = false
                                    if (!isCurrent) switchToChapter(ch, markCurrentFinished = false)
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isRead) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Прочитано",
                                    tint = MintSuccess,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .padding(end = 6.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ch.displayTitle,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isRead) {
                                    Text("Прочитано", fontSize = 11.sp, color = MintSuccess)
                                }
                            }
                            if (isCurrent) {
                                SmallBadge(
                                    text = "Текущая",
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = Color.White
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    }
                }
            }
        }
    }

    // READER SETTINGS SHEET (right bottom gear icon — ALL persisted in AppPreferences!)
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = safeInsets.bottom + 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Настройки ридера", style = MaterialTheme.typography.titleMedium)

                // 1. Reading Mode (all 4 directions persisted!)
                if (!isNovel) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Режим чтения", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ReaderMode.entries.forEach { mode ->
                                CompactChip(
                                    label = mode.labelRu,
                                    selected = readerMode == mode,
                                    onClick = { repository.preferences.setReaderMode(mode) }
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Размер шрифта", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { repository.preferences.setNovelFontSize(novelFontSize - 1) }) {
                                Icon(Icons.Rounded.TextDecrease, contentDescription = "Меньше")
                            }
                            Text("$novelFontSize", fontWeight = FontWeight.Bold)
                            IconButton(onClick = { repository.preferences.setNovelFontSize(novelFontSize + 1) }) {
                                Icon(Icons.Rounded.TextIncrease, contentDescription = "Больше")
                            }
                        }
                    }
                }

                // 2. Reader Theme (Light / Dark, plus Sepia for Ranobe)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Тема ридера", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactChip(
                            label = "Тёмная",
                            selected = readerDarkTheme && (!isNovel || novelTheme != NovelTheme.SEPIA),
                            onClick = {
                                repository.preferences.setReaderDarkTheme(true)
                                if (isNovel) repository.preferences.setNovelTheme(NovelTheme.DARK)
                            }
                        )
                        CompactChip(
                            label = "Светлая",
                            selected = !readerDarkTheme && (!isNovel || novelTheme != NovelTheme.SEPIA),
                            onClick = {
                                repository.preferences.setReaderDarkTheme(false)
                                if (isNovel) repository.preferences.setNovelTheme(NovelTheme.LIGHT)
                            }
                        )
                        if (isNovel) {
                            CompactChip(
                                label = "Сепия",
                                selected = novelTheme == NovelTheme.SEPIA,
                                onClick = {
                                    repository.preferences.setReaderDarkTheme(false)
                                    repository.preferences.setNovelTheme(NovelTheme.SEPIA)
                                }
                            )
                        }
                    }
                }

                // 3. Brightness (reader-only, default 100%, slim slider without switch)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val brightnessPct = (readerBrightness * 100).toInt().coerceIn(5, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Brightness6, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Яркость", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = "$brightnessPct%",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    SlimReaderSlider(
                        value = brightnessPct,
                        minVal = 5,
                        maxIndex = 100,
                        activeColor = MaterialTheme.colorScheme.primary,
                        inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        onValueChange = { pct ->
                            repository.preferences.setReaderBrightness(pct / 100f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // 4. Image server selector (shown when the site supports multiple image servers)
                if (!isNovel && availableServers.size > 1 && currentSourceId.isNotBlank()) {
                    val activeServerId = selectedServerId?.takeIf { id -> availableServers.any { it.id == id } }
                        ?: availableServers.firstOrNull { it.id == "compress" || it.id == "data-saver" || it.id == "primary" }?.id
                        ?: availableServers.first().id
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Сервер изображений", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableServers.forEach { srv ->
                                CompactChip(
                                    label = srv.label,
                                    selected = activeServerId == srv.id,
                                    onClick = {
                                        if (activeServerId != srv.id) {
                                            repository.preferences.setImageServer(currentSourceId, srv.id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // 4. Quick chapter jump buttons inside settings sheet
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = prevChapter != null,
                        onClick = {
                            showSettingsSheet = false
                            prevChapter?.let { switchToChapter(it, markCurrentFinished = false) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Пред. глава", fontSize = 12.5.sp)
                    }
                    Button(
                        enabled = nextChapter != null,
                        onClick = {
                            showSettingsSheet = false
                            nextChapter?.let { switchToChapter(it, markCurrentFinished = true) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("След. глава", fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

/**
 * Sleek, slim custom slider (3dp track + 12dp thumb) matching modern manga reader aesthetics.
 */
@Composable
private fun SlimReaderSlider(
    value: Int,
    maxIndex: Int,
    activeColor: Color,
    inactiveColor: Color,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    minVal: Int = 0
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val span = (maxIndex - minVal).coerceAtLeast(1)
    val fraction = ((value - minVal).toFloat() / span.toFloat()).coerceIn(0f, 1f)

    fun updateFromX(x: Float) {
        val f = (x / widthPx.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        val next = (minVal + (f * span).roundToInt()).coerceIn(minVal, maxIndex)
        onValueChange(next)
    }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .height(28.dp)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(minVal, maxIndex) {
                detectTapGestures { offset -> updateFromX(offset.x) }
            }
            .pointerInput(minVal, maxIndex) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    updateFromX(change.position.x)
                }
            }
    ) {
        // Inactive track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(inactiveColor)
        )
        // Active track
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(activeColor)
        )
        // Compact thumb dot
        val thumbSizePx = with(LocalDensity.current) { 12.dp.toPx() }
        val thumbOffsetX = fraction * (widthPx - thumbSizePx).coerceAtLeast(0f)
        Box(
            modifier = Modifier
                .graphicsLayer { translationX = thumbOffsetX }
                .size(12.dp)
                .clip(CircleShape)
                .background(activeColor)
        )
    }
}

@Composable
private fun ChapterEndFooter(
    nextChapter: ChapterItem?,
    subtleColor: Color,
    onNext: (ChapterItem) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        if (nextChapter != null) {
            Button(onClick = { onNext(nextChapter) }) {
                Text("Следующая: ${nextChapter.displayTitle}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text("Конец доступных глав", color = subtleColor, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ZoomablePage(
    page: PageItem,
    onSingleTap: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 3.5f)
        scale = nextScale
        offset = if (nextScale > 1f) offset + panChange else Offset.Zero
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.2f
                        }
                    }
                )
            }
            .transformable(state = transformState, enabled = scale > 1f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center
    ) {
        ReaderPageImage(
            page = page,
            fillHeight = true,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun ReaderPageImage(
    page: PageItem,
    fillHeight: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val request = remember(page) {
        val builder = ImageRequest.Builder(context)
            .data(if (!page.localPath.isNullOrBlank()) File(page.localPath) else page.imageUrl)
            .crossfade(false)
        if (!page.referer.isNullOrBlank() && page.localPath.isNullOrBlank()) {
            builder.addHeader("Referer", page.referer)
        }
        builder.build()
    }

    SubcomposeAsyncImage(
        model = request,
        contentDescription = "Страница ${page.index + 1}",
        contentScale = if (fillHeight) ContentScale.Fit else ContentScale.FillWidth,
        modifier = modifier,
        loading = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp))
            }
        },
        error = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(16.dp)
                    .background(Color(0xFF1A1D26), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Не удалось загрузить стр. ${page.index + 1}",
                    color = Color.LightGray,
                    fontSize = 13.sp
                )
            }
        }
    )
}
