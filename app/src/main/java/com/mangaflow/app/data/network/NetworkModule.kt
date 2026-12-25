package com.mangaflow.app.data.network

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.mangaflow.app.data.local.AppPreferences
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

object NetworkConstants {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    const val MANGADEX_USER_AGENT =
        "KomaDrift/1.10.3 (Android; https://github.com/SoloMooRe/KomaDrift)"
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
            .header("User-Agent", NetworkConstants.USER_AGENT)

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
            host.contains("senkuro.me") || host.contains("senkuro.net") -> {
                if (original.header("Referer") == null) builder.header("Referer", "https://senkuro.me/")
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

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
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
