package com.mangaflow.app.ui.components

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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mangaflow.app.data.network.NetworkConstants
import com.mangaflow.app.ui.theme.LocalSystemBarSafeInsets

/**
 * Visible interactive in-app WebView browser.
 * Allows the user to view a chapter URL directly in a browser window,
 * complete any manual browser check in visible UI, and return to the native reader
 * with updated cookies flushed to Android CookieManager.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebBrowserOverlay(
    initialUrl: String,
    title: String,
    onClose: () -> Unit,
    onRetryInReader: () -> Unit
) {
    val safeInsets = LocalSystemBarSafeInsets.current
    var progress by remember { mutableIntStateOf(0) }
    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var containerRef by remember { mutableStateOf<FrameLayout?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var popupWebViewRef by remember { mutableStateOf<WebView?>(null) }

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

    fun flushAndClose(retry: Boolean) {
        runCatching { CookieManager.getInstance().flush() }
        if (retry) onRetryInReader() else onClose()
    }

    BackHandler {
        when {
            popupWebViewRef != null -> closePopupWindow()
            webViewRef?.canGoBack() == true -> webViewRef?.goBack()
            else -> flushAndClose(retry = true)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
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

    fun createBrowserWebViewClient(): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme?.lowercase().orEmpty()
            if (scheme == "http" || scheme == "https") {
                return false
            }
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
            if (!url.isNullOrBlank()) {
                currentUrl = url
            }
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = safeInsets.bottom)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(safeInsets.top))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { flushAndClose(retry = false) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Закрыть браузер"
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = runCatching { Uri.parse(currentUrl).host }.getOrNull()
                                    ?: currentUrl,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { (popupWebViewRef ?: webViewRef)?.reload() },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Обновить"
                            )
                        }
                        Spacer(Modifier.width(2.dp))
                        Button(
                            onClick = { flushAndClose(retry = true) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(34.dp)
                                .padding(end = 6.dp)
                        ) {
                            Text("В ридер", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                }
            }

            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    val container = FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                    val mainWebView = WebView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                        configureWebViewSettings(this)
                        webViewClient = createBrowserWebViewClient()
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
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                closePopupWindow()
                                val popup = WebView(ctx).apply {
                                    layoutParams = FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT
                                    )
                                    configureWebViewSettings(this)
                                    webViewClient = createBrowserWebViewClient()
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(v: WebView?, p: Int) {
                                            progress = p
                                        }

                                        override fun onCloseWindow(window: WebView?) {
                                            closePopupWindow()
                                        }
                                    }
                                }
                                popupWebViewRef = popup
                                container.addView(popup)
                                popup.requestFocus()
                                transport.webView = popup
                                resultMsg.sendToTarget()
                                return true
                            }

                            override fun onCloseWindow(window: WebView?) {
                                closePopupWindow()
                            }
                        }
                        loadUrl(initialUrl)
                    }
                    container.addView(mainWebView)
                    containerRef = container
                    webViewRef = mainWebView
                    container
                }
            )
        }
    }
}
