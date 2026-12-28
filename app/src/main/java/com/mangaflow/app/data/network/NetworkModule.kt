package com.mangaflow.app.data.network

import android.content.Context
import android.net.Uri
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.google.gson.JsonParser
import com.mangaflow.app.data.local.AppPreferences
import com.mangaflow.app.data.local.DohProvider
import com.mangaflow.app.data.local.ProxyConfig
import com.mangaflow.app.data.local.ProxyProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Authenticator as OkHttpAuthenticator
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.Authenticator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

object NetworkConstants {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    const val GROUPLE_ALT_USER_AGENT = "arora"
    const val MANGADEX_USER_AGENT =
        "KomaDrift/1.13.0 (Android; https://github.com/SoloMooRe/KomaDrift)"
    const val HEADER_FALLBACK_URLS = "X-KomaDrift-Fallbacks"
    const val HEADER_NO_REFERER = "X-KomaDrift-No-Referer"
}

/**
 * Maps every source ID to all of its site, API, and image CDN host substrings
 * so per-site proxy routing routes BOTH catalog/chapter requests AND image loads accurately.
 */
object ProxyHostMatcher {
    private val sourceHostPatterns: Map<String, List<String>> = mapOf(
        "mangalib" to listOf("mangalib.me", "cdnlibs.org", "imglib.info", "cdnrulib.link", "lib.social"),
        "hentailib" to listOf("hentailib.me", "hentaicdn.org", "cdnlibs.org", "imglib.info", "lib.social"),
        "slashlib" to listOf("slashlib.me", "hentaicdn.org", "cdnlibs.org", "imglib.info", "lib.social"),
        "ranobelib" to listOf("ranobelib.me", "cdnlibs.org", "imglib.info", "lib.social"),
        "readmanga" to listOf("zazaza.me", "readmanga", "one-way.work", "rmr.rocks", "mread.ru", "grouple.co"),
        "seimanga" to listOf("seimanga.me", "one-way.work", "rmr.rocks", "mread.ru", "grouple.co"),
        "selfmanga" to listOf("selfmanga.live", "one-way.work", "rmr.rocks", "mread.ru", "grouple.co"),
        "mintmanga" to listOf("mintmanga", "one-way.work", "rmr.rocks", "mread.ru", "grouple.co"),
        "librebook" to listOf("librebook.me", "one-way.work", "rmr.rocks", "grouple.co"),
        "selflib" to listOf("selflib.me", "one-way.work", "rmr.rocks", "grouple.co"),
        "remanga" to listOf("remanga.org", "reimg"),
        "mangabuff" to listOf("mangabuff.ru"),
        "senkuro" to listOf("senkuro.me", "senkuro.net", "senkuro.org", "senkuro.com"),
        "mangadex" to listOf("mangadex.org", "mangadex.network"),
        "weebcentral" to listOf("weebcentral.com", "compsci88.com", "lowee.us"),
        "mangapill" to listOf("mangapill.com", "readdetectiveconan"),
        "freewebnovel" to listOf("freewebnovel.com"),
        "novelbin" to listOf("novelbin")
    )

    private val githubPatterns = listOf("github.com", "githubusercontent.com")

    fun shouldProxyHost(rawHost: String?, config: ProxyConfig): Boolean {
        if (!config.enabled || !config.isValid) return false
        val host = rawHost?.trim()?.lowercase().orEmpty()
        if (host.isBlank() || host == "localhost" || host == "127.0.0.1" || host == "::1") return false
        if (host.equals(config.host.trim(), ignoreCase = true)) return false

        if (config.proxyGithubUpdates && githubPatterns.any { host.contains(it) }) {
            return true
        }
        for (sourceId in config.proxiedSourceIds) {
            val patterns = sourceHostPatterns[sourceId] ?: continue
            if (patterns.any { host.contains(it) }) {
                return true
            }
        }
        return false
    }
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

        // JPEG: FF D8
        if (b0 == 0xFF && b1 == 0xD8) return true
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
        // JPEG XL codestream (FF 0A) or container (00 00 00 0C 4A 58 4C)
        if (b0 == 0xFF && b1 == 0x0A) return true
        if (b0 == 0x00 && b1 == 0x00 && b2 == 0x00 && b3 == 0x0C &&
            buf[4].toInt() == 0x4A && buf[5].toInt() == 0x58 && buf[6].toInt() == 0x4C
        ) return true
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
            if (hasImageMagicHeader(peek, peek.size)) return true
            // Fallback for valid image/* responses with uncommon headers as long as not HTML/JSON
            if (ct.startsWith("image/")) {
                val ascii = String(peek, 0, minOf(peek.size, 24), Charsets.ISO_8859_1).trimStart().lowercase()
                !(ascii.startsWith("<!doc") || ascii.startsWith("<html") || ascii.startsWith("<head") || ascii.startsWith("{"))
            } else {
                false
            }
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
    // Limit simultaneous image connections to GroupLe / ReadManga CDNs (ddos-guard throttles burst floods)
    private val groupLeImageSemaphore = Semaphore(2, true)
    private val dohCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    // Dedicated lightweight client for DoH JSON resolution (never recurses into custom Dns or ProxySelector)
    private val dohClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    init {
        installSocksAuthenticator()
    }

