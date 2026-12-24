package com.mangaflow.app

import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.data.update.AppUpdateManager
import com.mangaflow.app.ui.components.AppUpdateDialogHost
import com.mangaflow.app.ui.screens.AccountsScreen
import com.mangaflow.app.ui.screens.CatalogScreen
import com.mangaflow.app.ui.screens.DownloadsScreen
import com.mangaflow.app.ui.screens.LibraryScreen
import com.mangaflow.app.ui.screens.MangaDetailsScreen
import com.mangaflow.app.ui.screens.MenuScreen
import com.mangaflow.app.ui.screens.ReaderScreen
import com.mangaflow.app.ui.screens.SourcesScreen
import com.mangaflow.app.ui.screens.WebLoginScreen
import com.mangaflow.app.ui.theme.MangaFlowTheme

class MainActivity : ComponentActivity() {
    private var activeRefreshRateHz by mutableFloatStateOf(60f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // True edge-to-edge + display cutout support for tall displays (2436x1080, 3168x1440, 20:9/21:9)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        val container = (application as MangaFlowApp).container
        val repository = container.repository
        val updateManager = container.updateManager
        applyDisplayRefreshRate(repository.preferences.highRefreshRate.value)

        setContent {
            val darkTheme by repository.preferences.darkTheme.collectAsState()
            val highRefresh by repository.preferences.highRefreshRate.collectAsState()
            val autoCheckUpdates by repository.preferences.autoCheckUpdates.collectAsState()
            val offlineOnly by repository.preferences.offlineOnlyMode.collectAsState()

            LaunchedEffect(darkTheme) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }

            LaunchedEffect(highRefresh) {
                applyDisplayRefreshRate(highRefresh)
            }

            LaunchedEffect(Unit) {
                if (autoCheckUpdates && !offlineOnly) {
                    updateManager.checkForUpdates(silentIfUpToDate = true)
                }
            }

            MangaFlowTheme(darkTheme = darkTheme) {
                MangaFlowRoot(
                    repository = repository,
                    updateManager = updateManager,
                    activeRefreshRateHz = activeRefreshRateHz
                )
                AppUpdateDialogHost(updateManager = updateManager)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyDisplayRefreshRate(enableHighHz: Boolean) {
        try {
            val currentDisplay: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display ?: windowManager.defaultDisplay
            } else {
                windowManager.defaultDisplay
            } ?: return

            val currentMode = currentDisplay.mode
            val sameSizeModes = currentDisplay.supportedModes.filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }

            val chosenMode = if (enableHighHz) {
                sameSizeModes.maxByOrNull { it.refreshRate } ?: currentMode
            } else {
                sameSizeModes.minByOrNull { kotlin.math.abs(it.refreshRate - 60f) } ?: currentMode
            }

            val params = window.attributes
            params.preferredDisplayModeId = chosenMode.modeId
            params.preferredRefreshRate = chosenMode.refreshRate
            window.attributes = params
            activeRefreshRateHz = chosenMode.refreshRate
        } catch (_: Throwable) {
            activeRefreshRateHz = 60f
        }
    }
}

private enum class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    CATALOG("catalog", "Каталог", Icons.Rounded.Explore),
    RANOBE("ranobe", "Ранобэ", Icons.AutoMirrored.Rounded.MenuBook),
    LIBRARY("library", "Библиотека", Icons.Rounded.CollectionsBookmark),
    DOWNLOADS("downloads", "Загрузки", Icons.Rounded.DownloadForOffline),
    MENU("menu", "Меню", Icons.Rounded.Tune)
}

@Composable
private fun MangaFlowRoot(
    repository: MangaRepository,
    updateManager: AppUpdateManager,
    activeRefreshRateHz: Float
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = BottomTab.entries.any { it.route == currentRoute }

    fun openManga(mangaKey: String) {
        navController.navigate("details/${Uri.encode(mangaKey)}")
    }

    fun openReader(mangaKey: String, chapterId: String) {
        navController.navigate("reader/${Uri.encode(mangaKey)}/${Uri.encode(chapterId)}")
    }

    fun openWebLogin(sourceId: String) {
        navController.navigate("weblogin/${Uri.encode(sourceId)}")
    }

    fun openSources() {
        navController.navigate("sources")
    }

    fun openAccounts() {
        navController.navigate("accounts")
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                CompactBottomBar(
                    currentRoute = currentRoute,
                    onSelect = { tab ->
                        if (currentRoute != tab.route) {
                            navController.navigate(tab.route) {
                                popUpTo(BottomTab.CATALOG.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BottomTab.CATALOG.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(BottomTab.CATALOG.route) {
                CatalogScreen(
                    repository = repository,
                    contentType = ContentType.MANGA,
                    onOpenManga = ::openManga
                )
            }
            composable(BottomTab.RANOBE.route) {
                CatalogScreen(
                    repository = repository,
                    contentType = ContentType.RANOBE,
                    onOpenManga = ::openManga
                )
            }
            composable(BottomTab.LIBRARY.route) {
                LibraryScreen(
                    repository = repository,
                    onOpenManga = ::openManga
                )
            }
            composable(BottomTab.DOWNLOADS.route) {
                DownloadsScreen(
                    repository = repository,
                    onOpenReader = ::openReader,
                    onOpenManga = ::openManga
                )
            }
            composable(BottomTab.MENU.route) {
                MenuScreen(
                    repository = repository,
                    updateManager = updateManager,
                    activeRefreshRateHz = activeRefreshRateHz,
                    onOpenSources = ::openSources,
                    onOpenAccounts = ::openAccounts
                )
            }
            composable("sources") {
                SourcesScreen(
                    repository = repository,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("accounts") {
                AccountsScreen(
                    repository = repository,
                    onBack = { navController.popBackStack() },
                    onOpenWebLogin = ::openWebLogin
                )
            }
            composable(
                route = "details/{mangaKey}",
                arguments = listOf(navArgument("mangaKey") { type = NavType.StringType })
            ) { entry ->
                val mangaKey = Uri.decode(entry.arguments?.getString("mangaKey").orEmpty())
                MangaDetailsScreen(
                    mangaKey = mangaKey,
                    repository = repository,
                    onBack = { navController.popBackStack() },
                    onOpenReader = ::openReader
                )
            }
            composable(
                route = "reader/{mangaKey}/{chapterId}",
                arguments = listOf(
                    navArgument("mangaKey") { type = NavType.StringType },
                    navArgument("chapterId") { type = NavType.StringType }
                )
            ) { entry ->
                val mangaKey = Uri.decode(entry.arguments?.getString("mangaKey").orEmpty())
                val chapterId = Uri.decode(entry.arguments?.getString("chapterId").orEmpty())
                ReaderScreen(
                    mangaKey = mangaKey,
                    initialChapterId = chapterId,
                    repository = repository,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                route = "weblogin/{sourceId}",
                arguments = listOf(navArgument("sourceId") { type = NavType.StringType })
            ) { entry ->
                val sourceId = Uri.decode(entry.arguments?.getString("sourceId").orEmpty())
                WebLoginScreen(
                    sourceId = sourceId,
                    repository = repository,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

@Composable
private fun CompactBottomBar(
    currentRoute: String?,
    onSelect: (BottomTab) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomTab.entries.forEach { tab ->
                    val selected = currentRoute == tab.route
                    val contentColor = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(tab) }
                            .padding(vertical = 4.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
                                )
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = contentColor,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Text(
                            text = tab.label,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
