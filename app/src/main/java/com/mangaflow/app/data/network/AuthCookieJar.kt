package com.mangaflow.app.data.network

import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * Bridges Android WebView CookieManager with OkHttp so logging in via the built-in
 * browser WebView automatically authenticates API & image requests for that site.
 * Also supports graceful in-memory fallback when running outside Android runtime (tests).
 */
class WebViewCookieJar : CookieJar {
    private val memoryStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private fun safeCookieManager(): CookieManager? = try {
        CookieManager.getInstance()
    } catch (_: Throwable) {
        null
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val cm = safeCookieManager()
        if (cm != null) {
            val urlStr = url.toString()
            cookies.forEach { cookie ->
                cm.setCookie(urlStr, cookie.toString())
            }
            cm.flush()
        } else {
            val list = memoryStore.getOrPut(url.host) { mutableListOf() }
            list.removeAll { existing -> cookies.any { it.name == existing.name } }
            list.addAll(cookies)
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val cm = safeCookieManager()
        if (cm != null) {
            val raw = cm.getCookie(url.toString()) ?: return emptyList()
            return raw.split(";")
                .mapNotNull { part ->
                    val trimmed = part.trim()
                    if (trimmed.isEmpty()) return@mapNotNull null
                    Cookie.parse(url, trimmed) ?: run {
                        val eq = trimmed.indexOf('=')
                        if (eq > 0) {
                            val name = trimmed.substring(0, eq).trim()
                            val value = trimmed.substring(eq + 1).trim()
                            runCatching {
                                Cookie.Builder()
                                    .name(name)
                                    .value(value)
                                    .domain(url.host)
                                    .path("/")
                                    .build()
                            }.getOrNull()
                        } else {
                            null
                        }
                    }
                }
        }
        return memoryStore[url.host]?.toList() ?: emptyList()
    }

    fun hasCookiesFor(url: String): Boolean {
        val cm = safeCookieManager() ?: return false
        val raw = cm.getCookie(url)
        return !raw.isNullOrBlank()
    }

    fun getCookieValue(url: String, cookieName: String): String {
        val cm = safeCookieManager() ?: return ""
        val raw = cm.getCookie(url) ?: return ""
        for (part in raw.split(";")) {
            val eq = part.indexOf('=')
            if (eq > 0) {
                val k = part.substring(0, eq).trim()
                if (k.equals(cookieName, ignoreCase = true)) {
                    return part.substring(eq + 1).trim()
                }
            }
        }
        return ""
    }

    fun clearCookiesForDomains(domains: List<String>) {
        val cm = safeCookieManager() ?: return
        domains.forEach { domain ->
            val raw = cm.getCookie(domain) ?: return@forEach
            raw.split(";").forEach { cookiePart ->
                val name = cookiePart.trim().substringBefore("=")
                if (name.isNotBlank()) {
                    cm.setCookie(domain, "$name=; Max-Age=0; Path=/")
                }
            }
        }
        cm.flush()
    }
}
