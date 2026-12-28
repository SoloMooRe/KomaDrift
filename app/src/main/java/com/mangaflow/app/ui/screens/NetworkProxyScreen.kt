package com.mangaflow.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.local.DohProvider
import com.mangaflow.app.data.local.ProxyConfig
import com.mangaflow.app.data.local.ProxyProtocol
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.network.NetworkModule
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkProxyScreen(
    repository: MangaRepository,
    networkModule: NetworkModule,
    onBack: () -> Unit
) {
    val savedConfig by repository.preferences.proxyConfig.collectAsState()
    val dohProvider by repository.preferences.dohProvider.collectAsState()
    val safeBottom = LocalSystemBarSafeInsets.current.bottom
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val mangaSources = remember { repository.sourceRegistry.getInfoByType(ContentType.MANGA) }
    val ranobeSources = remember { repository.sourceRegistry.getInfoByType(ContentType.RANOBE) }
    val allSources = remember(mangaSources, ranobeSources) { mangaSources + ranobeSources }

    var enabled by remember(savedConfig) { mutableStateOf(savedConfig.enabled) }
    var protocol by remember(savedConfig) { mutableStateOf(savedConfig.protocol) }
    var hostText by remember(savedConfig) { mutableStateOf(savedConfig.host) }
    var portText by remember(savedConfig) { mutableStateOf(savedConfig.port.toString()) }
    var userText by remember(savedConfig) { mutableStateOf(savedConfig.username) }
    var passText by remember(savedConfig) { mutableStateOf(savedConfig.password) }
    var proxiedIds by remember(savedConfig) { mutableStateOf(savedConfig.proxiedSourceIds) }
    var proxyGithub by remember(savedConfig) { mutableStateOf(savedConfig.proxyGithubUpdates) }

    var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun buildCurrentConfig(): ProxyConfig {
        return ProxyConfig(
            enabled = enabled,
            protocol = protocol,
            host = hostText.trim(),
            port = portText.trim().toIntOrNull()?.coerceIn(1, 65535) ?: 8080,
            username = userText.trim(),
            password = passText,
            proxiedSourceIds = proxiedIds,
            proxyGithubUpdates = proxyGithub
        )
    }

    fun persistConfig(cfg: ProxyConfig, showSavedMsg: Boolean = false) {
        repository.preferences.saveProxyConfig(cfg)
        networkModule.onNetworkSettingsChanged()
        repository.clearCatalogCache(ContentType.MANGA)
        repository.clearCatalogCache(ContentType.RANOBE)
        if (showSavedMsg) {
            statusBanner = true to "Настройки прокси сохранены и применены"
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactTopBar(
            title = "Сеть и прокси",
            leading = {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                }
            }
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 18.dp + safeBottom),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Usage tip for v2RayTun / split routing
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Для раздельной работы с v2RayTun: добавьте KomaDrift в исключения VPN (или выключите VPN), укажите ваш HTTP / SOCKS5 прокси ниже и отметьте галочками нужные сайты — они пойдут через прокси, а остальные напрямую.",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(11.dp)
                    )
                }
            }

            // Proxy Server Configuration Card
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VpnKey,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Прокси по сайтам", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (enabled) "Активен (${proxiedIds.size} сайтов)" else "Отключён",
                                        fontSize = 12.sp,
                                        color = if (enabled) MintSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    enabled = checked
                                    persistConfig(buildCurrentConfig().copy(enabled = checked))
                                }
                            )
                        }

                        // Protocol selector + quick paste button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ProxyProtocol.entries.forEach { proto ->
                                    CompactChip(
                                        label = proto.label,
                                        selected = protocol == proto,
                                        onClick = { protocol = proto }
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    val clipText = clipboard.getText()?.text.orEmpty()
                                    val parsed = ProxyConfig.parseProxyString(clipText, buildCurrentConfig())
                                    if (parsed != null) {
                                        protocol = parsed.protocol
                                        hostText = parsed.host
                                        portText = parsed.port.toString()
                                        userText = parsed.username
                                        passText = parsed.password
                                        statusBanner = true to "Прокси распознан из буфера (${parsed.protocol.label} ${parsed.host}:${parsed.port})"
                                    } else {
                                        statusBanner = false to "В буфере не найдена строка прокси (форматы: http://user:pass@ip:port, ip:port:user:pass, ip:port)"
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text("Вставить", fontSize = 12.sp)
                            }
                        }

                        // Host + Port row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = hostText,
                                onValueChange = { hostText = it },
                                label = { Text("Хост / IP", fontSize = 12.sp) },
                                placeholder = { Text("127.0.0.1 или IP", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = portText,
                                onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                                label = { Text("Порт", fontSize = 12.sp) },
                                placeholder = { Text("8080", fontSize = 12.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Optional Login + Password row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = userText,
                                onValueChange = { userText = it },
                                label = { Text("Логин (опц.)", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = passText,
                                onValueChange = { passText = it },
                                label = { Text("Пароль (опц.)", fontSize = 12.sp) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Save & Test buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val cfg = buildCurrentConfig()
                                    if (!cfg.isValid) {
                                        statusBanner = false to "Укажите хост и корректный порт (1–65535)"
                                    } else {
                                        persistConfig(cfg, showSavedMsg = true)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Сохранить", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                enabled = !testing,
                                onClick = {
                                    val cfg = buildCurrentConfig()
                                    if (!cfg.isValid) {
                                        statusBanner = false to "Сначала укажите хост и порт прокси"
                                        return@OutlinedButton
                                    }
                                    testing = true
                                    statusBanner = null
                                    scope.launch {
                                        val res = networkModule.testProxyConnection(cfg)
                                        testing = false
                                        statusBanner = res.fold(
                                            onSuccess = { true to it },
                                            onFailure = { false to (it.message ?: "Ошибка подключения") }
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (testing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Проверка...", fontSize = 12.5.sp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.NetworkCheck,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text("Проверить", fontSize = 13.sp)
                                }
                            }
                        }

                        statusBanner?.let { (ok, msg) ->
                            Surface(
                                color = if (ok) MintSuccess.copy(alpha = 0.14f) else Color(0xFFE53935).copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (ok) MintSuccess else Color(0xFFFF5252),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = msg,
                                        fontSize = 12.sp,
                                        color = if (ok) MintSuccess else Color(0xFFFF5252)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Per-site Proxy Routing Header + Quick Presets
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Сайты через прокси (${proxiedIds.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactChip(
                            label = "Зарубежные (EN)",
                            selected = false,
                            onClick = {
                                val enIds = allSources.filter { MangaLanguage.EN in it.languages }.map { it.id }.toSet()
                                proxiedIds = enIds
                                persistConfig(buildCurrentConfig().copy(proxiedSourceIds = enIds))
                            }
                        )
                        CompactChip(
                            label = "Все RU",
                            selected = false,
                            onClick = {
                                val ruIds = allSources.filter { MangaLanguage.RU in it.languages }.map { it.id }.toSet()
                                proxiedIds = ruIds
                                persistConfig(buildCurrentConfig().copy(proxiedSourceIds = ruIds))
                            }
                        )
                        CompactChip(
                            label = "Все сайты",
                            selected = false,
                            onClick = {
                                val all = allSources.map { it.id }.toSet()
                                proxiedIds = all
                                persistConfig(buildCurrentConfig().copy(proxiedSourceIds = all))
                            }
                        )
                        CompactChip(
                            label = "Снять все",
                            selected = false,
                            onClick = {
                                proxiedIds = emptySet()
                                persistConfig(buildCurrentConfig().copy(proxiedSourceIds = emptySet()))
                            }
                        )
                    }
                }
            }

            // GitHub OTA updates via proxy toggle
            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !proxyGithub
                                proxyGithub = next
                                persistConfig(buildCurrentConfig().copy(proxyGithubUpdates = next))
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = proxyGithub,
                            onCheckedChange = { checked ->
                                proxyGithub = checked
                                persistConfig(buildCurrentConfig().copy(proxyGithubUpdates = checked))
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Обновления KomaDrift (GitHub)", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = "Скачивание релизов с github.com через прокси",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Per-site checkboxes
            items(allSources, key = { it.id }) { source ->
                val checked = source.id in proxiedIds
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = if (checked) proxiedIds - source.id else proxiedIds + source.id
                                proxiedIds = next
                                persistConfig(buildCurrentConfig().copy(proxiedSourceIds = next))
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                val next = if (isChecked) proxiedIds + source.id else proxiedIds - source.id
                                proxiedIds = next
                                persistConfig(buildCurrentConfig().copy(proxiedSourceIds = next))
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = source.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                SmallBadge(
                                    text = if (MangaLanguage.RU in source.languages) "RU" else "EN",
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                if (source.contentType == ContentType.RANOBE) {
                                    SmallBadge(
                                        text = "Ранобэ",
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                            Text(
                                text = source.baseUrl.removePrefix("https://"),
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // DoH (DNS-over-HTTPS) section
            item {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("DNS-over-HTTPS (DoH)", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "Защищённое разрешение доменов для прямых подключений",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DohProvider.entries.forEach { provider ->
                                CompactChip(
                                    label = provider.label,
                                    selected = dohProvider == provider,
                                    onClick = {
                                        repository.preferences.setDohProvider(provider)
                                        networkModule.onNetworkSettingsChanged()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
