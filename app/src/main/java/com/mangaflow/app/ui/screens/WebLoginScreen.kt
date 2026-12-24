package com.mangaflow.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mangaflow.app.data.network.NetworkConstants
import com.mangaflow.app.data.repository.MangaRepository

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebLoginScreen(
    sourceId: String,
    repository: MangaRepository,
    onBack: () -> Unit
) {
    val sourceInfo = remember(sourceId) { repository.sourceRegistry.getById(sourceId)?.info }
    var progress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun saveSessionAndExit() {
        CookieManager.getInstance().flush()
        val wv = webViewRef
        if (wv != null) {
            // Try to grab SPA access token if present in localStorage (used by MangaLib / ReManga)
            val js = """
                (function() {
                    try {
                        var keys = ['auth', 'token', 'access_token', 'auth_token'];
                        for (var i = 0; i < keys.length; i++) {
                            var v = localStorage.getItem(keys[i]);
                            if (!v) continue;
                            if (v.startsWith('{')) {
                                var parsed = JSON.parse(v);
                                if (parsed && parsed.token && parsed.token.access_token) return parsed.token.access_token;
                                if (parsed && parsed.access_token) return parsed.access_token;
                            } else if (v.length > 20) {
                                return v.replace(/^"|"$/g, '');
                            }
                        }
                    } catch (e) {}
                    return '';
                })();
            """.trimIndent()
            wv.evaluateJavascript(js) { raw ->
                val token = raw?.trim()?.removeSurrounding("\"")?.takeIf { it != "null" }.orEmpty()
                repository.markWebViewLoggedIn(
                    sourceId = sourceId,
                    label = "Аккаунт (${sourceInfo?.name ?: sourceId})",
                    extractedToken = token
                )
                onBack()
            }
        } else {
            repository.markWebViewLoggedIn(sourceId, "Аккаунт (${sourceInfo?.name ?: sourceId})")
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Вход: ${sourceInfo?.name ?: sourceId}") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    Button(
                        onClick = { saveSessionAndExit() },
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null)
                        Text(" Готово")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.userAgentString = NetworkConstants.USER_AGENT
                        webViewClient = WebViewClient()
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        loadUrl(sourceInfo?.loginUrl ?: "https://mangalib.me")
                        webViewRef = this
                    }
                }
            )
        }
    }
}
