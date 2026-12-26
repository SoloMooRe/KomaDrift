package com.mangaflow.app.data.source

import com.google.gson.JsonParser
import com.mangaflow.app.data.model.CatalogFilter
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaGenreFilter
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.MangaTypeFilter
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.SourceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URLEncoder

/**
 * Unified GroupLe / ReadManga ecosystem adapter powering:
 * - ReadManga  (readmanga.club -> a.zazaza.me)
 * - SeiManga   (1.seimanga.me)
 * - SelfManga  (1.selfmanga.live)
 * - MintManga  (2.mintmanga.one / 1.seimanga.me mirror)
 * - LibreBook  (1.librebook.me - RU Ranobe / Books)
 * - SelfLib    (1.selflib.me   - RU Ranobe / Samizdat)
 */
class GroupLeSource(
    private val client: OkHttpClient,
    private val mirrors: List<String>,
    override val info: SourceInfo
) : MangaSource {

    @Volatile
    private var activeBaseUrl: String = info.baseUrl.trimEnd('/')

    @Volatile
    private var cachedUserHash: String = ""

    @Volatile
    private var lastSsoRefreshAtMs: Long = 0L

    @Volatile
    private var lastChapterFetchAtMs: Long = 0L

    private val ssoRefreshMutex = Mutex()
    private val chapterFetchMutex = Mutex()

    private val siteHeaders: Map<String, String>
        get() = mapOf(
            "Referer" to "$activeBaseUrl/",
            "Accept" to "text/html,application/xhtml+xml,application/json,*/*"
        )

    override fun cookieDomains(): List<String> =
        (mirrors + listOf(info.baseUrl, "https://3.grouple.co", "https://grouple.co")).distinct()

    /**
     * Silently renews the short-lived site JSESSIONID using the long-lived REMEMBER_ME SSO cookie
     * stored on 3.grouple.co by visiting `$pageOrigin/internal/auth`.
     * Returns true if SSO redirected back to the site (authenticated) instead of the login form.
     */
    private suspend fun refreshGroupLeSsoSession(
        pageOrigin: String,
        force: Boolean = false
    ): Boolean = ssoRefreshMutex.withLock {
        val now = System.currentTimeMillis()
        if (!force && now - lastSsoRefreshAtMs < 15_000L) {
            return@withLock true
        }
        withContext(Dispatchers.IO) {
            try {
                val origin = pageOrigin.trimEnd('/')
                val authUrl = "$origin/internal/auth"
                val req = Request.Builder()
                    .url(authUrl)
                    .header("Referer", "$origin/")
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val finalUrl = resp.request.url.toString()
                    val body = resp.body?.string().orEmpty()
                    val hash = extractUserHash(body)
                    if (hash.isNotBlank()) cachedUserHash = hash
                    val stillOnLogin = finalUrl.contains("/internal/auth/login", ignoreCase = true) ||
                        finalUrl.contains("grouple.co/internal/auth", ignoreCase = true)
                    if (!stillOnLogin && resp.code in 200..399) {
                        lastSsoRefreshAtMs = System.currentTimeMillis()
                        return@withContext true
                    }
                    false
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun extractUserHash(html: String): String {
        if (html.isBlank()) return ""
        return Regex("""user_hash\s*=\s*['"]([A-Za-z0-9_-]+)['"]""")
            .find(html)?.groupValues?.get(1).orEmpty()
    }

    private suspend fun refreshUserHashFromTitle(pageOrigin: String, mangaSlug: String) {
        if (mangaSlug.isBlank()) return
        try {
            val (_, html) = fetchPageFollowingGroupLeRedirects("${pageOrigin.trimEnd('/')}/${mangaSlug.trimStart('/')}")
            val hash = extractUserHash(html)
            if (hash.isNotBlank()) cachedUserHash = hash
        } catch (_: Exception) {
        }
    }

    private fun buildChapterUrl(rawUrl: String): String {
        val base = rawUrl.substringBefore("?").substringBefore("#")
        return if (cachedUserHash.isNotBlank()) {
            "$base?d=$cachedUserHash&mtr=true"
        } else {
            "$base?mtr=true"
        }
    }

    private suspend fun getWithMirrorFallback(path: String): String {
        val candidates = (listOf(activeBaseUrl) + mirrors).distinct()
        var lastErr: Exception? = null
        for (base in candidates) {
            try {
                val url = "${base.trimEnd('/')}$path"
                val html = client.getString(url, mapOf("Referer" to "${base.trimEnd('/')}/"))
                if (html.isNotBlank() && !html.contains("NOT FOUND")) {
                    activeBaseUrl = base.trimEnd('/')
                    return html
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr ?: IllegalStateException("Сайт ${info.name} недоступен")
    }

    /**
     * Fetches a GroupLe page while returning the REAL final URL (after HTTP redirects and GroupLe's
     * `#red-form` cross-site interstitial), so chapter links never resolve to the wrong domain.
     */
    private suspend fun fetchPageFollowingGroupLeRedirects(
        startUrl: String
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        fun executeGet(url: String, referer: String): Triple<Int, String, String> {
            val req = Request.Builder()
                .url(url)
                .header("Referer", referer)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get()
                .build()
            return client.newCall(req).execute().use { resp ->
                Triple(resp.code, resp.request.url.toString(), resp.body?.string().orEmpty())
            }
        }

        var (code, finalUrl, html) = executeGet(startUrl, "$activeBaseUrl/")
        if (code == 404 && html.contains("NOT FOUND", ignoreCase = true)) {
            throw IOException("HTTP 404 для $startUrl")
        }

        // Automatically follow GroupLe's "Вы переходите на другой НАШ сайт!" (#red-form)
        if (html.contains("id=\"red-form\"") || html.contains("/internal/doRedirect")) {
            val formDoc = Jsoup.parse(html, finalUrl)
            val formAction = formDoc.selectFirst("form#red-form, form[action*=doRedirect]")?.absUrl("action").orEmpty()
            if (formAction.startsWith("http")) {
                val formBody = FormBody.Builder()
                    .add("_agree", "")
                    .add("agree", "on")
                    .build()
                val postReq = Request.Builder()
                    .url(formAction)
                    .header("Referer", finalUrl)
                    .post(formBody)
                    .build()
                client.newCall(postReq).execute().use { resp ->
                    code = resp.code
                    finalUrl = resp.request.url.toString()
                    html = resp.body?.string().orEmpty()
                }
            }
        }

        if (code == 404) {
            throw IOException("HTTP 404 для $finalUrl — требуется вход на ${info.name} или глава удалена")
        }
        if (code !in 200..299) {
            throw IOException("HTTP $code для $finalUrl")
        }
        finalUrl to html
    }

    private fun mapTypeElementId(t: MangaTypeFilter): Int = when (t) {
        MangaTypeFilter.MANGA -> 9451
        MangaTypeFilter.MANHWA -> 3001
        MangaTypeFilter.MANHUA -> 3002
        MangaTypeFilter.COMICS -> 3515
        MangaTypeFilter.OEL -> 9577
        MangaTypeFilter.RUMANGA -> 9577
    }

    private fun mapGenreElementId(g: MangaGenreFilter): Int = when (g) {
        MangaGenreFilter.ACTION -> 2155
        MangaGenreFilter.MARTIAL_ARTS -> 2143
        MangaGenreFilter.HAREM -> 2142
        MangaGenreFilter.DETECTIVE -> 2152
        MangaGenreFilter.JOSEI -> 2158
        MangaGenreFilter.DRAMA -> 2118
        MangaGenreFilter.HISTORY -> 2119
        MangaGenreFilter.ISEKAI -> 9450
        MangaGenreFilter.COMEDY -> 2136
        MangaGenreFilter.MYSTERY -> 10292
        MangaGenreFilter.SCIFI -> 2133
        MangaGenreFilter.SLICE_OF_LIFE -> 2135
        MangaGenreFilter.ADVENTURE -> 2130
        MangaGenreFilter.PSYCHOLOGY -> 2144
        MangaGenreFilter.ROMANCE -> 2121
        MangaGenreFilter.SUPERNATURAL -> 2159
        MangaGenreFilter.SHOJO -> 2122
        MangaGenreFilter.SHONEN -> 2134
        MangaGenreFilter.SPORT -> 2129
        MangaGenreFilter.SEINEN -> 2138
        MangaGenreFilter.TRAGEDY -> 2153
        MangaGenreFilter.THRILLER -> 2150
        MangaGenreFilter.HORROR -> 2125
        MangaGenreFilter.FANTASY -> 2131
        MangaGenreFilter.SCHOOL -> 2127
        MangaGenreFilter.ECCHI -> 2149
    }

    private fun buildFilterParams(filter: CatalogFilter): String {
        if (filter.isEmpty) return ""
        val sb = StringBuilder()
        filter.includedTypes.forEach { sb.append("&includeElementIds=").append(mapTypeElementId(it)) }
        filter.excludedTypes.forEach { sb.append("&excludeElementIds=").append(mapTypeElementId(it)) }
        filter.includedGenres.forEach { sb.append("&includeElementIds=").append(mapGenreElementId(it)) }
        filter.excludedGenres.forEach { sb.append("&excludeElementIds=").append(mapGenreElementId(it)) }
        return sb.toString()
    }

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> =
        getPopular(language, page, CatalogFilter())

    override suspend fun getPopular(
        language: MangaLanguage,
        page: Int,
        filter: CatalogFilter
    ): List<MangaItem> {
        if (language == MangaLanguage.EN) return emptyList()
        val offset = ((page - 1).coerceAtLeast(0)) * 50
        val extra = buildFilterParams(filter)
        try {
            val raw = getWithMirrorFallback("/api/catalog/search?sortType=POPULARITY&offset=$offset$extra")
            val parsed = parseCatalogApi(raw)
            if (parsed.isNotEmpty() || !filter.isEmpty) return parsed
        } catch (_: Exception) {
        }
        if (page > 1 || !filter.isEmpty) return emptyList()
        val html = getWithMirrorFallback("/")
        return parseCards(html)
    }

    override suspend fun search(query: String, language: MangaLanguage, page: Int): List<MangaItem> =
        search(query, language, page, CatalogFilter())

    override suspend fun search(
        query: String,
        language: MangaLanguage,
        page: Int,
        filter: CatalogFilter
    ): List<MangaItem> {
        if (language == MangaLanguage.EN) return emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val offset = ((page - 1).coerceAtLeast(0)) * 50
        val extra = buildFilterParams(filter)
        try {
            val raw = getWithMirrorFallback("/api/catalog/search?q=$encoded&offset=$offset$extra")
            val parsed = parseCatalogApi(raw)
            if (parsed.isNotEmpty() || !filter.isEmpty) return parsed
        } catch (_: Exception) {
        }
        if (page > 1) return emptyList()
        val raw = getWithMirrorFallback("/search/suggestion?query=$encoded")
        return parseSuggestions(raw)
    }

    private fun parseCatalogApi(raw: String): List<MangaItem> {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val root = JsonParser.parseString(trimmed).asJsonObject
        val arr = root.getAsJsonArray("list") ?: return emptyList()
        val items = mutableListOf<MangaItem>()
        for (el in arr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val elemId = obj.obj("elementId")
            val slug = elemId?.str("linkName").orEmpty().trimStart('/')
            val title = obj.str("name").trim()
            if (slug.isBlank() || title.isBlank()) continue

            val coverRaw = obj.str("picUrl")
            val cover = when {
                coverRaw.isBlank() -> ""
                coverRaw.startsWith("http://") || coverRaw.startsWith("https://") -> coverRaw
                coverRaw.startsWith("//") -> "https:$coverRaw"
                else -> "$activeBaseUrl/${coverRaw.trimStart('/')}"
            }
            val rateRaw = obj.obj("rating")?.str("rate").orEmpty()
            val rating = rateRaw.toDoubleOrNull()?.let { String.format(java.util.Locale.US, "%.1f", it) }.orEmpty()
            val status = obj.obj("category")?.str("name").orEmpty()

            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = slug,
                    title = title,
                    coverUrl = cover,
                    language = MangaLanguage.RU,
                    contentType = info.contentType,
                    rating = rating,
                    status = status,
                    extraRef = "$activeBaseUrl/$slug"
                )
            )
        }
        return items
    }

    private fun parseSuggestions(raw: String): List<MangaItem> {
        val root = JsonParser.parseString(raw).asJsonObject
        val arr = root.getAsJsonArray("suggestions") ?: return emptyList()
        val items = mutableListOf<MangaItem>()
        for (el in arr) {
            val obj = el.asJsonObject
            val link = obj.str("link")
            if (link.isBlank() || link.startsWith("/person") || link.startsWith("/list")) continue
            val fullOrRel = if (link.startsWith("http")) link else "$activeBaseUrl$link"
            val slug = link.removePrefix(activeBaseUrl).trimStart('/')
            val title = obj.str("value")
            if (title.isBlank()) continue
            val thumb = obj.str("thumbnail")
            val rate = obj.str("rate").take(3)
            val altNames = obj.getAsJsonArray("names")?.firstOrNull()?.asString.orEmpty()
            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = slug,
                    title = title,
                    altTitle = altNames,
                    coverUrl = thumb,
                    language = MangaLanguage.RU,
                    contentType = info.contentType,
                    rating = rate,
                    extraRef = fullOrRel
                )
            )
        }
        return items
    }

    private fun parseCards(html: String): List<MangaItem> {
        val doc = Jsoup.parse(html, activeBaseUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<MangaItem>()

        for (tile in doc.select("a.entity-card-tile, div.tile")) {
            val linkEl = if (tile.tagName() == "a") tile else tile.selectFirst("a[href]") ?: continue
            val href = linkEl.attr("href")
            if (href.isBlank() || href.startsWith("#") || href.contains("/list") || href.contains("/internal")) continue
            val absUrl = linkEl.absUrl("href").ifBlank { "$activeBaseUrl$href" }
            val slug = href.removePrefix(activeBaseUrl).trimStart('/').substringBefore("?")
            if (slug.isBlank() || slug.contains("/") || !seen.add(slug)) continue

            val img = tile.selectFirst("img")
            val cover = img?.attr("data-src")?.ifBlank { img.attr("data-original") }
                ?.ifBlank { img.attr("src") }.orEmpty()
            val title = tile.selectFirst(".entity-card-tile__title, h3 a, h3")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: img?.attr("alt")?.trim()?.takeIf { it.isNotBlank() }
                ?: continue
            val rating = tile.selectFirst("app-user-rating-value span, .rating-badge span, .compact-rate")?.text()?.trim().orEmpty()

            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = slug,
                    title = title,
                    coverUrl = cover,
                    language = MangaLanguage.RU,
                    contentType = info.contentType,
                    rating = rating,
                    extraRef = absUrl
                )
            )
        }
        return items
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val slug = manga.id.trimStart('/')
        val candidateUrls = buildList {
            if (manga.extraRef.startsWith("http")) add(manga.extraRef)
            add("$activeBaseUrl/$slug")
            mirrors.forEach { m -> add("${m.trimEnd('/')}/$slug") }
        }.distinct()

        var finalUrl = candidateUrls.first()
        var html = ""
        var lastError: Exception? = null
        for (url in candidateUrls) {
            try {
                val res = fetchPageFollowingGroupLeRedirects(url)
                finalUrl = res.first
                html = res.second
                if (html.isNotBlank()) break
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (html.isBlank()) {
            throw lastError ?: IOException("Не удалось открыть тайтл на ${info.name}")
        }

        val pageOrigin = Regex("^(https?://[^/]+)").find(finalUrl)?.groupValues?.get(1) ?: activeBaseUrl
        val doc = Jsoup.parse(html, pageOrigin)

        // Extract optional user_hash for authenticated GroupLe chapters (?d=<hash>&mtr=true)
        val userHashScript = doc.selectFirst("script:containsData(user_hash)")?.data().orEmpty()
        val foundHash = Regex("""user_hash\s*=\s*['"]([A-Za-z0-9_-]+)['"]""").find(userHashScript)?.groupValues?.get(1).orEmpty()
        if (foundHash.isNotBlank()) cachedUserHash = foundHash
        val chapterQuery = if (cachedUserHash.isNotBlank()) "?d=$cachedUserHash&mtr=true" else "?mtr=true"

        val description = doc.selectFirst("div[itemprop=description].content-reset, .manga-description, [itemprop=description], .subject-description")
            ?.text()?.trim().orEmpty()
        val altTitle = doc.select("#alt-names-dialog .modal-body .py-1")
            .map { it.text().trim() }
            .firstOrNull { it.isNotBlank() && it != manga.title }
            .orEmpty()
            .ifBlank { manga.altTitle }
        val author = doc.select(".cr-main-person-item__name a, .elem_author a, .elem_screenwriter a")
            .eachText().distinct().joinToString(", ")
        val genres = doc.select(".creation-element-tags__item span:not(.text-secondary), .elem_genre a, .elem_tag a")
            .eachText().distinct().take(12)
        val cover = doc.selectFirst(".cr-hero-poster__img, .picture-fotorama img, .subject-cover img, meta[property=og:image]")
            ?.let { it.attr("data-full").ifBlank { it.attr("src") }.ifBlank { it.attr("data-src") }.ifBlank { it.attr("content") } }
            .orEmpty().ifBlank { manga.coverUrl }

        // Check copyright removal notice -> return 0 chapters so MangaDetails auto-switches to another site
        val copyrightRemoved = doc.selectFirst(".alert.alert-warning:contains(Запрещена публикация)") != null
        val chapters = mutableListOf<ChapterItem>()
        if (!copyrightRemoved) {
            val seenCh = HashSet<String>()
            val rows = doc.select("tr.item-row")
            if (rows.isNotEmpty()) {
                for (row in rows) {
                    val a = row.selectFirst("a.chapter-link") ?: continue
                    val rawHref = a.attr("href")
                    if (!rawHref.contains("/vol")) continue
                    val cleanHref = rawHref.substringBefore("?").substringBefore("#")
                    val abs = a.absUrl("href").substringBefore("?").substringBefore("#")
                        .ifBlank { "$pageOrigin$cleanHref" }
                    if (!seenCh.add(cleanHref)) continue

                    val text = a.ownText().ifBlank { a.text() }.trim()
                    val volMatch = Regex("/vol([^/]+)/([^/?#]+)").find(cleanHref)
                    val vol = row.attr("data-vol").ifBlank { volMatch?.groupValues?.getOrNull(1).orEmpty() }
                    val numFromAttr = row.selectFirst("td.item-title")?.attr("data-num")
                        ?.toDoubleOrNull()?.let { v ->
                            val scaled = v / 10.0
                            if (scaled % 1.0 == 0.0) scaled.toInt().toString() else scaled.toString()
                        }.orEmpty()
                    val chNum = numFromAttr.ifBlank { volMatch?.groupValues?.getOrNull(2).orEmpty() }
                    val date = row.selectFirst("td.date, td.d-none:last-of-type")?.text()?.trim().orEmpty()
                    val scanlator = a.attr("title").trim()
                    val isPaid = a.hasClass("chapter-paid") ||
                        row.selectFirst("td.date.text-info, .fa-coins, .fa-lock, .chapter-paid") != null

                    chapters.add(
                        ChapterItem(
                            sourceId = info.id,
                            mangaId = manga.id,
                            id = cleanHref.trimStart('/'),
                            title = text,
                            number = chNum,
                            volume = vol,
                            language = MangaLanguage.RU,
                            contentType = info.contentType,
                            scanlator = scanlator,
                            date = date,
                            isPaid = isPaid,
                            extraRef = "$abs$chapterQuery"
                        )
                    )
                }
            } else {
                // Fallback for LibreBook / SelfLib / older markup
                for (a in doc.select("a.chapter-link")) {
                    val rawHref = a.attr("href")
                    if (!rawHref.contains("/vol")) continue
                    val cleanHref = rawHref.substringBefore("?").substringBefore("#")
                    val abs = a.absUrl("href").substringBefore("?").substringBefore("#")
                        .ifBlank { "$pageOrigin$cleanHref" }
                    if (!seenCh.add(cleanHref)) continue
                    val volMatch = Regex("/vol([^/]+)/([^/?#]+)").find(cleanHref)
                    val isPaid = a.hasClass("chapter-paid") || a.selectFirst(".fa-coins, .fa-lock") != null
                    chapters.add(
                        ChapterItem(
                            sourceId = info.id,
                            mangaId = manga.id,
                            id = cleanHref.trimStart('/'),
                            title = a.text().trim(),
                            number = volMatch?.groupValues?.getOrNull(2).orEmpty(),
                            volume = volMatch?.groupValues?.getOrNull(1).orEmpty(),
                            language = MangaLanguage.RU,
                            contentType = info.contentType,
                            isPaid = isPaid,
                            extraRef = "$abs$chapterQuery"
                        )
                    )
                }
            }
        }

        return MangaDetails(
            manga = manga.copy(altTitle = altTitle, coverUrl = cover, contentType = info.contentType, extraRef = finalUrl),
            description = description.ifBlank { "Описание отсутствует." },
            author = author,
            genres = genres,
            chapters = chapters
        )
    }

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> {
        if (info.contentType == ContentType.RANOBE) return emptyList()
        val rawBaseUrl = chapter.extraRef.ifBlank { "$activeBaseUrl/${chapter.id}" }
        val initialOrigin = Regex("^(https?://[^/]+)").find(rawBaseUrl)?.groupValues?.get(1) ?: activeBaseUrl

        var lastAuthError: Exception? = null
        var lastError: Exception? = null

        for (attempt in 0..2) {
            val url = buildChapterUrl(rawBaseUrl)

            val fetchResult = try {
                chapterFetchMutex.withLock {
                    val sinceLast = System.currentTimeMillis() - lastChapterFetchAtMs
                    if (sinceLast in 0L..349L) {
                        delay(350L - sinceLast)
                    }
                    try {
                        fetchPageFollowingGroupLeRedirects(url)
                    } finally {
                        lastChapterFetchAtMs = System.currentTimeMillis()
                    }
                }
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                val isAuthOr404 = msg.contains("404") || msg.contains("401") || msg.contains("403")
                val isTransient = isAuthOr404 || msg.contains("429") || msg.contains("500") ||
                    msg.contains("502") || msg.contains("503") || msg.contains("504") ||
                    e is IOException

                if (attempt < 2 && isTransient) {
                    if (isAuthOr404) {
                        val failedOrigin = Regex("(https?://[^/\\s]+)").find(msg)?.groupValues?.get(1) ?: initialOrigin
                        refreshGroupLeSsoSession(failedOrigin, force = attempt > 0)
                        if (failedOrigin != initialOrigin) {
                            refreshGroupLeSsoSession(initialOrigin, force = attempt > 0)
                        }
                        refreshUserHashFromTitle(failedOrigin, chapter.mangaId)
                    }
                    delay(if (attempt == 0) 650L else 1500L)
                    lastError = e
                    continue
                }
                if (isAuthOr404) {
                    throw IOException("Глава недоступна на ${info.name} (HTTP 404). Попробуйте обновить вход в Меню → Аккаунты или переключите сайт в карточке тайтла.")
                }
                throw e
            }

            val (finalUrl, html) = fetchResult
            val pageOrigin = Regex("^(https?://[^/]+)").find(finalUrl)?.groupValues?.get(1) ?: initialOrigin
            val foundHash = extractUserHash(html)
            if (foundHash.isNotBlank()) cachedUserHash = foundHash

            val doc = Jsoup.parse(html, pageOrigin)

            if (doc.selectFirst("form.purchase-form") != null || html.contains("требуется премиум", ignoreCase = true)) {
                throw IOException("Эта глава платная на ${info.name}. Переключите сайт в карточке тайтла.")
            }

            val readerScript = doc.select("script").firstOrNull { s ->
                val d = s.data()
                d.contains("rm_h.readerInit(") || d.contains("rm_h.readerDoInit(")
            }?.data() ?: html

            val initIdx = readerScript.indexOf("rm_h.readerInit(").takeIf { it >= 0 }
                ?: readerScript.indexOf("rm_h.readerDoInit(").takeIf { it >= 0 }
                ?: readerScript.indexOf("rm_h.readerInit")

            if (initIdx < 0) {
                if (attempt < 2) {
                    refreshGroupLeSsoSession(pageOrigin, force = true)
                    refreshUserHashFromTitle(pageOrigin, chapter.mangaId)
                    delay(if (attempt == 0) 650L else 1500L)
                    continue
                }
                return emptyList()
            }

            val arrStart = findNestedArrayStart(readerScript, initIdx)
            val arrEnd = if (arrStart >= 0) findMatchingArrayEnd(readerScript, arrStart) else -1
            if (arrStart < 0 || arrEnd < 0) {
                if (attempt < 2) {
                    refreshGroupLeSsoSession(pageOrigin, force = true)
                    refreshUserHashFromTitle(pageOrigin, chapter.mangaId)
                    delay(if (attempt == 0) 650L else 1500L)
                    continue
                }
                return emptyList()
            }
            val block = readerScript.substring(arrStart, arrEnd + 1)

            if (block.contains("/static/deleted")) {
                if (attempt < 2) {
                    refreshGroupLeSsoSession(pageOrigin, force = true)
                    refreshUserHashFromTitle(pageOrigin, chapter.mangaId)
                    delay(if (attempt == 0) 650L else 1500L)
                    lastAuthError = IOException("Для просмотра этой главы на ${info.name} требуется вход в аккаунт (Меню → Аккаунты) или смена сайта.")
                    continue
                }
                throw IOException("Для просмотра этой главы на ${info.name} требуется вход в аккаунт (Меню → Аккаунты) или смена сайта.")
            }

            // Parse backup image CDN servers from 4th arg of rm_h.readerInit(chapterInfo, pics, isWeb, servers, ...)
            val isUserVip = html.contains("current_user_vip = true", ignoreCase = true) ||
                html.contains("current_user_vip=true", ignoreCase = true)
            val afterPics = readerScript.substring(arrEnd + 1, minOf(readerScript.length, arrEnd + 4000))
            val backupServers = extractReaderServers(afterPics)
            val pages = buildPagesFromBlock(block, backupServers, pageOrigin, isUserVip = isUserVip)
            if (pages.isNotEmpty()) return pages
            if (attempt < 2) {
                delay(700L)
            }
        }

        throw lastAuthError ?: lastError ?: IOException("Не удалось загрузить страницы главы на ${info.name}.")
    }

    internal fun buildPagesFromBlock(
        block: String,
        backupServers: List<String>,
        pageOrigin: String,
        isUserVip: Boolean = false
    ): List<PageItem> {
        val tuples = parseJsTuples(block)
        val pages = mutableListOf<PageItem>()

        fun encodeUnsafePathChars(url: String): String {
            val qIdx = url.indexOf('?')
            val pathPart = if (qIdx >= 0) url.substring(0, qIdx) else url
            val queryPart = if (qIdx >= 0) url.substring(qIdx) else ""
            val encodedPath = pathPart
                .replace(" ", "%20")
                .replace("#", "%23")
            return encodedPath + queryPart
        }

        fun joinParts(a: String, b: String): String {
            if (a.isBlank()) return b
            if (b.isBlank()) return a
            return "${a.trimEnd('/')}/${b.trimStart('/')}"
        }

        fun normalizeRawUrl(raw: String): String {
            var u = raw.trim()
            if (u.isBlank()) return ""
            if (!u.contains("://")) {
                u = when {
                    u.startsWith("//") -> "https:$u"
                    u.startsWith("/") -> "$pageOrigin$u"
                    else -> "https://$u"
                }
            }
            return encodeUnsafePathChars(u)
        }

        tuples.forEachIndexed { idx, g ->
            if (g.size < 3) return@forEachIndexed
            val host = g[0].trim()
            val middle = g[1].trim()
            val end = g[2].trim()
            val altNonVip = g.getOrNull(5).orEmpty().trim()
            if (end.isBlank() && altNonVip.isBlank()) return@forEachIndexed

            // Follow Keiyoushi GroupLe & official rm_h.readerInit formula:
            // - middle blank + /static/ -> pageOrigin + end
            // - middle endsWith("/manga/") -> host + end
            // - middle starts with protocol/scheme (http://, https://, //) -> middle + host + end
            // - host starts with protocol/scheme -> host + (optional middle) + end
            val rawCombined = when {
                end.startsWith("http://") || end.startsWith("https://") -> end
                middle.isBlank() && end.startsWith("/static/") -> "$pageOrigin$end"
                middle.endsWith("/manga/") -> joinParts(host, end)
                middle.startsWith("http://") || middle.startsWith("https://") || middle.startsWith("//") ->
                    middle + host + end
                host.startsWith("http://") || host.startsWith("https://") || host.startsWith("//") ->
                    if (middle.isBlank() || end.startsWith(middle)) joinParts(host, end)
                    else joinParts(joinParts(host, middle), end)
                else -> middle + host + end
            }

            val rawNormalizedMain = normalizeRawUrl(rawCombined)
            val signedMain = rawNormalizedMain.replace("//resh", "//h")
            val signedAltNonVip = if (
                altNonVip.startsWith("http://") || altNonVip.startsWith("https://") || altNonVip.startsWith("//")
            ) {
                normalizeRawUrl(altNonVip).replace("//resh", "//h")
            } else {
                ""
            }

            // Match official application_reader.js:
            //   l = g[0] + g[2]; if (g[5] && !window.current_user_vip) l = g[5];
            // Keep the other one as immediate fallback so both VIP and non-VIP URLs are covered!
            val baseSigned = if (!isUserVip && signedAltNonVip.isNotBlank()) {
                signedAltNonVip
            } else {
                signedMain.ifBlank { signedAltNonVip }
            }
            val secondarySigned = if (baseSigned == signedAltNonVip) signedMain else signedAltNonVip
            if (baseSigned.isBlank()) return@forEachIndexed

            // Match official preparePicUrl: strip '?' on one-way.work, keep signed as immediate fallback
            val primaryUrl = if (baseSigned.contains("one-way.work", ignoreCase = true)) {
                baseSigned.substringBefore("?")
            } else {
                baseSigned
            }

            val fallbacks = linkedSetOf<String>()
            fun addCandidate(u: String) {
                val clean = u.trim()
                if (clean.startsWith("http") && clean != primaryUrl) {
                    fallbacks.add(clean)
                }
            }

            // 1. Signed / query-stripped / original //resh variants of primary
            addCandidate(baseSigned)
            addCandidate(baseSigned.substringBefore("?"))
            if (rawNormalizedMain != signedMain) {
                addCandidate(rawNormalizedMain.substringBefore("?"))
                addCandidate(rawNormalizedMain)
            }
            if (primaryUrl.contains("://res")) {
                addCandidate(primaryUrl.replace("://res", "://"))
            }

            // 2. Alternate URL (g[0]+g[2] if g[5] was primary, or g[5] if g[0]+g[2] was primary)
            if (secondarySigned.isNotBlank() && secondarySigned != baseSigned) {
                if (secondarySigned.contains("one-way.work", ignoreCase = true)) {
                    addCandidate(secondarySigned.substringBefore("?"))
                    addCandidate(secondarySigned)
                } else {
                    addCandidate(secondarySigned)
                    addCandidate(secondarySigned.substringBefore("?"))
                }
            }

            // 3. Swap origin across all backup servers in rm_h.servers (matching official reloadWrongPicture)
            val pathSourceForMirrors = signedMain.ifBlank { baseSigned }
            val relPathStart = pathSourceForMirrors.indexOf('/', startIndex = 10)
            if (relPathStart > 0 && backupServers.isNotEmpty()) {
                val relPathWithQuery = pathSourceForMirrors.substring(relPathStart + 1)
                val relPathNoQuery = relPathWithQuery.substringBefore("?")
                for (srv in backupServers) {
                    val srvBase = srv.trimEnd('/')
                    if (srvBase.contains("one-way.work", ignoreCase = true)) {
                        addCandidate("$srvBase/$relPathNoQuery")
                        addCandidate("$srvBase/$relPathWithQuery")
                    } else {
                        addCandidate("$srvBase/$relPathWithQuery")
                        addCandidate("$srvBase/$relPathNoQuery")
                    }
                }
            }

            pages.add(
                PageItem(
                    index = idx,
                    imageUrl = primaryUrl,
                    referer = "$pageOrigin/",
                    fallbackUrls = fallbacks.take(12)
                )
            )
        }
        return pages
    }

    /**
     * Finds the opening '[' of the nested pics array `[[...]]` starting from `fromIdx`,
     * tolerating whitespace/newlines between the outer '[' and inner '['.
     */
    private fun findNestedArrayStart(src: String, fromIdx: Int): Int {
        var i = fromIdx.coerceAtLeast(0)
        while (i < src.length) {
            if (src[i] == '[') {
                var j = i + 1
                while (j < src.length && src[j].isWhitespace()) j++
                if (j < src.length && src[j] == '[') {
                    return i
                }
            }
            i++
        }
        return -1
    }

    /**
     * Finds the matching closing ']' for a JS array starting at `startIdx`, safely skipping quoted strings.
     */
    private fun findMatchingArrayEnd(src: String, startIdx: Int): Int {
        var depth = 0
        var inQuote: Char? = null
        var escaped = false
        for (i in startIdx until src.length) {
            val ch = src[i]
            if (inQuote != null) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == inQuote) {
                    inQuote = null
                }
                continue
            }
            when (ch) {
                '\'', '"' -> inQuote = ch
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    /**
     * Quote-aware parser for JS nested array `[['server', 'prefix', "path'with'quote", w, h, 'alt'], ...]`.
     * Never breaks when filenames contain apostrophes or commas inside quotes.
     */
    private fun parseJsTuples(arrayBlock: String): List<List<String>> {
        val result = mutableListOf<List<String>>()
        var i = 0
        val len = arrayBlock.length
        while (i < len) {
            if (arrayBlock[i] == '[' && i > 0) {
                val end = findMatchingArrayEnd(arrayBlock, i)
                if (end > i) {
                    val inner = arrayBlock.substring(i + 1, end)
                    val fields = mutableListOf<String>()
                    val cur = StringBuilder()
                    var quote: Char? = null
                    var escaped = false
                    for (c in inner) {
                        if (quote != null) {
                            if (escaped) {
                                cur.append(c)
                                escaped = false
                            } else if (c == '\\') {
                                escaped = true
                            } else if (c == quote) {
                                quote = null
                            } else {
                                cur.append(c)
                            }
                        } else {
                            when (c) {
                                '\'', '"' -> quote = c
                                ',' -> {
                                    fields.add(cur.toString().trim())
                                    cur.setLength(0)
                                }
                                else -> cur.append(c)
                            }
                        }
                    }
                    fields.add(cur.toString().trim())
                    if (fields.size >= 3) {
                        result.add(fields)
                    }
                    i = end + 1
                    continue
                }
            }
            i++
        }
        return result
    }

    internal fun extractReaderServers(afterPicsJs: String): List<String> {
        val callEnd = afterPicsJs.indexOf(");").takeIf { it > 0 } ?: afterPicsJs.length
        val slice = afterPicsJs.substring(0, callEnd)
        val found = linkedSetOf<String>()
        // Match both quoted ("path":"...", 'path':'...') and unquoted JS object keys (path:"...")
        val pathRegex = Regex("""(?:["']?path["']?)\s*:\s*["']((?:https?:)?//[^"']+)["']""")
        pathRegex.findAll(slice).forEach { m ->
            var u = m.groupValues[1].trim()
            if (u.startsWith("//")) u = "https:$u"
            if (u.startsWith("http")) found.add(u.replace("//resh", "//h"))
        }
        // Also capture bare CDN mirror strings if passed as a plain string array
        val bareCdnRegex = Regex("""["']((?:https?:)?//[^"']*(?:one-way\.work|rmr\.rocks|mread\.ru|grouple\.co|zazaza\.me)[^"']*)["']""")
        bareCdnRegex.findAll(slice).forEach { m ->
            var u = m.groupValues[1].trim()
            if (u.startsWith("//")) u = "https:$u"
            if (u.startsWith("http")) found.add(u.replace("//resh", "//h"))
        }
        return found.toList()
    }

    override suspend fun getChapterText(chapter: ChapterItem): List<String> {
        val rawBaseUrl = chapter.extraRef.ifBlank { "$activeBaseUrl/${chapter.id}" }
        val initialOrigin = Regex("^(https?://[^/]+)").find(rawBaseUrl)?.groupValues?.get(1) ?: activeBaseUrl
        val (finalUrl, html) = try {
            fetchPageFollowingGroupLeRedirects(buildChapterUrl(rawBaseUrl))
        } catch (e: Exception) {
            if (e.message?.contains("404") == true) {
                refreshGroupLeSsoSession(initialOrigin, force = true)
                refreshUserHashFromTitle(initialOrigin, chapter.mangaId)
                fetchPageFollowingGroupLeRedirects(buildChapterUrl(rawBaseUrl))
            } else {
                throw e
            }
        }
        val doc = Jsoup.parse(html, finalUrl)
        val container = doc.selectFirst(".b-chapter-content__main, .b-chapter-content, #chapterText, .chapter-text")
            ?: doc.body()
        container.select("script, style, .ad, .co_ba, .comments").remove()
        val paragraphs = container.select("p, h2, h3, blockquote")
            .map { it.text().trim() }
            .filter { it.length > 1 }
        return if (paragraphs.isNotEmpty()) {
            paragraphs
        } else {
            container.text().split("\n").map { it.trim() }.filter { it.isNotBlank() }
        }
    }
}
