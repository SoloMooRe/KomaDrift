package com.mangaflow.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.mangaflow.app.data.download.ReaderFrameCacheManager
import com.mangaflow.app.data.model.ChapterContent
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.NovelTheme
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.ReaderMode
import com.mangaflow.app.data.network.NetworkConstants
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.components.WebBrowserOverlay
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val readerTrueBlack by repository.preferences.readerTrueBlack.collectAsState()
    val readerTrueBlackImages by repository.preferences.readerTrueBlackImages.collectAsState()
    val readerTrueBlackStrength by repository.preferences.readerTrueBlackStrength.collectAsState()
    val readerAutoNextChapter by repository.preferences.readerAutoNextChapter.collectAsState()
    val autoDownloadOnRead by repository.preferences.autoDownloadOnRead.collectAsState()
    val readerBrightness by repository.preferences.readerBrightness.collectAsState()
    val imageServersMap by repository.preferences.imageServers.collectAsState()
    val novelFontSize by repository.preferences.novelFontSize.collectAsState()
    val novelTheme by repository.preferences.novelTheme.collectAsState()
    val appDarkTheme by repository.preferences.darkTheme.collectAsState()
    val libraryEntity by repository.observeLibraryManga(mangaKey).collectAsState(initial = null)
    val progressList by repository.observeProgressForManga(mangaKey).collectAsState(initial = emptyList())

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context.findActivity()
    val safeInsets = LocalSystemBarSafeInsets.current

    var rawChapters by remember { mutableStateOf(repository.getCachedChapters(mangaKey)) }
    var currentChapterId by remember { mutableStateOf(initialChapterId) }
    var currentChapter by remember { mutableStateOf<ChapterItem?>(null) }
    var availableServers by remember { mutableStateOf<List<ImageServerOption>>(emptyList()) }
    var content by remember { mutableStateOf<ChapterContent?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var openWebViewUrl by remember { mutableStateOf<String?>(null) }

    // Both top bar, bottom bar, and system bars hide smoothly on scroll and toggle on tap!
    var showReaderUi by remember { mutableStateOf(true) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var loadedChapterId by remember { mutableStateOf<String?>(null) }
    var targetInitialPage by remember { mutableIntStateOf(0) }
    var scrollSyncedForChapterId by remember { mutableStateOf<String?>(null) }
    var startNextFromPageZero by remember { mutableStateOf(false) }
    var userScrolledCurrentChapter by remember(currentChapterId) { mutableStateOf(false) }
    var autoSwitchedFromChapterId by remember { mutableStateOf<String?>(null) }
    var finishedLatestRecordedChapterId by remember { mutableStateOf<String?>(null) }
    var prefetchedNext by remember(mangaKey) { mutableStateOf<Pair<String, ChapterContent>?>(null) }

    val mangaTitle = libraryEntity?.title
        ?: repository.getCachedManga(mangaKey)?.title
        ?: "Читалка"

    val readChapterIds = remember(progressList) {
        progressList.filter { it.isRead }.map { it.chapterId }.toSet()
    }

    val currentSourceId = currentChapter?.sourceId.orEmpty()
    val selectedServerId = imageServersMap[currentSourceId]

    val chapterWebUrl = remember(currentChapter, currentSourceId, mangaKey) {
        val ch = currentChapter
        val extra = ch?.extraRef?.trim().orEmpty()
        when {
            extra.startsWith("http://") || extra.startsWith("https://") -> extra
            else -> {
                val mangaExtra = repository.getCachedManga(mangaKey)?.extraRef?.trim().orEmpty()
                if (mangaExtra.startsWith("http://") || mangaExtra.startsWith("https://")) {
                    mangaExtra
                } else {
                    val srcId = currentSourceId.ifBlank { mangaKey.substringBefore(":", "") }
                    repository.sourceRegistry.getById(srcId)?.info?.baseUrl
                        ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                }
            }
        }
    }

    // Never raise hardware brightness above system level (avoids blinding brightness spike on reader open).
    // 100% = exact phone/auto brightness; <100% = smooth reader-only OLED dim overlay!
    val readerDimAlpha = if (openWebViewUrl != null || readerBrightness >= 0.995f) {
        0f
    } else {
        ((1f - readerBrightness.coerceIn(0.05f, 1f)) * 0.88f).coerceIn(0f, 0.85f)
    }

    DisposableEffect(readerDarkTheme, readerTrueBlack, showReaderUi, openWebViewUrl, appDarkTheme, activity, view) {
        val window = activity?.window
        if (window != null) {
            val lp = window.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
            if (openWebViewUrl == null && readerDarkTheme && readerTrueBlack) {
                window.decorView.setBackgroundColor(AndroidColor.BLACK)
            }

            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (openWebViewUrl != null) {
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.isAppearanceLightStatusBars = !appDarkTheme
                controller.isAppearanceLightNavigationBars = !appDarkTheme
            } else if (showReaderUi) {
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
                window.decorView.setBackgroundColor(AndroidColor.TRANSPARENT)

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

    LaunchedEffect(mangaKey, currentChapterId, selectedServerId, retryTrigger) {
        val isServerSwitchReload = currentChapter?.id == currentChapterId && content != null
        val isManualRetry = retryTrigger > 0 && content == null
        val pageBeforeReload = currentPageIndex
        val forceFirstPage = startNextFromPageZero
        startNextFromPageZero = false
        if (isServerSwitchReload || isManualRetry) prefetchedNext = null

        // Pause scroll/progress/auto-next collectors until the new chapter finishes scrolling to targetInitialPage!
        scrollSyncedForChapterId = null
        userScrolledCurrentChapter = false

        val targetFromCache = rawChapters.firstOrNull { it.id == currentChapterId }
        val cachedPrefetch = if (!isServerSwitchReload && !isManualRetry) {
            when {
                prefetchedNext?.first == currentChapterId -> prefetchedNext?.second
                targetFromCache != null -> repository.frameCacheManager?.getPreloadedContent(targetFromCache.uniqueKey)
                else -> null
            }
        } else {
            null
        }

        if (cachedPrefetch != null) {
            prefetchedNext = null
            errorMsg = null
            val target = rawChapters.firstOrNull { it.id == currentChapterId }
            if (target != null) {
                currentChapter = target
                scope.launch { runCatching { repository.markChapterOpened(mangaKey, target) } }
            }
            val totalItems = when (cachedPrefetch) {
                is ChapterContent.Pages -> cachedPrefetch.pages.size
                is ChapterContent.NovelText -> cachedPrefetch.paragraphs.size
            }
            val desiredPage = if (forceFirstPage) {
                0
            } else {
                val saved = if (target != null) repository.getSavedPage(target.uniqueKey) else 0
                saved.coerceIn(0, (totalItems - 1).coerceAtLeast(0))
            }
            targetInitialPage = desiredPage
            currentPageIndex = desiredPage
            loadedChapterId = currentChapterId
            content = cachedPrefetch
            isLoading = false
            return@LaunchedEffect
        }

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
            val totalItems = when (loaded) {
                is ChapterContent.Pages -> loaded.pages.size
                is ChapterContent.NovelText -> loaded.paragraphs.size
            }
            val restoredPage = when {
                isServerSwitchReload -> pageBeforeReload
                forceFirstPage -> 0
                else -> repository.getSavedPage(target.uniqueKey)
            }
            val desiredPage = restoredPage.coerceIn(0, (totalItems - 1).coerceAtLeast(0))
            targetInitialPage = desiredPage
            currentPageIndex = desiredPage
            loadedChapterId = target.id
            content = loaded
        } catch (e: Exception) {
            errorMsg = e.message ?: "Ошибка загрузки главы"
            content = null
        } finally {
            isLoading = false
        }
    }

    // Sort chapters strictly in ascending reading order regardless of translator:
    // if multiple translators translated the same chapter number, prefer the active chapter/translator
    // so there are no duplicate numbers while seamlessly continuing across translators!
    val sortedChapters = remember(rawChapters, currentChapterId, currentChapter?.scanlator) {
        val curScan = currentChapter?.scanlator.orEmpty()
        val orderedAll = ChapterItem.sortAscending(rawChapters)
        val groupedBySlot = linkedMapOf<String, MutableList<ChapterItem>>()
        for (ch in orderedAll) {
            val num = ch.number.trim()
            val vol = ch.volume.trim()
            val slotKey = if (num.isNotBlank()) "${vol}_${num}" else ch.id
            groupedBySlot.getOrPut(slotKey) { mutableListOf() }.add(ch)
        }
        val deduplicated = groupedBySlot.values.map { candidates ->
            candidates.firstOrNull { it.id == currentChapterId }
                ?: candidates.firstOrNull { curScan.isNotBlank() && it.scanlator == curScan }
                ?: candidates.first()
        }
        ChapterItem.sortAscending(deduplicated)
    }

    val currentIdxInList = sortedChapters.indexOfFirst { it.id == currentChapterId }
    val prevChapter: ChapterItem? = if (currentIdxInList > 0) sortedChapters[currentIdxInList - 1] else null
    val nextChapter: ChapterItem? =
        if (currentIdxInList in 0 until sortedChapters.lastIndex) sortedChapters[currentIdxInList + 1] else null

    fun switchToChapter(
        target: ChapterItem,
        markCurrentFinished: Boolean,
        startAtFirstPage: Boolean = false
    ) {
        // Immediately lock scroll sync before switching chapter so stale scroll position never leaks
        scrollSyncedForChapterId = null
        userScrolledCurrentChapter = false
        startNextFromPageZero = startAtFirstPage
        val cur = currentChapter
        val total = when (val c = content) {
            is ChapterContent.Pages -> c.pages.size
            is ChapterContent.NovelText -> c.paragraphs.size
            null -> 0
        }
        currentChapterId = target.id
        if (markCurrentFinished && cur != null && total > 0) {
            scope.launch {
                runCatching { repository.saveReadingProgress(mangaKey, cur, total - 1, total) }
            }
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

    val isTrueBlack = readerDarkTheme && readerTrueBlack && (!isNovel || novelTheme != NovelTheme.SEPIA)
    val readerBgColor = when {
        isNovel && novelTheme == NovelTheme.SEPIA -> Color(0xFFF3E8D2)
        isTrueBlack -> Color.Black
        readerDarkTheme -> Color(0xFF0E1015)
        else -> Color(0xFFF7F8FC)
    }
    val barBgColor = when {
        isTrueBlack -> Color.Black
        readerDarkTheme -> Color(0xF0141720)
        else -> Color(0xF2FFFFFF)
    }
    val barContentColor = when {
        isTrueBlack -> Color(0xFFEDEDED)
        readerDarkTheme -> Color(0xFFF2F4FA)
        else -> Color(0xFF141720)
    }
    val barSubtleColor = when {
        isTrueBlack -> Color(0xFF9E9E9E)
        readerDarkTheme -> Color(0xFFA2AABF)
        else -> Color(0xFF5A6275)
    }
    val novelTextColor = when {
        novelTheme == NovelTheme.SEPIA -> Color(0xFF3A2D1D)
        isTrueBlack -> Color(0xFFDADCE2)
        readerDarkTheme -> Color(0xFFE6E8EE)
        else -> Color(0xFF181B22)
    }
    val sheetBgColor = if (isTrueBlack) Color.Black else MaterialTheme.colorScheme.surface
    val sheetContentColor = if (isTrueBlack) Color(0xFFEDEDED) else MaterialTheme.colorScheme.onSurface
    val imageColorFilter = remember(isTrueBlack, readerTrueBlackImages, readerTrueBlackStrength) {
        if (isTrueBlack && readerTrueBlackImages) {
            buildTrueBlackColorFilter(readerTrueBlackStrength)
        } else {
            null
        }
    }

    // Fresh LazyListState & PagerState per loaded chapter so previous chapter's bottom
    // overscroll stretch / fling momentum / gesture lock NEVER carries into the new chapter!
    val listState = remember(loadedChapterId) {
        LazyListState(firstVisibleItemIndex = targetInitialPage.coerceAtLeast(0))
    }
    val pagesList = (content as? ChapterContent.Pages)?.pages.orEmpty()
    val isVerticalMode = isNovel || readerMode == ReaderMode.WEBTOON || readerMode == ReaderMode.BOTTOM_TO_TOP
    val hasHorizontalAutoNextSentinel = !isVerticalMode && readerAutoNextChapter && nextChapter != null && pagesList.isNotEmpty()
    val pagerState = key(loadedChapterId) {
        rememberPagerState(
            initialPage = targetInitialPage.coerceAtLeast(0),
            pageCount = { (pagesList.size + if (hasHorizontalAutoNextSentinel) 1 else 0).coerceAtLeast(1) }
        )
    }

    // Auto-close top bar, bottom bar, AND status bar immediately when user starts scrolling/swiping!
    LaunchedEffect(listState, pagerState, listState.isScrollInProgress, pagerState.isScrollInProgress, scrollSyncedForChapterId) {
        if (scrollSyncedForChapterId == currentChapterId && (listState.isScrollInProgress || pagerState.isScrollInProgress)) {
            userScrolledCurrentChapter = true
            if (showReaderUi) {
                showReaderUi = false
            }
        }
    }

    // Strict ordered frame cache preloading: 100% of current chapter FIRST, then next chapter (500MB cap)
    LaunchedEffect(currentChapter?.uniqueKey, content, nextChapter?.uniqueKey) {
        val curCh = currentChapter ?: return@LaunchedEffect
        val curContent = content
        if (curContent is ChapterContent.Pages && curContent.pages.isNotEmpty()) {
            repository.frameCacheManager?.preloadCurrentThenNext(
                currentChapter = curCh,
                currentPages = curContent.pages,
                nextChapter = nextChapter,
                loadChapterContent = { ch -> repository.getChapterContent(ch) }
            )
        } else {
            repository.frameCacheManager?.setProtectedChapters(curCh.uniqueKey, nextChapter?.uniqueKey)
        }
    }

    // Auto-download chapter to Downloads tab when reading (respects Wi-Fi / Mobile network settings)
    LaunchedEffect(currentChapter?.uniqueKey, autoDownloadOnRead, isOfflineChapter) {
        val curCh = currentChapter ?: return@LaunchedEffect
        if (!autoDownloadOnRead || isOfflineChapter) return@LaunchedEffect
        if (repository.isChapterDownloaded(curCh.uniqueKey)) return@LaunchedEffect
        if (!repository.isAutoDownloadNetworkAllowed(context)) return@LaunchedEffect
        val manga = repository.getCachedManga(mangaKey) ?: libraryEntity?.toMangaItem() ?: return@LaunchedEffect
        repository.downloadManager.enqueueDownload(manga, curCh)
    }

    // Background prefetch of next chapter when nearing the end so auto-switch is instant
    LaunchedEffect(currentChapterId, currentPageIndex, totalCount, nextChapter, readerAutoNextChapter, isLoading) {
        if (readerAutoNextChapter && !isLoading && nextChapter != null && totalCount > 0) {
            val nearEnd = currentPageIndex >= (totalCount - 3).coerceAtLeast(0)
            if (nearEnd && prefetchedNext?.first != nextChapter.id) {
                val preloaded = repository.frameCacheManager?.getPreloadedContent(nextChapter.uniqueKey)
                    ?: runCatching { repository.getChapterContent(nextChapter) }.getOrNull()
                if (preloaded != null) {
                    prefetchedNext = nextChapter.id to preloaded
                }
            }
        }
    }

    // Ongoing-title new-chapter tracking:
    // - Update/clear new-chapter badge as user reads newly released chapters
    // - When user finishes the very last available chapter of an ongoing title, mark it for startup update checks
    LaunchedEffect(currentChapterId, currentPageIndex, totalCount, nextChapter, sortedChapters.size) {
        val curCh = currentChapter ?: return@LaunchedEffect
        if (totalCount <= 0 || sortedChapters.isEmpty()) return@LaunchedEffect
        if (currentIdxInList >= 0) {
            repository.syncNewChaptersOnRead(mangaKey, currentIdxInList, sortedChapters)
        }
        val reachedEnd = currentPageIndex >= (totalCount - 2).coerceAtLeast(0) ||
            totalCount <= 3 ||
            (currentPageIndex.toFloat() / totalCount.toFloat() >= 0.65f)
        if (nextChapter == null && reachedEnd && finishedLatestRecordedChapterId != curCh.id) {
            finishedLatestRecordedChapterId = curCh.id
            repository.onFinishedLatestChapter(mangaKey, sortedChapters)
        }
    }

    // Sync scroll position BEFORE enabling progress/auto-next collectors so new chapter ALWAYS starts on exact page 1!
    LaunchedEffect(loadedChapterId, content, readerMode) {
        val loadedId = loadedChapterId
        if (loadedId != null && loadedId == currentChapterId && totalCount > 0) {
            val safe = targetInitialPage.coerceIn(0, totalCount - 1)
            if (isVerticalMode) {
                listState.scrollToItem(safe, 0)
                withFrameNanos { }
                if (listState.firstVisibleItemIndex != safe || listState.firstVisibleItemScrollOffset != 0) {
                    listState.scrollToItem(safe, 0)
                }
            } else {
                pagerState.scrollToPage(safe)
                withFrameNanos { }
                if (pagerState.currentPage != safe) {
                    pagerState.scrollToPage(safe)
                }
            }
            currentPageIndex = safe
            userScrolledCurrentChapter = false
            autoSwitchedFromChapterId = null
            scrollSyncedForChapterId = loadedId
        }
    }

    LaunchedEffect(listState, content, currentChapter, readerMode, scrollSyncedForChapterId) {
        if (isVerticalMode && totalCount > 0 && currentChapter != null && scrollSyncedForChapterId == currentChapterId) {
            snapshotFlow { listState.firstVisibleItemIndex }.collect { idx ->
                val clamped = idx.coerceIn(0, totalCount - 1)
                currentPageIndex = clamped
                repository.saveReadingProgress(mangaKey, currentChapter!!, clamped, totalCount)
            }
        }
    }

    // Vertical auto-switch: when user scrolls past the last page into the end sentinel, jump straight to page 1 of next chapter
    LaunchedEffect(listState, content, currentChapterId, nextChapter, readerAutoNextChapter, isVerticalMode, isLoading, scrollSyncedForChapterId) {
        if (isVerticalMode && readerAutoNextChapter && !isLoading && nextChapter != null && totalCount > 0 && scrollSyncedForChapterId == currentChapterId) {
            val endSentinelIndex = if (isNovel) totalCount + 1 else totalCount
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo
                val lastVis = visible.lastOrNull()
                Triple(lastVis?.index ?: -1, listState.canScrollForward, userScrolledCurrentChapter)
            }.collect { (lastVisIdx, canScrollForward, scrolled) ->
                if (scrolled && lastVisIdx >= endSentinelIndex && !canScrollForward && autoSwitchedFromChapterId != currentChapterId) {
                    autoSwitchedFromChapterId = currentChapterId
                    switchToChapter(nextChapter, markCurrentFinished = true, startAtFirstPage = true)
                }
            }
        }
    }

    LaunchedEffect(pagerState, content, currentChapter, readerMode, readerAutoNextChapter, nextChapter, isLoading, scrollSyncedForChapterId) {
        if (!isVerticalMode && pagesList.isNotEmpty() && currentChapter != null && scrollSyncedForChapterId == currentChapterId) {
            snapshotFlow { pagerState.currentPage }.collect { idx ->
                if (hasHorizontalAutoNextSentinel && idx >= pagesList.size) {
                    val targetNext = nextChapter
                    if (!isLoading && targetNext != null && autoSwitchedFromChapterId != currentChapterId) {
                        autoSwitchedFromChapterId = currentChapterId
                        switchToChapter(targetNext, markCurrentFinished = true, startAtFirstPage = true)
                    }
                } else {
                    val clamped = idx.coerceIn(0, pagesList.lastIndex)
                    currentPageIndex = clamped
                    repository.saveReadingProgress(mangaKey, currentChapter!!, clamped, pagesList.size)
                }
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
                        Text(
                            text = errorMsg!!,
                            color = barContentColor,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        if (!chapterWebUrl.isNullOrBlank()) {
                            Button(
                                onClick = { openWebViewUrl = chapterWebUrl },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Открыть в браузере (WebView)")
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { retryTrigger++ },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Повторить")
                            }
                            OutlinedButton(
                                onClick = onBack,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Назад")
                            }
                        }
                    }
                }
            }

            content is ChapterContent.NovelText -> {
                val novel = content as ChapterContent.NovelText
                key(loadedChapterId) {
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
                        item(key = "novel_title_${loadedChapterId.orEmpty()}") {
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
                        item(key = "novel_end_${loadedChapterId.orEmpty()}") {
                            ChapterEndFooter(
                                nextChapter = nextChapter,
                                autoNextEnabled = readerAutoNextChapter,
                                subtleColor = barSubtleColor,
                                onNext = { switchToChapter(it, markCurrentFinished = true, startAtFirstPage = true) }
                            )
                        }
                    }
                }
            }

            content is ChapterContent.Pages -> {
                val pages = (content as ChapterContent.Pages).pages
                if (isVerticalMode) {
                    key(loadedChapterId) {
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
                                    chapterKey = currentChapter?.uniqueKey.orEmpty(),
                                    frameCacheManager = repository.frameCacheManager,
                                    fillHeight = false,
                                    isTrueBlack = isTrueBlack,
                                    colorFilter = imageColorFilter,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            item(key = "pages_end_${loadedChapterId.orEmpty()}") {
                                ChapterEndFooter(
                                    nextChapter = nextChapter,
                                    autoNextEnabled = readerAutoNextChapter,
                                    subtleColor = barSubtleColor,
                                    onNext = { switchToChapter(it, markCurrentFinished = true, startAtFirstPage = true) }
                                )
                            }
                        }
                    }
                } else {
                    key(loadedChapterId) {
                        HorizontalPager(
                            state = pagerState,
                            reverseLayout = (readerMode == ReaderMode.RTL),
                            modifier = Modifier.fillMaxSize()
                        ) { pageIdx ->
                            if (pageIdx < pages.size) {
                                ZoomablePage(
                                    page = pages[pageIdx],
                                    chapterKey = currentChapter?.uniqueKey.orEmpty(),
                                    frameCacheManager = repository.frameCacheManager,
                                    isTrueBlack = isTrueBlack,
                                    colorFilter = imageColorFilter,
                                    onSingleTap = { showReaderUi = !showReaderUi }
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.height(10.dp))
                                        Text(
                                            text = "Переход: ${nextChapter?.displayTitle ?: "Следующая глава"}",
                                            color = barSubtleColor,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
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
                    color = if (isTrueBlack) Color.Black else Color.Black.copy(alpha = 0.65f),
                    border = if (isTrueBlack) BorderStroke(0.5.dp, Color(0xFF282828)) else null,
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

        // Non-intercepting OLED-friendly brightness dim scrim (active only when user lowers reader brightness < 100%)
        if (readerDimAlpha > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = readerDimAlpha))
            )
        }

        if (openWebViewUrl != null) {
            WebBrowserOverlay(
                initialUrl = openWebViewUrl!!,
                title = currentChapter?.displayTitle ?: mangaTitle,
                onClose = { openWebViewUrl = null },
                onRetryInReader = {
                    openWebViewUrl = null
                    retryTrigger++
                }
            )
        }
    }

    // CHAPTERS PICKER SHEET (left bottom icon)
    if (showChaptersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChaptersSheet = false },
            containerColor = sheetBgColor,
            contentColor = sheetContentColor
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
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else sheetContentColor,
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
            containerColor = sheetBgColor,
            contentColor = sheetContentColor
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = safeInsets.bottom + 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Настройки ридера", style = MaterialTheme.typography.titleMedium)

                // 1. Reading Mode (3 animated gesture tiles matching modern reader UI)
                if (!isNovel) {
                    AnimatedReadingModeSelector(
                        selectedMode = readerMode,
                        isTrueBlack = isTrueBlack,
                        onSelectMode = { repository.preferences.setReaderMode(it) }
                    )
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

                // 2. Reader Theme (True Black OLED/AMOLED / Dark / Light, plus Sepia for Ranobe)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Тема ридера", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        if (isTrueBlack) {
                            Text(
                                text = "OLED / AMOLED (#000000)",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactChip(
                            label = "True Black (OLED)",
                            selected = isTrueBlack,
                            onClick = {
                                repository.preferences.setReaderDarkTheme(true)
                                repository.preferences.setReaderTrueBlack(true)
                                if (isNovel) repository.preferences.setNovelTheme(NovelTheme.AMOLED)
                            }
                        )
                        CompactChip(
                            label = "Тёмная",
                            selected = readerDarkTheme && !readerTrueBlack && (!isNovel || novelTheme != NovelTheme.SEPIA),
                            onClick = {
                                repository.preferences.setReaderDarkTheme(true)
                                repository.preferences.setReaderTrueBlack(false)
                                if (isNovel) repository.preferences.setNovelTheme(NovelTheme.DARK)
                            }
                        )
                        CompactChip(
                            label = "Светлая",
                            selected = !readerDarkTheme && (!isNovel || novelTheme != NovelTheme.SEPIA),
                            onClick = {
                                repository.preferences.setReaderDarkTheme(false)
                                repository.preferences.setReaderTrueBlack(false)
                                if (isNovel) repository.preferences.setNovelTheme(NovelTheme.LIGHT)
                            }
                        )
                        if (isNovel) {
                            CompactChip(
                                label = "Сепия",
                                selected = novelTheme == NovelTheme.SEPIA,
                                onClick = {
                                    repository.preferences.setReaderDarkTheme(false)
                                    repository.preferences.setReaderTrueBlack(false)
                                    repository.preferences.setNovelTheme(NovelTheme.SEPIA)
                                }
                            )
                        }
                    }

                    if (isTrueBlack && !isNovel) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "True Black для изображений",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Тёмный фон сканов → чистый #000000 (OLED)",
                                    fontSize = 11.sp,
                                    color = barSubtleColor
                                )
                            }
                            Switch(
                                checked = readerTrueBlackImages,
                                onCheckedChange = { repository.preferences.setReaderTrueBlackImages(it) }
                            )
                        }
                        if (readerTrueBlackImages) {
                            val strengthPct = (readerTrueBlackStrength * 100f).roundToInt().coerceIn(4, 25)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Глубина чёрного",
                                    fontSize = 12.sp,
                                    color = barSubtleColor
                                )
                                Text(
                                    text = "$strengthPct%",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            SlimReaderSlider(
                                value = strengthPct,
                                minVal = 4,
                                maxIndex = 25,
                                activeColor = MaterialTheme.colorScheme.primary,
                                inactiveColor = barSubtleColor.copy(alpha = 0.35f),
                                onValueChange = { pct ->
                                    repository.preferences.setReaderTrueBlackStrength(pct / 100f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // 3. Auto-switch to next chapter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Автопереключение глав",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Сразу открывать 1-ю страницу следующей главы после последней",
                            fontSize = 11.5.sp,
                            color = barSubtleColor
                        )
                    }
                    Switch(
                        checked = readerAutoNextChapter,
                        onCheckedChange = { repository.preferences.setReaderAutoNextChapter(it) }
                    )
                }

                // 4. Brightness (reader-only, default 100%, slim slider without switch)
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
                            text = if (brightnessPct >= 100) "100% (как в системе)" else "$brightnessPct%",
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
                            nextChapter?.let { switchToChapter(it, markCurrentFinished = true, startAtFirstPage = true) }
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
 * Animated 3-option reading mode picker (LTR swipe left, Vertical scroll up, RTL swipe right)
 * with smooth looping phone + sliding page + pointing hand gesture animation.
 */
@Composable
private fun AnimatedReadingModeSelector(
    selectedMode: ReaderMode,
    isTrueBlack: Boolean = false,
    onSelectMode: (ReaderMode) -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "reading_mode_anim")
    val animProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reading_mode_progress"
    )

    val activeCaption = when (selectedMode) {
        ReaderMode.LTR -> "Слева направо"
        ReaderMode.RTL -> "Справа налево"
        ReaderMode.WEBTOON, ReaderMode.BOTTOM_TO_TOP -> "Вертикальный"
    }

    val containerBg = if (isTrueBlack) Color(0xFF0E0E0E) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val selectedTileBg = if (isTrueBlack) Color(0xFF1E1E1E) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = if (isTrueBlack) Color(0xFFEDEDED) else MaterialTheme.colorScheme.onSurface
    val subtleColor = if (isTrueBlack) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant
    val handOutlineColor = if (isTrueBlack) Color.Black else MaterialTheme.colorScheme.surface

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Режим чтения", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = activeCaption,
                fontSize = 12.sp,
                color = subtleColor
            )
        }

        Surface(
            color = containerBg,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val options = listOf(
                    ReaderMode.LTR to (selectedMode == ReaderMode.LTR),
                    ReaderMode.WEBTOON to (selectedMode == ReaderMode.WEBTOON || selectedMode == ReaderMode.BOTTOM_TO_TOP),
                    ReaderMode.RTL to (selectedMode == ReaderMode.RTL)
                )
                options.forEach { (mode, isSelected) ->
                    val tileBg by animateColorAsState(
                        targetValue = if (isSelected) selectedTileBg else Color.Transparent,
                        label = "tile_bg_${mode.key}"
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) primaryColor.copy(alpha = 0.55f) else Color.Transparent,
                        label = "tile_border_${mode.key}"
                    )
                    Surface(
                        color = tileBg,
                        shape = RoundedCornerShape(10.dp),
                        border = if (isSelected) BorderStroke(1.dp, borderColor) else null,
                        modifier = Modifier
                            .weight(1f)
                            .height(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectMode(mode) }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            AnimatedModeGestureIcon(
                                mode = mode,
                                progress = animProgress,
                                isSelected = isSelected,
                                strokeColor = if (isSelected) onSurfaceColor else onSurfaceColor.copy(alpha = 0.78f),
                                accentColor = if (isSelected) primaryColor else onSurfaceColor.copy(alpha = 0.85f),
                                pageColor = subtleColor.copy(alpha = if (isSelected) 0.42f else 0.30f),
                                handOutlineColor = handOutlineColor,
                                modifier = Modifier.size(width = 74.dp, height = 52.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedModeGestureIcon(
    mode: ReaderMode,
    progress: Float,
    isSelected: Boolean,
    strokeColor: Color,
    accentColor: Color,
    pageColor: Color,
    handOutlineColor: Color,
    modifier: Modifier = Modifier
) {
    // Smooth gesture timing: fade-in (0..0.14), swipe (0.14..0.72), fade-out (0.72..0.88), rest (0.88..1.0)
    val handAlpha = when {
        progress < 0.14f -> (progress / 0.14f).coerceIn(0f, 1f)
        progress < 0.72f -> 1f
        progress < 0.88f -> (1f - (progress - 0.72f) / 0.16f).coerceIn(0f, 1f)
        else -> 0f
    }
    val rawSlide = when {
        progress < 0.14f -> 0f
        progress < 0.72f -> ((progress - 0.14f) / 0.58f).coerceIn(0f, 1f)
        else -> 1f
    }
    val easedSlide = rawSlide * rawSlide * (3f - 2f * rawSlide)

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f

        val phoneW = 21.dp.toPx()
        val phoneH = 33.dp.toPx()
        val phoneLeft = cx - phoneW / 2f
        val phoneTop = cy - phoneH / 2f
        val phoneRadius = 4.dp.toPx()
        val strokeW = 1.8.dp.toPx()
        val inset = 2.6.dp.toPx()

        // 1. Side peeking pages for horizontal modes (LTR / RTL)
        if (mode == ReaderMode.LTR || mode == ReaderMode.RTL) {
            val sideW = 11.dp.toPx()
            val sideH = 20.dp.toPx()
            val sideTop = cy - sideH / 2f
            val gap = 3.5.dp.toPx()
            val leftCardX = phoneLeft - gap - sideW
            val rightCardX = phoneLeft + phoneW + gap

            drawRoundRect(
                color = pageColor,
                topLeft = Offset(leftCardX, sideTop),
                size = Size(sideW, sideH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
            drawRoundRect(
                color = pageColor,
                topLeft = Offset(rightCardX, sideTop),
                size = Size(sideW, sideH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }

        // 2. Clipped animated inner page inside phone screen
        val innerLeft = phoneLeft + inset
        val innerTop = phoneTop + inset
        val innerRight = phoneLeft + phoneW - inset
        val innerBottom = phoneTop + phoneH - inset - 2.5.dp.toPx()
        val innerW = innerRight - innerLeft
        val innerH = innerBottom - innerTop

        clipRect(innerLeft, innerTop, innerRight, innerBottom) {
            val pageFill = if (isSelected) accentColor.copy(alpha = 0.28f) else pageColor.copy(alpha = 0.55f)
            when (mode) {
                ReaderMode.LTR -> {
                    // Page glides right -> left
                    val shift = (0.35f - easedSlide * 0.70f) * innerW
                    drawRoundRect(
                        color = pageFill,
                        topLeft = Offset(innerLeft + shift, innerTop + 1.dp.toPx()),
                        size = Size(innerW * 0.85f, innerH - 2.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )
                }
                ReaderMode.RTL -> {
                    // Page glides left -> right
                    val shift = (-0.20f + easedSlide * 0.70f) * innerW
                    drawRoundRect(
                        color = pageFill,
                        topLeft = Offset(innerLeft + shift, innerTop + 1.dp.toPx()),
                        size = Size(innerW * 0.85f, innerH - 2.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )
                }
                else -> {
                    // Vertical strip scrolls bottom -> top
                    val shiftY = (0.35f - easedSlide * 0.75f) * innerH
                    drawRoundRect(
                        color = pageFill,
                        topLeft = Offset(innerLeft + 1.dp.toPx(), innerTop + shiftY),
                        size = Size(innerW - 2.dp.toPx(), innerH * 0.65f),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )
                    drawRoundRect(
                        color = pageFill,
                        topLeft = Offset(innerLeft + 1.dp.toPx(), innerTop + shiftY + innerH * 0.78f),
                        size = Size(innerW - 2.dp.toPx(), innerH * 0.65f),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )
                }
            }
        }

        // 3. Smartphone outer outline + subtle bottom bar
        drawRoundRect(
            color = strokeColor,
            topLeft = Offset(phoneLeft, phoneTop),
            size = Size(phoneW, phoneH),
            cornerRadius = CornerRadius(phoneRadius, phoneRadius),
            style = Stroke(width = strokeW)
        )
        drawLine(
            color = strokeColor.copy(alpha = 0.75f),
            start = Offset(cx - 3.5.dp.toPx(), phoneTop + phoneH - 3.2.dp.toPx()),
            end = Offset(cx + 3.5.dp.toPx(), phoneTop + phoneH - 3.2.dp.toPx()),
            strokeWidth = 1.3.dp.toPx(),
            cap = StrokeCap.Round
        )

        // 4. Crisp directional arrow
        val arrowColor = if (isSelected) strokeColor else strokeColor.copy(alpha = 0.85f)
        val arrowStroke = 1.6.dp.toPx()
        when (mode) {
            ReaderMode.LTR -> {
                val ax = phoneLeft - 6.dp.toPx()
                val ay = cy
                val len = 6.5.dp.toPx()
                val head = 3.2.dp.toPx()
                drawLine(arrowColor, Offset(ax + len / 2f, ay), Offset(ax - len / 2f, ay), arrowStroke, StrokeCap.Round)
                drawLine(arrowColor, Offset(ax - len / 2f, ay), Offset(ax - len / 2f + head, ay - head), arrowStroke, StrokeCap.Round)
                drawLine(arrowColor, Offset(ax - len / 2f, ay), Offset(ax - len / 2f + head, ay + head), arrowStroke, StrokeCap.Round)
            }
            ReaderMode.RTL -> {
                val ax = phoneLeft + phoneW + 6.dp.toPx()
                val ay = cy
                val len = 6.5.dp.toPx()
                val head = 3.2.dp.toPx()
                drawLine(arrowColor, Offset(ax - len / 2f, ay), Offset(ax + len / 2f, ay), arrowStroke, StrokeCap.Round)
                drawLine(arrowColor, Offset(ax + len / 2f, ay), Offset(ax + len / 2f - head, ay - head), arrowStroke, StrokeCap.Round)
                drawLine(arrowColor, Offset(ax + len / 2f, ay), Offset(ax + len / 2f - head, ay + head), arrowStroke, StrokeCap.Round)
            }
            else -> {
                val ax = cx + 4.5.dp.toPx()
                val ay = phoneTop + 1.5.dp.toPx()
                val len = 7.dp.toPx()
                val head = 3.2.dp.toPx()
                drawLine(arrowColor, Offset(ax, ay + len * 0.65f), Offset(ax, ay - len * 0.35f), arrowStroke, StrokeCap.Round)
                drawLine(arrowColor, Offset(ax, ay - len * 0.35f), Offset(ax - head, ay - len * 0.35f + head), arrowStroke, StrokeCap.Round)
                drawLine(arrowColor, Offset(ax, ay - len * 0.35f), Offset(ax + head, ay - len * 0.35f + head), arrowStroke, StrokeCap.Round)
            }
        }

        // 5. Animated pointing hand gesture
        if (handAlpha > 0.02f) {
            val handPos = when (mode) {
                ReaderMode.LTR -> Offset(
                    x = cx + (7.dp.toPx() - easedSlide * 14.dp.toPx()),
                    y = cy + 6.5.dp.toPx()
                )
                ReaderMode.RTL -> Offset(
                    x = cx + (-7.dp.toPx() + easedSlide * 14.dp.toPx()),
                    y = cy + 6.5.dp.toPx()
                )
                else -> Offset(
                    x = cx + 7.5.dp.toPx(),
                    y = cy + (7.5.dp.toPx() - easedSlide * 11.5.dp.toPx())
                )
            }
            val handAngle = when (mode) {
                ReaderMode.LTR -> 16f
                ReaderMode.RTL -> 20f
                else -> -28f
            }
            drawPointingHand(
                center = handPos,
                angleDeg = handAngle,
                fillColor = strokeColor.copy(alpha = handAlpha),
                outlineColor = handOutlineColor.copy(alpha = handAlpha * 0.92f)
            )
        }
    }
}

private fun DrawScope.drawPointingHand(
    center: Offset,
    angleDeg: Float,
    fillColor: Color,
    outlineColor: Color
) {
    val u = 1.dp.toPx()
    withTransform({
        translate(left = center.x, top = center.y)
        rotate(degrees = angleDeg, pivot = Offset.Zero)
    }) {
        val handPath = Path().apply {
            // Pointing index finger tip at top (0, -9u)
            moveTo(-1.3f * u, -1.5f * u)
            lineTo(-1.3f * u, -8.2f * u)
            quadraticTo(-1.3f * u, -9.8f * u, 0f, -9.8f * u)
            quadraticTo(1.3f * u, -9.8f * u, 1.3f * u, -8.2f * u)
            lineTo(1.3f * u, -2.6f * u)
            // Curled middle, ring, pinky fingers
            cubicTo(2.9f * u, -3.1f * u, 3.6f * u, -1.7f * u, 3.6f * u, -0.4f * u)
            cubicTo(5.1f * u, -0.7f * u, 5.7f * u, 0.7f * u, 5.6f * u, 2.0f * u)
            cubicTo(6.9f * u, 2.0f * u, 7.2f * u, 3.5f * u, 6.6f * u, 5.2f * u)
            // Outer palm & wrist bottom
            quadraticTo(5.8f * u, 8.2f * u, 2.2f * u, 8.5f * u)
            lineTo(-1.8f * u, 8.5f * u)
            // Thumb tucked left
            quadraticTo(-4.8f * u, 7.6f * u, -6.2f * u, 4.2f * u)
            quadraticTo(-7.1f * u, 2.2f * u, -5.6f * u, 1.3f * u)
            quadraticTo(-4.2f * u, 0.6f * u, -2.8f * u, 2.3f * u)
            lineTo(-1.3f * u, 3.0f * u)
            close()
        }
        // Subtle dark halo outline so the hand stays crisp over the phone border
        drawPath(
            path = handPath,
            color = outlineColor,
            style = Stroke(width = 2.2f * u, join = StrokeJoin.Round, cap = StrokeCap.Round)
        )
        drawPath(path = handPath, color = fillColor)
        // Tiny palm detail lines like in the reference icon
        val detailColor = outlineColor.copy(alpha = outlineColor.alpha * 0.7f)
        drawLine(detailColor, Offset(-0.4f * u, 3.2f * u), Offset(-0.4f * u, 5.8f * u), 0.9f * u, StrokeCap.Round)
        drawLine(detailColor, Offset(1.5f * u, 3.0f * u), Offset(1.5f * u, 5.6f * u), 0.9f * u, StrokeCap.Round)
        drawLine(detailColor, Offset(3.3f * u, 3.2f * u), Offset(3.3f * u, 5.4f * u), 0.9f * u, StrokeCap.Round)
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
    autoNextEnabled: Boolean = false,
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
            if (autoNextEnabled) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable { onNext(nextChapter) }
                        .padding(vertical = 12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Переход: ${nextChapter.displayTitle}",
                        color = subtleColor,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Button(onClick = { onNext(nextChapter) }) {
                    Text("Следующая: ${nextChapter.displayTitle}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Text("Конец доступных глав", color = subtleColor, fontSize = 13.sp)
        }
    }
}

private fun buildTrueBlackColorFilter(thresholdFraction: Float): ColorFilter {
    val t = thresholdFraction.coerceIn(0.04f, 0.25f) * 255f
    val scale = 255f / (255f - t)
    val offset = -t * scale
    val matrix = ColorMatrix(
        floatArrayOf(
            scale, 0f, 0f, 0f, offset,
            0f, scale, 0f, 0f, offset,
            0f, 0f, scale, 0f, offset,
            0f, 0f, 0f, 1f, 0f
        )
    )
    return ColorFilter.colorMatrix(matrix)
}

@Composable
private fun ZoomablePage(
    page: PageItem,
    chapterKey: String,
    frameCacheManager: ReaderFrameCacheManager?,
    isTrueBlack: Boolean,
    colorFilter: ColorFilter?,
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
            chapterKey = chapterKey,
            frameCacheManager = frameCacheManager,
            fillHeight = true,
            isTrueBlack = isTrueBlack,
            colorFilter = colorFilter,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun ReaderPageImage(
    page: PageItem,
    chapterKey: String = "",
    frameCacheManager: ReaderFrameCacheManager? = null,
    fillHeight: Boolean,
    isTrueBlack: Boolean = false,
    colorFilter: ColorFilter? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var retryNonce by remember(page, chapterKey) { mutableIntStateOf(0) }
    var imageFailed by remember(page, chapterKey) { mutableStateOf(false) }
    var lastErrorDetail by remember(page, chapterKey) { mutableStateOf<String?>(null) }
    val cacheVersion by (frameCacheManager?.cacheVersion?.collectAsState() ?: remember { mutableStateOf(0L) })

    val localFile = remember(page, chapterKey, retryNonce, cacheVersion) {
        when {
            !page.localPath.isNullOrBlank() -> File(page.localPath).takeIf { it.exists() && it.length() > 0L }
            chapterKey.isNotBlank() -> frameCacheManager?.getCachedPageFile(chapterKey, page.index)
            else -> null
        }
    }

    // Detect ultra-tall webtoon strips (e.g. Solo Leveling 800x12000px) that exceed Android GL_MAX_TEXTURE_SIZE (4096px)
    var tallTiles by remember(localFile?.absolutePath, fillHeight) { mutableStateOf<List<ImageBitmap>?>(null) }
    var tallDecodeAttempted by remember(localFile?.absolutePath, fillHeight) { mutableStateOf(false) }

    LaunchedEffect(localFile?.absolutePath, fillHeight) {
        if (fillHeight || localFile == null) {
            tallTiles = null
            tallDecodeAttempted = false
            return@LaunchedEffect
        }
        val decoded = withContext(Dispatchers.IO) {
            decodeTallStripTilesIfNeeded(localFile)
        }
        tallTiles = decoded
        tallDecodeAttempted = true
    }

    if (!fillHeight && tallTiles != null && tallTiles!!.isNotEmpty()) {
        Column(modifier = modifier.fillMaxWidth()) {
            tallTiles!!.forEachIndexed { idx, tile ->
                Image(
                    bitmap = tile,
                    contentDescription = if (idx == 0) "Страница ${page.index + 1}" else null,
                    contentScale = ContentScale.FillWidth,
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        return
    }

    val request = remember(page, localFile, retryNonce, fillHeight) {
        val dataSource: Any = localFile ?: page.imageUrl
        val builder = ImageRequest.Builder(context)
            .data(dataSource)
            .allowHardware(fillHeight) // Disable hardware bitmaps in vertical webtoon mode so tall strips never fail GPU upload
            .crossfade(false)
        if (retryNonce > 0) {
            builder.memoryCachePolicy(coil.request.CachePolicy.DISABLED)
            builder.diskCachePolicy(coil.request.CachePolicy.WRITE_ONLY)
            builder.setParameter("retry", retryNonce)
        }
        if (!page.referer.isNullOrBlank() && dataSource is String) {
            builder.addHeader("Referer", page.referer)
        }
        if (page.fallbackUrls.isNotEmpty() && dataSource is String) {
            builder.addHeader(NetworkConstants.HEADER_FALLBACK_URLS, page.fallbackUrls.joinToString("|"))
        }
        builder.build()
    }

    SubcomposeAsyncImage(
        model = request,
        contentDescription = "Страница ${page.index + 1}",
        contentScale = if (fillHeight) ContentScale.Fit else ContentScale.FillWidth,
        colorFilter = colorFilter,
        onSuccess = {
            imageFailed = false
            lastErrorDetail = null
        },
        onError = { state ->
            imageFailed = true
            val t = state.result.throwable
            val host = runCatching { Uri.parse(page.imageUrl).host }.getOrNull().orEmpty()
            val rawMsg = (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName).take(75)
            lastErrorDetail = if (host.isNotBlank()) "$rawMsg • $host" else rawMsg
        },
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
                    .height(210.dp)
                    .padding(16.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isTrueBlack) Color.Black else Color(0xFF1A1D26),
                        RoundedCornerShape(10.dp)
                    )
                    .clickable {
                        imageFailed = false
                        lastErrorDetail = null
                        retryNonce++
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = "Не удалось загрузить стр. ${page.index + 1}",
                        color = Color.LightGray,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    if (!lastErrorDetail.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = lastErrorDetail!!,
                            color = Color.Gray,
                            fontSize = 10.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Нажмите, чтобы повторить",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    )
}

/**
 * Splits ultra-tall webtoon images (height > 3600px) into <= 2048px vertical tiles using
 * BitmapRegionDecoder so they render crisply without exceeding Android's GPU texture limit.
 * Returns null for normal-height images or formats unsupported by BitmapRegionDecoder.
 */
@Suppress("DEPRECATION")
private fun decodeTallStripTilesIfNeeded(file: File): List<ImageBitmap>? {
    if (!file.exists() || file.length() < 64L) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 3600) return null

    var sampleSize = 1
    while (w / sampleSize > 2048) {
        sampleSize *= 2
    }

    val decoder = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(file.absolutePath)
        } else {
            BitmapRegionDecoder.newInstance(file.absolutePath, false)
        }
    } catch (_: Throwable) {
        null
    } ?: return null

    return try {
        val tiles = mutableListOf<ImageBitmap>()
        val tileStep = 2048 * sampleSize
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var top = 0
        while (top < h) {
            val bottom = minOf(top + tileStep, h)
            val bmp = decoder.decodeRegion(Rect(0, top, w, bottom), opts)
            if (bmp != null) {
                tiles.add(bmp.asImageBitmap())
            }
            top = bottom
        }
        tiles.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { decoder.recycle() }
    }
}
