package com.mangaflow.app.data.network

import android.content.Context
import android.net.Uri
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.mangaflow.app.data.local.AppPreferences
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

object NetworkConstants {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    const val MANGADEX_USER_AGENT =
        "KomaDrift/1.11.2 (Android; https://github.com/SoloMooRe/KomaDrift)"
    const val HEADER_FALLBACK_URLS = "X-KomaDrift-Fallbacks"
}

class NetworkModule(
    context: Context,
    private val preferences: AppPreferences
) {
    val cookieJar = WebViewCookieJar()

    private val headersInterceptor = Interceptor { chain ->
        val original = chain.request()
        val host = original.url.host.lowercase()
        val builder = original.newBuilder()
        if (original.header("User-Agent") == null) {
            builder.header("User-Agent", NetworkConstants.USER_AGENT)
        }

        when {
            host.contains("cdnlibs.org") || host.contains("imglib.info") ||
                host.contains("cdnrulib.link") || host.contains("hentaicdn.org") ||
                host.contains("mangalib.me") || host.contains("hentailib.me") ||
                host.contains("ranobelib.me") || host.contains("slashlib.me") -> {
                val siteId = original.header("Site-Id")
                val defaultRef = when (siteId) {
                    "4" -> "https://hentailib.me/"
                    "3" -> "https://ranobelib.me/"
                    "2" -> "https://slashlib.me/"
                    else -> if (host.contains("hentaicdn")) "https://hentailib.me/" else "https://mangalib.me/"
                }
                if (original.header("Referer") == null) builder.header("Referer", defaultRef)
                if (original.header("Origin") == null && host.contains("api.")) {
                    builder.header("Origin", defaultRef.trimEnd('/'))
                }
                val tokenSource = when (siteId) {
                    "4" -> "hentailib"
                    "3" -> "ranobelib"
                    "2" -> "slashlib"
                    else -> "mangalib"
                }
                val token = preferences.getBearerToken(tokenSource)
                    .ifBlank { preferences.getBearerToken("mangalib") }
                if (token.isNotBlank() && original.header("Authorization") == null) {
                    builder.header("Authorization", "Bearer $token")
                }
            }
            host.contains("remanga.org") || host.contains("reimg") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://remanga.org/")
                val token = preferences.getBearerToken("remanga")
                if (token.isNotBlank() && original.header("Authorization") == null) {
                    builder.header("Authorization", "Bearer $token")
                }
            }
            host.contains("mangadex.org") || host.contains("mangadex.network") -> {
                // MangaDex API v5 explicitly requires a non-browser app User-Agent (browser UAs get HTTP 302 bot challenge)
                builder.header("User-Agent", NetworkConstants.MANGADEX_USER_AGENT)
                val token = preferences.getBearerToken("mangadex")
                if (token.isNotBlank() && original.header("Authorization") == null) {
                    builder.header("Authorization", "Bearer $token")
                }
            }
            host.contains("zazaza.me") || host.contains("one-way.work") ||
                host.contains("rmr.rocks") || host.contains("readmanga") ||
                host.contains("selfmanga.live") || host.contains("seimanga.me") ||
                host.contains("mintmanga") || host.contains("librebook.me") ||
                host.contains("selflib.me") || host.contains("grouple.co") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://a.zazaza.me/")
            }
            host.contains("mangabuff.ru") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://mangabuff.ru/")
            }
            host.contains("senkuro.me") || host.contains("senkuro.net") ||
                host.contains("senkuro.org") || host.contains("senkuro.com") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://senkuro.me/")
                if (host.contains("api.senkuro") && original.header("Authorization") == null) {
                    val savedToken = preferences.getBearerToken("senkuro")
                    val cookieToken = if (savedToken.isBlank()) {
                        val raw = cookieJar.getCookieValue("https://senkuro.me", "access_token")
                            .ifBlank { cookieJar.getCookieValue("https://api.senkuro.me", "access_token") }
                        runCatching { Uri.decode(raw) }.getOrDefault(raw).trim().trim('"')
                    } else {
                        ""
                    }
                    val token = savedToken.ifBlank { cookieToken }
                    if (token.isNotBlank()) {
                        builder.header("Authorization", "Bearer $token")
                    }
                }
            }
            host.contains("com-x.life") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://com-x.life/")
            }
            host.contains("mangapill.com") || host.contains("readdetectiveconan") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://mangapill.com/")
            }
            host.contains("weebcentral.com") || host.contains("compsci88.com") || host.contains("lowee.us") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://weebcentral.com/")
            }
            host.contains("freewebnovel.com") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://freewebnovel.com/")
            }
            host.contains("novelbin") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://novelbin.com/")
            }
        }

        chain.proceed(builder.build())
    }

    /**
     * Automatically recovers failed image requests (HTTP 300/403/404/5xx or transient network errors)
     * by trying query-stripped variants and backup CDN mirrors supplied via HEADER_FALLBACK_URLS
     * (used by ReadManga / GroupLe chapters so Reader, FrameCache, and Downloads all recover seamlessly).
     */
    private val imageFallbackInterceptor = Interceptor { chain ->
        val original = chain.request()
        val rawFallbacks = original.header(NetworkConstants.HEADER_FALLBACK_URLS)
        val cleanPrimary = if (rawFallbacks != null) {
            original.newBuilder().removeHeader(NetworkConstants.HEADER_FALLBACK_URLS).build()
        } else {
            original
        }

        val candidates = linkedSetOf<String>()
        val primaryUrlStr = cleanPrimary.url.toString()
        val host = cleanPrimary.url.host.lowercase()
        val isGroupLeImgHost = host.contains("one-way.work") || host.contains("rmr.rocks") ||
            host.contains("grouple.co") || host.contains("mread.ru") || host.contains("zazaza.me")

        if (rawFallbacks != null) {
            rawFallbacks.split("|").map { it.trim() }.filter { it.startsWith("http") && it != primaryUrlStr }
                .forEach { candidates.add(it) }
        }
        if (isGroupLeImgHost && primaryUrlStr.contains("?")) {
            val stripped = primaryUrlStr.substringBefore("?")
            if (stripped != primaryUrlStr) candidates.add(stripped)
        }

        var lastResponse: Response? = null
        var lastException: IOException? = null

        try {
            val resp = chain.proceed(cleanPrimary)
            if (resp.isSuccessful) {
                return@Interceptor resp
            }
            lastResponse = resp
        } catch (e: IOException) {
            lastException = e
        }

        if (candidates.isNotEmpty()) {
            for (altUrl in candidates) {
                lastResponse?.close()
                lastResponse = null
                try {
                    val altReq = cleanPrimary.newBuilder().url(altUrl).build()
                    val altResp = chain.proceed(altReq)
                    if (altResp.isSuccessful) {
                        return@Interceptor altResp
                    }
                    lastResponse = altResp
                } catch (e: IOException) {
                    lastException = e
                }
            }
        }

        lastResponse?.let { return@Interceptor it }
        throw (lastException ?: IOException("Failed to load $primaryUrlStr"))
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .addInterceptor(imageFallbackInterceptor)
        .addInterceptor(headersInterceptor)
        .connectTimeout(14, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .writeTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val imageLoader: ImageLoader = ImageLoader.Builder(context.applicationContext)
        .okHttpClient(okHttpClient)
        .memoryCache {
            MemoryCache.Builder(context.applicationContext)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(File(context.applicationContext.cacheDir, "image_cache"))
                .maxSizeBytes(180L * 1024L * 1024L)
                .build()
        }
        .crossfade(false) // Crisp, instant 120Hz scrolling without fade lag
        .build()
}