    private fun installSocksAuthenticator() {
        Authenticator.setDefault(object : Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication? {
                val cfg = preferences.proxyConfig.value
                if (!cfg.enabled || cfg.protocol != ProxyProtocol.SOCKS5 || cfg.username.isBlank()) {
                    return null
                }
                val reqHost = requestingHost.orEmpty()
                val matchHost = reqHost.isBlank() || reqHost.equals(cfg.host, ignoreCase = true)
                val matchPort = requestingPort <= 0 || requestingPort == cfg.port
                return if (matchHost && matchPort) {
                    PasswordAuthentication(cfg.username, cfg.password.toCharArray())
                } else {
                    null
                }
            }
        })
    }

    private val dynamicProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val cfg = preferences.proxyConfig.value
            val host = uri?.host
            if (!ProxyHostMatcher.shouldProxyHost(host, cfg)) {
                return listOf(Proxy.NO_PROXY)
            }
            val type = when (cfg.protocol) {
                ProxyProtocol.HTTP -> Proxy.Type.HTTP
                ProxyProtocol.SOCKS5 -> Proxy.Type.SOCKS
            }
            val addr = InetSocketAddress.createUnresolved(cfg.host.trim(), cfg.port)
            return listOf(Proxy(type, addr))
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            // OkHttp surfaces the IOException directly to the caller
        }
    }

    private val dynamicProxyAuthenticator = OkHttpAuthenticator { _, response ->
        val cfg = preferences.proxyConfig.value
        if (!cfg.enabled || cfg.username.isBlank()) return@OkHttpAuthenticator null
        val credential = Credentials.basic(cfg.username, cfg.password)
        if (response.request.header("Proxy-Authorization") == credential) {
            return@OkHttpAuthenticator null
        }
        response.request.newBuilder()
            .header("Proxy-Authorization", credential)
            .build()
    }

    private val dynamicDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val provider = preferences.dohProvider.value
            if (provider == DohProvider.OFF || hostname.isBlank() ||
                hostname == "localhost" || hostname.all { it.isDigit() || it == '.' || it == ':' }
            ) {
                return Dns.SYSTEM.lookup(hostname)
            }
            // Never use DoH for the proxy host itself or DoH endpoints
            val proxyHost = preferences.proxyConfig.value.host
            if (proxyHost.isNotBlank() && hostname.equals(proxyHost, ignoreCase = true)) {
                return Dns.SYSTEM.lookup(hostname)
            }
            if (hostname.equals("dns.adguard-dns.com", ignoreCase = true) ||
                hostname.equals("1.1.1.1", ignoreCase = true) ||
                hostname.equals("8.8.8.8", ignoreCase = true)
            ) {
                return Dns.SYSTEM.lookup(hostname)
            }

            val cacheKey = "${provider.key}:$hostname"
            val now = System.currentTimeMillis()
            dohCache[cacheKey]?.let { (exp, addrs) ->
                if (exp > now && addrs.isNotEmpty()) return addrs
            }

            val resolved = resolveViaDohJson(provider.endpoint, hostname)
            if (resolved.isNotEmpty()) {
                dohCache[cacheKey] = (now + 5 * 60_000L) to resolved
                return resolved
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private fun resolveViaDohJson(endpoint: String, hostname: String): List<InetAddress> {
        return try {
            val encoded = URLEncoder.encode(hostname, "UTF-8")
            val req = Request.Builder()
                .url("$endpoint?name=$encoded&type=A")
                .header("Accept", "application/dns-json")
                .get()
                .build()
            dohClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                if (!body.trimStart().startsWith("{")) return emptyList()
                val root = JsonParser.parseString(body).asJsonObject
                val answers = root.getAsJsonArray("Answer") ?: return emptyList()
                val addrs = mutableListOf<InetAddress>()
                for (el in answers) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    val type = obj.get("type")?.asInt ?: continue
                    if (type == 1 || type == 28) { // A or AAAA
                        val data = obj.get("data")?.asString?.trim().orEmpty()
                        if (data.isNotBlank()) {
                            runCatching { InetAddress.getByName(data) }.getOrNull()?.let { addrs.add(it) }
                        }
                    }
                }
                addrs
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun onNetworkSettingsChanged() {
        dohCache.clear()
        installSocksAuthenticator()
        runCatching { okHttpClient.connectionPool.evictAll() }
    }

    suspend fun testProxyConnection(config: ProxyConfig): Result<String> = withContext(Dispatchers.IO) {
        if (!config.isValid) {
            return@withContext Result.failure(IllegalArgumentException("Укажите корректный хост и порт прокси"))
        }
        val prevAuth = if (config.protocol == ProxyProtocol.SOCKS5 && config.username.isNotBlank()) {
            Authenticator.setDefault(object : Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication =
                    PasswordAuthentication(config.username, config.password.toCharArray())
            })
            true
        } else {
            false
        }
        try {
            val type = when (config.protocol) {
                ProxyProtocol.HTTP -> Proxy.Type.HTTP
                ProxyProtocol.SOCKS5 -> Proxy.Type.SOCKS
            }
            val proxy = Proxy(type, InetSocketAddress.createUnresolved(config.host.trim(), config.port))
            val builder = OkHttpClient.Builder()
                .proxy(proxy)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
            if (config.protocol == ProxyProtocol.HTTP && config.username.isNotBlank()) {
                val cred = Credentials.basic(config.username, config.password)
                builder.proxyAuthenticator { _, response ->
                    if (response.request.header("Proxy-Authorization") == cred) null
                    else response.request.newBuilder().header("Proxy-Authorization", cred).build()
                }
            }
            val testClient = builder.build()
            val t0 = System.currentTimeMillis()
            val req = Request.Builder()
                .url("https://api.ipify.org?format=json")
                .header("User-Agent", NetworkConstants.USER_AGENT)
                .get()
                .build()
            testClient.newCall(req).execute().use { resp ->
                val ms = System.currentTimeMillis() - t0
                if (resp.code == 407) {
                    return@withContext Result.failure(IOException("Ошибка авторизации прокси (HTTP 407) — проверьте логин и пароль"))
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException("Прокси ответил кодом HTTP ${resp.code}"))
                }
                val body = resp.body?.string().orEmpty()
                val ip = runCatching {
                    JsonParser.parseString(body).asJsonObject.get("ip")?.asString
                }.getOrNull().orEmpty()
                val msg = if (ip.isNotBlank()) {
                    "Работает • IP: $ip • ${ms} мс"
                } else {
                    "Подключено • ${ms} мс"
                }
                Result.success(msg)
            }
        } catch (e: Exception) {
            Result.failure(IOException("Не удалось подключиться: ${e.message ?: e.javaClass.simpleName}"))
        } finally {
            if (prevAuth) {
                installSocksAuthenticator()
            }
        }
    }

    private val headersInterceptor = Interceptor { chain ->
        val original = chain.request()
        val host = original.url.host.lowercase()
        val suppressReferer = original.header(NetworkConstants.HEADER_NO_REFERER) == "1"
        val builder = original.newBuilder()
        if (suppressReferer) {
            builder.removeHeader(NetworkConstants.HEADER_NO_REFERER)
            builder.removeHeader("Referer")
        }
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
                host.contains("selflib.me") || host.contains("grouple.co") ||
                host.contains("mread.ru") -> {
                if (!suppressReferer && original.header("Referer") == null) {
                    builder.header("Referer", "https://a.zazaza.me/")
                }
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
            val acquired = if (isGroupLeImgHost) {
                try {
                    groupLeImageSemaphore.acquire()
                    true
                } catch (_: InterruptedException) {
                    false
                }
            } else {
                false
            }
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
            } finally {
                if (acquired) groupLeImageSemaphore.release()
            }
        }

        // 1. Primary attempt (+ 1 short backoff retry on transient rate-limit / 5xx / IO glitch)
        tryRequest(cleanPrimary)?.let { return@Interceptor it }
        val primaryCode = lastResponse?.code ?: 0
        if (primaryCode == 429 || primaryCode in 500..599 || lastException != null) {
            try { Thread.sleep(350L) } catch (_: InterruptedException) {}
            tryRequest(cleanPrimary)?.let { return@Interceptor it }
        }

        // 2. Try every fallback URL (query-stripped, signed, g[5] / g[0]+g[2], rm_h.servers mirrors)
        for (altUrl in candidates) {
            val altReq = cleanPrimary.newBuilder().url(altUrl).build()
            tryRequest(altReq)?.let { return@Interceptor it }
            val altCode = lastResponse?.code ?: 0
            if (altCode == 429 || altCode in 502..504) {
                try { Thread.sleep(280L) } catch (_: InterruptedException) {}
            }
        }

        // 3. Rescue for GroupLe CDNs: retry primary + top fallbacks with Keiyoushi 'arora' UA and without Referer
        if (isGroupLeImgHost) {
            val rescueUrls = (listOf(primaryUrlStr) + candidates.take(2)).distinct()
            for (u in rescueUrls) {
                val rescueReq = cleanPrimary.newBuilder()
                    .url(u)
                    .header("User-Agent", NetworkConstants.GROUPLE_ALT_USER_AGENT)
                    .header(NetworkConstants.HEADER_NO_REFERER, "1")
                    .removeHeader("Referer")
                    .build()
                tryRequest(rescueReq)?.let { return@Interceptor it }
            }
        }

        lastResponse?.let { return@Interceptor it }
        throw (lastException ?: IOException("Failed to load $primaryUrlStr"))
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .proxySelector(dynamicProxySelector)
        .proxyAuthenticator(dynamicProxyAuthenticator)
        .dns(dynamicDns)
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
