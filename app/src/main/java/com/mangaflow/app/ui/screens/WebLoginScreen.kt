package com.mangaflow.app.ui.screens

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.gson.JsonParser
import com.mangaflow.app.data.network.NetworkConstants
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.ui.components.CompactTopBar
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets
import kotlinx.coroutines.launch

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginScreen(
    sourceId: String,
    repository: MangaRepository,
    onBack: () -> Unit
) {
    val source = remember(sourceId) { repository.sourceRegistry.getById(sourceId) }
    val sourceInfo = source?.info
    val scope = rememberCoroutineScope()

    var progress by remember { mutableIntStateOf(0) }
    var containerRef by remember { mutableStateOf<FrameLayout?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var popupWebViewRef by remember { mutableStateOf<WebView?>(null) }
    var verifying by remember { mutableStateOf(false) }
    var errorBanner by remember { mutableStateOf<String?>(null) }

    fun closePopupWindow() {
        val popup = popupWebViewRef ?: return
        popupWebViewRef = null
        containerRef?.removeView(popup)
        runCatching {
            popup.stopLoading()
            popup.destroy()
        }
        CookieManager.getInstance().flush()
        webViewRef?.requestFocus()
    }

    DisposableEffect(Unit) {
        onDispose {
            closePopupWindow()
            webViewRef?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.destroy()
                }
            }
            webViewRef = null
            containerRef = null
        }
    }

    fun configureWebViewSettings(wv: WebView) {
        wv.setBackgroundColor(AndroidColor.WHITE)
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = NetworkConstants.USER_AGENT
        }
    }

    fun createOAuthWebViewClient(): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme?.lowercase().orEmpty()
            if (scheme == "http" || scheme == "https") {
                return false
            }
            // Prevent VK ID / social OAuth app schemes (vk://, vkauthorize://, intent://) from blanking the WebView
            if (scheme == "intent") {
                val raw = uri.toString()
                val fallback = Regex("S\\.browser_fallback_url=([^;]+)").find(raw)?.groupValues?.get(1)
                if (!fallback.isNullOrBlank()) {
                    val decoded = Uri.decode(fallback)
                    if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                        view?.loadUrl(decoded)
                    }
                }
            }
            return true
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            CookieManager.getInstance().flush()
        }
    }

    fun verifyAndSaveSession() {
        val wv = webViewRef ?: return
        verifying = true
        errorBanner = null
        CookieManager.getInstance().flush()

        val js = """
            (function() {
                var result = { token: '', user: '', domLoggedIn: false, url: location.href };
                try {
                    var keys = ['auth', 'token', 'access_token', 'auth_token', 'user', 'persist:auth', 'persist:user'];
                    for (var i = 0; i < keys.length; i++) {
                        var v = localStorage.getItem(keys[i]);
                        if (!v) continue;
                        if (v.startsWith('{')) {
                            var p = JSON.parse(v);
                            if (p && p.token && p.token.access_token) result.token = String(p.token.access_token);
                            else if (p && p.access_token) result.token = String(p.access_token);
                            else if (p && typeof p.token === 'string' && p.token.length > 20) result.token = p.token.replace(/^"|"$/g, '');
                            if (p && p.auth && p.auth.username) result.user = String(p.auth.username);
                            else if (p && p.user && p.user.username) result.user = String(p.user.username);
                            else if (p && p.username) result.user = String(p.username);
                        } else if (v.length > 25 && (keys[i].indexOf('token') >= 0)) {
                            result.token = v.replace(/^"|"$/g, '');
                        }
                    }
                    if (typeof window.current_user_id !== 'undefined' && window.current_user_id) {
                        result.domLoggedIn = true;
                    }
                    var hasLogout = document.querySelector('a[href*="logout"], a[href*="logoff"], a[href*="signout"], a[href*="action=logout"], button[data-logout]') !== null;
                    var hasLoginInput = document.querySelector('input[type="password"]') !== null;
                    if (hasLogout && !hasLoginInput) {
                        result.domLoggedIn = true;
                    }
                } catch (e) {}
                return JSON.stringify(result);
            })();
        """.trimIndent()

        wv.evaluateJavascript(js) { rawJsResult ->
            scope.launch {
                try {
                    val decoded = rawJsResult?.let {
                        try {
                            JsonParser.parseString(it).asString
                        } catch (_: Exception) {
                            ""
                        }
                    }.orEmpty()

                    var token = ""
                    var username = ""
                    var domLoggedIn = false
                    var currentUrl = wv.url.orEmpty()

                    if (decoded.startsWith("{")) {
                        val obj = JsonParser.parseString(decoded).asJsonObject
                        token = obj.get("token")?.asString.orEmpty()
                        username = obj.get("user")?.asString.orEmpty()
                        domLoggedIn = obj.get("domLoggedIn")?.asBoolean == true
                        currentUrl = obj.get("url")?.asString.orEmpty().ifBlank { currentUrl }
                    }

                    val cm = CookieManager.getInstance()
                    val domains = source?.cookieDomains() ?: listOfNotNull(sourceInfo?.baseUrl)
                    val allCookies = domains.mapNotNull { cm.getCookie(it) }.joinToString("; ")
                    val cookieMap = allCookies.split(";")
                        .mapNotNull { part ->
                            val idx = part.indexOf('=')
                            if (idx > 0) part.substring(0, idx).trim() to part.substring(idx + 1).trim() else null
                        }
                        .toMap()

                    // Extract ReManga token directly from cookie if present
                    if (sourceId == "remanga" && token.isBlank()) {
                        token = cookieMap.entries.firstOrNull { (k, v) ->
                            (k.equals("token", ignoreCase = true) || k.equals("access_token", ignoreCase = true)) && v.length > 20
                        }?.value.orEmpty()
                    }

                    val hasRealAuthCookie = when (sourceId) {
                        "mangalib", "hentailib", "slashlib", "ranobelib" ->
                            token.length > 20 || cookieMap.keys.any { k ->
                                k.contains("remember_web", ignoreCase = true) || k.equals("token", ignoreCase = true)
                            }
                        "remanga" ->
                            token.length > 20 || cookieMap.keys.any { k ->
                                k.equals("token", ignoreCase = true) ||
                                    k.equals("access_token", ignoreCase = true) ||
                                    k.equals("user", ignoreCase = true)
                            }
                        "readmanga", "seimanga", "selfmanga", "mintmanga", "librebook", "selflib" ->
                            domLoggedIn || cookieMap.keys.any { k ->
                                k.contains("REMEMBER_ME", ignoreCase = true) ||
                                    k.equals("grouple_user", ignoreCase = true) ||
                                    k.equals("user_id", ignoreCase = true)
                            }
                        "mangabuff" ->
                            domLoggedIn || cookieMap.keys.any { k ->
                                k.contains("remember_web", ignoreCase = true)
                            }
                        "senkuro" ->
                            token.length > 20 || domLoggedIn || cookieMap.keys.any { k ->
                                k.contains("session", ignoreCase = true) || k.contains("token", ignoreCase = true)
                            }
                        "comx" ->
                            domLoggedIn || (!currentUrl.contains("/_c?") && cookieMap.isNotEmpty())
                        "mangadex" ->
                            token.length > 20 || cookieMap.keys.any { k ->
                                k.contains("KEYCLOAK_IDENTITY", ignoreCase = true) ||
                                    k.contains("auth", ignoreCase = true)
                            }
                        else -> {
                            val stillOnLoginPage = currentUrl.contains("/login", ignoreCase = true) ||
                                currentUrl.contains("/signin", ignoreCase = true) ||
                                currentUrl.contains("/auth", ignoreCase = true)
                            domLoggedIn && !stillOnLoginPage
                        }
                    }

                    val verified = hasRealAuthCookie || token.length > 20 || domLoggedIn

                    if (!verified) {
                        errorBanner = "Вход не обнаружен. Сначала войдите в аккаунт на сайте, затем нажмите «Готово»."
                        verifying = false
                    } else {
                        val label = username.ifBlank { "Аккаунт (${sourceInfo?.name ?: sourceId})" }
                        repository.markWebViewLoggedIn(
                            sourceId = sourceId,
                            label = label,
                            extractedToken = token
                        )
                        verifying = false
                        onBack()
                    }
                } catch (_: Exception) {
                    errorBanner = "Не удалось проверить статус входа. Убедитесь, что вы вошли в аккаунт."
                    verifying = false
                }
            }
        }
    }

    val safeBottom = LocalSystemBarSafeInsets.current.bottom
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = safeBottom)
    ) {
        CompactTopBar(
            title = if (popupWebViewRef != null) "Авторизация (${sourceInfo?.name ?: sourceId})" else "Вход: ${sourceInfo?.name ?: sourceId}",
            leading = {
                IconButton(
                    onClick = {
                        if (popupWebViewRef != null) {
                            closePopupWindow()
                        } else {
                            onBack()
                        }
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", modifier = Modifier.size(20.dp))
                }
            },
            actions = {
                IconButton(
                    onClick = { (popupWebViewRef ?: webViewRef)?.reload() },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Обновить", modifier = Modifier.size(19.dp))
                }
                Button(
                    enabled = !verifying,
                    onClick = {
                        if (popupWebViewRef != null) closePopupWindow()
                        verifyAndSaveSession()
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    if (verifying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Готово", fontSize = 12.sp)
                    }
                }
            }
        )

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (!errorBanner.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = errorBanner!!,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val container = FrameLayout(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                val mainWv = WebView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    configureWebViewSettings(this)
                    webViewClient = createOAuthWebViewClient()
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }

                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: Message?
                        ): Boolean {
                            closePopupWindow()
                            val childWv = WebView(ctx).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                configureWebViewSettings(this)
                                webViewClient = createOAuthWebViewClient()
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(v: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }

                                    override fun onCloseWindow(window: WebView?) {
                                        closePopupWindow()
                                    }
                                }
                            }
                            container.addView(childWv)
                            childWv.requestFocus()
                            popupWebViewRef = childWv
                            val transport = resultMsg?.obj as? WebView.WebViewTransport
                            if (transport != null) {
                                transport.webView = childWv
                                resultMsg.sendToTarget()
                                return true
                            }
                            closePopupWindow()
                            return false
                        }

                        override fun onCloseWindow(window: WebView?) {
                            closePopupWindow()
                        }
                    }
                    loadUrl(sourceInfo?.loginUrl ?: "https://mangalib.me")
                    requestFocus()
                }
                container.addView(mainWv)
                containerRef = container
                webViewRef = mainWv
                container
            }
        )
    }
}
