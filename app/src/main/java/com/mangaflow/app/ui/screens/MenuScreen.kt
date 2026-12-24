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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.BuildConfig
import com.mangaflow.app.data.local.SourceAuthState
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.ReaderMode
import com.mangaflow.app.data.model.SourceInfo
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.data.update.AppUpdateManager
import com.mangaflow.app.data.update.UpdateUiState
import com.mangaflow.app.ui.components.CompactChip
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

@Composable
fun MenuScreen(
    repository: MangaRepository,
    updateManager: AppUpdateManager,
    activeRefreshRateHz: Float,
    onOpenWebLogin: (sourceId: String) -> Unit
) {
    val enabledSources by repository.preferences.enabledSources.collectAsState()
    val selectedLanguage by repository.preferences.selectedLanguage.collectAsState()
    val readerMode by repository.preferences.readerMode.collectAsState()
    val offlineOnly by repository.preferences.offlineOnlyMode.collectAsState()
    val darkTheme by repository.preferences.darkTheme.collectAsState()
    val highRefreshRate by repository.preferences.highRefreshRate.collectAsState()
    val githubRepo by repository.preferences.githubRepo.collectAsState()
    val autoCheckUpdates by repository.preferences.autoCheckUpdates.collectAsState()
    val updateState by updateManager.state.collectAsState()
    val authStates by repository.preferences.authStates.collectAsState()

    val mangaSources = remember { repository.sourceRegistry.getInfoByType(ContentType.MANGA) }
    val ranobeSources = remember { repository.sourceRegistry.getInfoByType(ContentType.RANOBE) }
    val scope = rememberCoroutineScope()

    var showRepoDialog by remember { mutableStateOf(false) }
    var repoInput by remember { mutableStateOf("") }
    var repoError by remember { mutableStateOf<String?>(null) }

    var loginDialogSource by remember { mutableStateOf<SourceInfo?>(null) }
    var loginUsername by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }
    var loginToken by remember { mutableStateOf("") }
    var loginError by remember { mutableStateOf<String?>(null) }
    var loginBusy by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactTopBar(title = "Меню и источники")

        LazyColumn(
            contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Text(
                    text = "Сайты манги (${mangaSources.count { it.id in enabledSources }}/${mangaSources.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                Text(
                    text = "Отметьте галочками нужные сайты. Работают без входа, при желании можно подключить аккаунт.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            items(mangaSources, key = { it.id }) { src ->
                SourceMenuCard(
                    src = src,
                    checked = src.id in enabledSources,
                    auth = authStates[src.id],
                    onToggle = { repository.preferences.setSourceEnabled(src.id, it) },
                    onLoginClick = {
                        loginUsername = ""
                        loginPassword = ""
                        loginToken = ""
                        loginError = null
                        loginDialogSource = src
                    },
                    onLogoutClick = { repository.logoutSource(src.id) }
                )
            }

            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Сайты ранобэ (${ranobeSources.count { it.id in enabledSources }}/${ranobeSources.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            items(ranobeSources, key = { it.id }) { src ->
                SourceMenuCard(
                    src = src,
                    checked = src.id in enabledSources,
                    auth = authStates[src.id],
                    onToggle = { repository.preferences.setSourceEnabled(src.id, it) },
                    onLoginClick = {
                        loginUsername = ""
                        loginPassword = ""
                        loginToken = ""
                        loginError = null
                        loginDialogSource = src
                    },
                    onLogoutClick = { repository.logoutSource(src.id) }
                )
            }

            item {
                Spacer(Modifier.height(4.dp))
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

            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Онлайн-обновления (GitHub)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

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
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "Версия v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "GitHub: $githubRepo",
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    repoInput = githubRepo
                                    repoError = null
                                    showRepoDialog = true
                                }
                            ) {
                                Text("Изменить", fontSize = 12.sp)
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
                                Text("Проверяем релизы...", fontSize = 13.sp)
                            } else {
                                Text("Проверить обновления", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRepoDialog) {
        AlertDialog(
            onDismissRequest = { showRepoDialog = false },
            title = { Text("GitHub-репозиторий обновлений") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Укажите репозиторий в формате owner/repo или ссылку https://github.com/owner/repo. Приложение будет брать APK из GitHub Releases.",
                        fontSize = 12.5.sp
                    )
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = {
                            repoInput = it
                            repoError = null
                        },
                        label = { Text("owner/repo") },
                        placeholder = { Text("username/KomaDrift") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!repoError.isNullOrBlank()) {
                        Text(repoError!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val normalized = AppUpdateManager.normalizeRepoSlug(repoInput)
                    if (normalized == null) {
                        repoError = "Введите корректный формат owner/repo"
                    } else {
                        repository.preferences.setGithubRepo(normalized)
                        showRepoDialog = false
                    }
                }) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRepoDialog = false }) { Text("Отмена") }
            }
        )
    }

    loginDialogSource?.let { src ->
        AlertDialog(
            onDismissRequest = { if (!loginBusy) loginDialogSource = null },
            title = { Text("Вход: ${src.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Войдите через встроенный браузер (поддерживает 2FA и OAuth, cookies сохраняются автоматически).",
                        fontSize = 13.sp
                    )

                    Button(
                        onClick = {
                            loginDialogSource = null
                            onOpenWebLogin(src.id)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Открыть вход (${src.name})")
                    }

                    if (src.supportsDirectLogin) {
                        Text("Или вход по логину/паролю:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = loginUsername,
                            onValueChange = { loginUsername = it },
                            label = { Text("Логин / Email") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = loginPassword,
                            onValueChange = { loginPassword = it },
                            label = { Text("Пароль") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            enabled = !loginBusy && loginUsername.isNotBlank() && loginPassword.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    loginBusy = true
                                    loginError = null
                                    val res = repository.directLogin(src.id, loginUsername.trim(), loginPassword)
                                    loginBusy = false
                                    if (res.isSuccess) {
                                        loginDialogSource = null
                                    } else {
                                        loginError = res.exceptionOrNull()?.message ?: "Ошибка входа"
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (loginBusy) "Входим..." else "Войти по паролю")
                        }
                    }

                    if (src.supportsTokenAuth) {
                        Text("Или Bearer-токен вручную:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = loginToken,
                            onValueChange = { loginToken = it },
                            label = { Text("Bearer Token") },
                            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            enabled = loginToken.isNotBlank(),
                            onClick = {
                                repository.saveTokenLogin(src.id, loginToken, "Токен ${src.name}")
                                loginDialogSource = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Сохранить токен")
                        }
                    }

                    if (!loginError.isNullOrBlank()) {
                        Text(loginError!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { loginDialogSource = null }) { Text("Закрыть") }
            }
        )
    }
}

@Composable
private fun SourceMenuCard(
    src: SourceInfo,
    checked: Boolean,
    auth: SourceAuthState?,
    onToggle: (Boolean) -> Unit,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit
) {
    val loggedIn = auth?.isLoggedIn == true
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(!checked) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = onToggle
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = src.name,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(6.dp))
                        SmallBadge(
                            text = src.languageLabel,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        if (src.isAdult) {
                            Spacer(Modifier.width(4.dp))
                            SmallBadge(
                                text = "18+",
                                containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                contentColor = Color.White
                            )
                        }
                    }
                    Text(
                        text = src.description,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (loggedIn) Icons.Rounded.VerifiedUser else Icons.Rounded.Public,
                        contentDescription = null,
                        tint = if (loggedIn) MintSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (loggedIn) {
                            auth?.username?.takeIf { it.isNotBlank() } ?: "Аккаунт подключён"
                        } else {
                            "Гость"
                        },
                        fontSize = 11.5.sp,
                        color = if (loggedIn) MintSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (loggedIn) {
                    OutlinedButton(
                        onClick = onLogoutClick,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Выйти", fontSize = 11.5.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = onLoginClick,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Войти", fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}
