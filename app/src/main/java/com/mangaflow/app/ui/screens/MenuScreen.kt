package com.mangaflow.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.BuildConfig
import com.mangaflow.app.data.local.AppCacheCleaner
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.ReaderMode
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.data.update.AppUpdateManager
import com.mangaflow.app.data.update.UpdateUiState
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactTopBar
import kotlinx.coroutines.launch

@Composable
fun MenuScreen(
    repository: MangaRepository,
    updateManager: AppUpdateManager,
    activeRefreshRateHz: Float,
    onOpenSources: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenNetworkProxy: () -> Unit
) {
    val enabledSources by repository.preferences.enabledSources.collectAsState()
    val proxyConfig by repository.preferences.proxyConfig.collectAsState()
    val dohProvider by repository.preferences.dohProvider.collectAsState()
    val selectedLanguage by repository.preferences.selectedLanguage.collectAsState()
    val readerMode by repository.preferences.readerMode.collectAsState()
    val offlineOnly by repository.preferences.offlineOnlyMode.collectAsState()
    val autoDownloadOnRead by repository.preferences.autoDownloadOnRead.collectAsState()
    val autoDownloadOnWifi by repository.preferences.autoDownloadOnWifi.collectAsState()
    val autoDownloadOnMobile by repository.preferences.autoDownloadOnMobile.collectAsState()
    val darkTheme by repository.preferences.darkTheme.collectAsState()
    val highRefreshRate by repository.preferences.highRefreshRate.collectAsState()
    val autoCheckUpdates by repository.preferences.autoCheckUpdates.collectAsState()
    val updateState by updateManager.state.collectAsState()
    val authStates by repository.preferences.authStates.collectAsState()

    val mangaSources = remember { repository.sourceRegistry.getInfoByType(ContentType.MANGA) }
    val ranobeSources = remember { repository.sourceRegistry.getInfoByType(ContentType.RANOBE) }
    val totalSourcesCount = mangaSources.size + ranobeSources.size
    val enabledMangaCount = mangaSources.count { it.id in enabledSources }
    val enabledRanobeCount = ranobeSources.count { it.id in enabledSources }
    val loggedInCount = remember(authStates) { authStates.values.count { it.isLoggedIn } }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var cacheSizeBytes by remember { mutableLongStateOf(-1L) }
    var clearingCache by remember { mutableStateOf(false) }
    var cacheStatusMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        cacheSizeBytes = AppCacheCleaner.calculateCacheSizeBytes(context)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactTopBar(title = "Меню и настройки")

        LazyColumn(
            contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. APP SETTINGS AT THE TOP
            item {
                Text(
                    text = "Настройки приложения",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Язык манги", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MangaLanguage.entries.forEach { lang ->
                                    CompactChip(
                                        label = lang.labelRu,
                                        selected = selectedLanguage == lang,
                                        onClick = { repository.preferences.setLanguage(lang) }
                                    )
                                }
                            }
                        }

                        Column {
                            Text("Режим читалки манги", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Высокая частота (120 Гц)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "Текущий экран: ${activeRefreshRateHz.toInt()} Гц",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = highRefreshRate,
                                onCheckedChange = { repository.preferences.setHighRefreshRate(it) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Оффлайн-режим", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "Читать только скачанные главы без сети",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = offlineOnly,
                                onCheckedChange = { repository.preferences.setOfflineOnlyMode(it) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.DownloadForOffline, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Автоскачка при чтении", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "Открываемые главы сразу сохраняются в «Загрузки»",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = autoDownloadOnRead,
                                onCheckedChange = { repository.preferences.setAutoDownloadOnRead(it) }
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Автоскачка через сеть",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CompactChip(
                                    label = "Wi-Fi",
                                    selected = autoDownloadOnWifi,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Wifi,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    onClick = { repository.preferences.setAutoDownloadOnWifi(!autoDownloadOnWifi) }
                                )
                                CompactChip(
                                    label = "Мобильная сеть",
                                    selected = autoDownloadOnMobile,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.SignalCellularAlt,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    onClick = { repository.preferences.setAutoDownloadOnMobile(!autoDownloadOnMobile) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.DarkMode, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Тёмная тема", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Switch(
                                checked = darkTheme,
                                onCheckedChange = { repository.preferences.setDarkTheme(it) }
                            )
                        }
                    }
                }
            }

            // 2. SUBMENU: SOURCES CHECKBOXES
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSources)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Выбор сайтов",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Манга: $enabledMangaCount/${mangaSources.size} • Ранобэ: $enabledRanobeCount/${ranobeSources.size}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 3. SUBMENU: NETWORK & PER-SITE PROXY
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenNetworkProxy)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VpnKey,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Сеть и прокси",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            val proxySummary = if (proxyConfig.enabled && proxyConfig.isValid) {
                                "${proxyConfig.protocol.label} • Сайтов через прокси: ${proxyConfig.proxiedSourceIds.size}"
                            } else if (dohProvider.key != "off") {
                                "Прокси выкл. • DoH: ${dohProvider.label}"
                            } else {
                                "Выборочный HTTP/SOCKS5 прокси по сайтам и DoH"
                            }
                            Text(
                                text = proxySummary,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. SUBMENU: ACCOUNTS & SITE LOGINS
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenAccounts)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Аккаунты и вход на сайты",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (loggedInCount > 0) {
                                    "Подключено аккаунтов: $loggedInCount из $totalSourcesCount"
                                } else {
                                    "Вход на сайты (гостевой режим активен)"
                                },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. SAFE CACHE CLEANUP
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CleaningServices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Кэш фреймов и временные файлы",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (cacheSizeBytes < 0L) {
                                        "Подсчёт размера кэша..."
                                    } else {
                                        "Занято: ${AppCacheCleaner.formatBytes(cacheSizeBytes)} • лимит кэша 500 МБ • автоочистка раз в неделю"
                                    },
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            text = "Данные входа в аккаунты, библиотека и скачанные вручную главы не удаляются.",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!cacheStatusMessage.isNullOrBlank()) {
                            Text(
                                text = cacheStatusMessage!!,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        OutlinedButton(
                            enabled = !clearingCache,
                            onClick = {
                                scope.launch {
                                    clearingCache = true
                                    cacheStatusMessage = null
                                    val res = AppCacheCleaner.clearSafeCache(context, repository)
                                    cacheSizeBytes = res.remainingBytes
                                    cacheStatusMessage = if (res.freedBytes > 0L) {
                                        "Кэш очищен — освобождено ${AppCacheCleaner.formatBytes(res.freedBytes)}"
                                    } else {
                                        "Кэш уже чист"
                                    }
                                    clearingCache = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                        ) {
                            if (clearingCache) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Очищаем кэш...", fontSize = 13.sp)
                            } else {
                                Text("Очистить кэш", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // 5. ONLINE UPDATES (BOUND TO SoloMooRe/KomaDrift)
            item {
                val isChecking = updateState is UpdateUiState.Checking
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Онлайн-обновления KomaDrift",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Установлена версия v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Проверять при запуске", fontSize = 13.5.sp)
                            Switch(
                                checked = autoCheckUpdates,
                                onCheckedChange = { repository.preferences.setAutoCheckUpdates(it) }
                            )
                        }

                        Button(
                            enabled = !isChecking,
                            onClick = { scope.launch { updateManager.checkForUpdates(silentIfUpToDate = false) } },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                        ) {
                            if (isChecking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Проверяем обновления...", fontSize = 13.sp)
                            } else {
                                Text("Проверить обновления", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
