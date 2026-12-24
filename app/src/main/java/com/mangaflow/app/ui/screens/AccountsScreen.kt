package com.mangaflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaflow.app.data.local.SourceAuthState
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.SourceInfo
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.components.SmallBadge
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import com.mangaflow.app.ui.theme.MintSuccess
import kotlinx.coroutines.launch

@Composable
fun AccountsScreen(
    repository: MangaRepository,
    onBack: () -> Unit,
    onOpenWebLogin: (sourceId: String) -> Unit
) {
    val authStates by repository.preferences.authStates.collectAsState()
    val mangaSources = remember { repository.sourceRegistry.getInfoByType(ContentType.MANGA) }
    val ranobeSources = remember { repository.sourceRegistry.getInfoByType(ContentType.RANOBE) }
    val scope = rememberCoroutineScope()

    var loginDialogSource by remember { mutableStateOf<SourceInfo?>(null) }
    var loginUsername by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }
    var loginToken by remember { mutableStateOf("") }
    var loginError by remember { mutableStateOf<String?>(null) }
    var loginBusy by remember { mutableStateOf(false) }
    val safeBottom = LocalSystemBarSafeInsets.current.bottom

    Column(modifier = Modifier.fillMaxSize()) {
        CompactTopBar(
            title = "Аккаунты и вход на сайты",
            leading = {
                IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", modifier = Modifier.size(20.dp))
                }
            }
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp + safeBottom),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Text(
                    text = "Все сайты работают без входа (гость). Подключите аккаунт, чтобы открывать купленные главы, 18+ разделы или личные закладки.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            item {
                Text(
                    text = "Сайты манги",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                )
            }

            items(mangaSources, key = { it.id }) { src ->
                AccountRowCard(
                    src = src,
                    auth = authStates[src.id],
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
                    text = "Сайты ранобэ",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                )
            }

            items(ranobeSources, key = { it.id }) { src ->
                AccountRowCard(
                    src = src,
                    auth = authStates[src.id],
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
        }
    }

    loginDialogSource?.let { src ->
        AlertDialog(
            onDismissRequest = { if (!loginBusy) loginDialogSource = null },
            title = { Text("Вход: ${src.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Войдите через встроенный браузер (поддерживает 2FA и OAuth). После успешного входа на сайте нажмите «Готово».",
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
private fun AccountRowCard(
    src: SourceInfo,
    auth: SourceAuthState?,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit
) {
    val loggedIn = auth?.isLoggedIn == true
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(src.name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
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
                Spacer(Modifier.height(3.dp))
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
                            "Гость (вход не выполнен)"
                        },
                        fontSize = 12.sp,
                        color = if (loggedIn) MintSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (loggedIn) {
                val logoutRed = Color(0xFFFF4D67)
                OutlinedButton(
                    onClick = onLogoutClick,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = logoutRed),
                    border = BorderStroke(1.dp, logoutRed.copy(alpha = 0.85f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Выйти", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            } else {
                OutlinedButton(
                    onClick = onLoginClick,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Войти", fontSize = 12.sp)
                }
            }
        }
    }
}
