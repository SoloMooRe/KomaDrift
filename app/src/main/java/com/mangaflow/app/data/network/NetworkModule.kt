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
        "KomaDrift/1.12.2 (Android; https://github.com/SoloMooRe/KomaDrift)"
    const val HEADER_FALLBACK_URLS = "X-KomaDrift-Fallbacks"
}

/**
 * Validates that downloaded image bytes / files / HTTP responses are genuine images
 * (JPEG, PNG, GIF, WebP, BMP, AVIF/HEIF) and NOT HTML error pages, JSON errors, or GroupLe stubs.
 */
object ImageValidation {
    fun isValidImageBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 64) return false
        return hasImageMagicHeader(bytes, bytes.size)
    }

    fun isValidImageFile(file: File?): Boolean {
        if (file == null || !file.exists() || !file.isFile) return false
        val len = file.length()
        if (len < 64L) return false
        return try {
            val header = ByteArray(32)
            val read = file.inputStream().use { it.read(header) }
            if (read < 12) false else hasImageMagicHeader(header, read)
        } catch (_: Throwable) {
            false
        }
    }

    fun hasImageMagicHeader(buf: ByteArray, len: Int): Boolean {
        if (len < 12) return false
        val b0 = buf[0].toInt() and 0xFF
        val b1 = buf[1].toInt() and 0xFF
        val b2 = buf[2].toInt() and 0xFF
        val b3 = buf[3].toInt() and 0xFF

        // JPEG: FF D8 FF
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        // GIF: GIF87a / GIF89a
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) return true
        // WebP: RIFF....WEBP
        if (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            buf[8].toInt() == 0x57 && buf[9].toInt() == 0x45 &&
            buf[10].toInt() == 0x42 && buf[11].toInt() == 0x50
        ) return true
        // BMP: BM
        if (b0 == 0x42 && b1 == 0x4D) return true
        // AVIF / HEIF / ISO BMFF: ....ftyp
        if (buf[4].toInt() == 0x66 && buf[5].toInt() == 0x74 &&
            buf[6].toInt() == 0x79 && buf[7].toInt() == 0x70
        ) return true
        // Reject obvious HTML / JSON / XML error payloads
        val ascii = String(buf, 0, minOf(len, 24), Charsets.ISO_8859_1).trimStart().lowercase()
        if (ascii.startsWith("<!doc") || ascii.startsWith("<html") ||
            ascii.startsWith("<head") || ascii.startsWith("<body") ||
            ascii.startsWith("<script") || ascii.startsWith("{")
        ) return false
        return false
    }

    fun isValidImageResponse(resp: Response): Boolean {
        if (!resp.isSuccessful) return false
        val ct = resp.header("Content-Type")?.lowercase().orEmpty()
        if (ct.startsWith("text/") || ct.contains("html") || ct.contains("json") || ct.contains("xml")) {
            return false
        }
        val cl = resp.header("Content-Length")?.toLongOrNull()
        if (cl != null && cl < 64L) {
            return false
        }
        return try {
            val peek = resp.peekBody(64L).bytes()
            if (peek.size < 12) return false
            hasImageMagicHeader(peek, peek.size)
        } catch (_: Throwable) {
            ct.startsWith("image/")
        }
    }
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
     * Automatically recovers failed image requests (HTTP 300/403/404/429/5xx, fake HTTP 200 HTML/stub
     * responses, or transient network errors) by validating image magic bytes, retrying transient
     * hiccups with backoff, trying query-stripped & signed variants, backup CDN mirrors supplied
     * via HEADER_FALLBACK_URLS, and Referer-stripped retries for GroupLe CDN hosts.
     */
    private val imageFallbackInterceptor = Interceptor { chain ->
        val original = chain.request()
        val rawFallbacks = original.header(NetworkConstants.HEADER_FALLBACK_URLS)
        val cleanPrimary = if (rawFallbacks != null) {
            original.newBuilder().removeHeader(NetworkConstants.HEADER_FALLBACK_URLS).build()
        } else {
            original
        }

        val primaryUrlStr = cleanPrimary.url.toString()
        val host = cleanPrimary.url.host.lowercase()
        val pathLower = cleanPrimary.url.encodedPath.lowercase()
        val isGroupLeImgHost = host.contains("one-way.work") || host.contains("rmr.rocks") ||
            host.contains("grouple.co") || host.contains("mread.ru") || host.contains("zazaza.me")
        val looksLikeImage = rawFallbacks != null ||
            isGroupLeImgHost && (pathLower.endsWith(".jpg") || pathLower.endsWith(".jpeg") ||
                pathLower.endsWith(".png") || pathLower.endsWith(".webp") ||
                pathLower.endsWith(".gif") || pathLower.endsWith(".avif") ||
                pathLower.contains("/auto/"))

        if (!looksLikeImage) {
            return@Interceptor chain.proceed(cleanPrimary)
        }

        val candidates = linkedSetOf<String>()
        if (rawFallbacks != null) {
            rawFallbacks.split("|").map { it.trim() }
                .filter { it.startsWith("http") && it != primaryUrlStr }
                .forEach { candidates.add(it) }
        }
        if (isGroupLeImgHost && primaryUrlStr.contains("?")) {
            val stripped = primaryUrlStr.substringBefore("?")
            if (stripped != primaryUrlStr) candidates.add(stripped)
        }

        var lastResponse: Response? = null
        var lastException: IOException? = null

        fun tryRequest(req: okhttp3.Request): Response? {
            lastResponse?.close()
            lastResponse = null
            return try {
                val resp = chain.proceed(req)
                if (ImageValidation.isValidImageResponse(resp)) {
                    resp
                } else {
                    lastResponse = resp
                    null
                }
            } catch (e: IOException) {
                lastException = e
                null
            }
        }

        // 1. Primary attempt (+ 1 short backoff retry on transient rate-limit / 5xx / IO glitch)
        tryRequest(cleanPrimary)?.let { return@Interceptor it }
        val primaryCode = lastResponse?.code ?: 0
        if (primaryCode == 429 || primaryCode in 500..599 || lastException != null) {
            try { Thread.sleep(320L) } catch (_: InterruptedException) {}
            tryRequest(cleanPrimary)?.let { return@Interceptor it }
        }

        // 2. Try every fallback URL (query-stripped, signed, g[5], rm_h.servers mirrors)
        for (altUrl in candidates) {
            val altReq = cleanPrimary.newBuilder().url(altUrl).build()
            tryRequest(altReq)?.let { return@Interceptor it }
            val altCode = lastResponse?.code ?: 0
            if (altCode == 429 || altCode in 502..504) {
                try { Thread.sleep(250L) } catch (_: InterruptedException) {}
            }
        }

        // 3. Final rescue for GroupLe CDNs that reject specific Referer headers: retry primary + first fallback without Referer
        if (isGroupLeImgHost && cleanPrimary.header("Referer") != null) {
            val noRefPrimary = cleanPrimary.newBuilder().removeHeader("Referer").build()
            tryRequest(noRefPrimary)?.let { return@Interceptor it }
            val firstAlt = candidates.firstOrNull()
            if (firstAlt != null) {
                val noRefAlt = cleanPrimary.newBuilder().url(firstAlt).removeHeader("Referer").build()
                tryRequest(noRefAlt)?.let { return@Interceptor it }
            }
        }

        lastResponse?.let { return@Interceptor it }
        throw (lastException ?: IOException("Failed to load $primaryUrlStr"))
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .addInterceptor(imageFallbackInterceptor)
        .addInterceptor(headersInterceptor)
        .connectTimeout(16, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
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
