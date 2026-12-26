package com.mangaflow.app.data.source

import com.google.gson.JsonParser
import com.mangaflow.app.data.model.CatalogFilter
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.SourceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.URLEncoder

class ComXSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "comx",
        name = "Com-X",
        baseUrl = "https://com-x.life",
        loginUrl = "https://com-x.life/",
        languages = setOf(MangaLanguage.RU),
        contentType = ContentType.MANGA,
        supportsDirectLogin = true,
        description = "Com-X.life — комиксы, манга, манхва и маньхуа"
    )

    private val baseUrl = "https://com-x.life"
    private val headers = mapOf(
        "Referer" to "$baseUrl/",
        "Origin" to baseUrl,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    override fun cookieDomains(): List<String> = listOf(baseUrl)

    override suspend fun directLogin(username: String, password: String): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            try {
                val form = FormBody.Builder()
                    .add("login_name", username.trim())
                    .add("login_password", password)
                    .add("login", "submit")
                    .build()
                val req = Request.Builder()
                    .url("$baseUrl/")
                    .header("Referer", "$baseUrl/")
                    .header("Origin", baseUrl)
                    .post(form)
                    .build()
                client.newCall(req).execute().use { resp ->
                    val html = resp.body?.string().orEmpty()
                    if (resp.request.url.toString().contains("/_c?")) {
                        return@withContext Result.failure(
                            Exception("Сначала откройте Com-X через встроенный браузер, чтобы пройти проверку сайта.")
                        )
                    }
                    val loggedIn = html.contains("action=logout", ignoreCase = true) ||
                        html.contains("do=logout", ignoreCase = true) ||
                        html.contains("profile__user", ignoreCase = true)
                    if (loggedIn) {
                        Result.success(username.trim() to "")
                    } else {
                        Result.failure(Exception("Неверный логин или пароль. Попробуйте вход через встроенный браузер."))
                    }
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun getAvailableImageServers(): List<ImageServerOption> = listOf(
        ImageServerOption("global", "Основной (img)"),
        ImageServerOption("ru", "Резервный (RU)")
    )

    private fun normalizeUrl(raw: String): String {
        val t = raw.trim()
        if (t.isBlank()) return ""
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.startsWith("//") -> "https:$t"
            t.startsWith("/") -> "$baseUrl$t"
            else -> "$baseUrl/$t"
        }
    }

    private fun ensureNotBlocked(html: String, finalUrl: String) {
        if (finalUrl.contains("/_c?") || (html.contains("noindex,nofollow") && !html.contains("dle-content") && !html.contains("window.__DATA__"))) {
            throw IOException("Com-X требует проверку браузера — нажмите «Открыть в браузере (WebView)», дождитесь загрузки главы и вернитесь в ридер.")
        }
    }

    private suspend fun postCatalog(url: String, sortBy: String): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("dlenewssortby", sortBy)
            .add("dledirection", "desc")
            .add("set_new_sort", "dle_sort_cat_1")
            .add("set_direction_sort", "dle_direction_cat_1")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Referer", "$baseUrl/")
            .header("Origin", baseUrl)
            .post(body)
            .build()
        client.newCall(req).execute().use { resp ->
            val html = resp.body?.string().orEmpty()
            ensureNotBlocked(html, resp.request.url.toString())
            if (!resp.isSuccessful) throw IOException("Com-X HTTP ${resp.code}")
            html
        }
    }

    private suspend fun getDocument(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("Referer", "$baseUrl/")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val html = resp.body?.string().orEmpty()
            ensureNotBlocked(html, resp.request.url.toString())
            if (!resp.isSuccessful) throw IOException("Com-X HTTP ${resp.code}")
            html
        }
    }

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> =
        getPopular(language, page, CatalogFilter())

    override suspend fun getPopular(
        language: MangaLanguage,
        page: Int,
        filter: CatalogFilter
    ): List<MangaItem> {
        if (language == MangaLanguage.EN) return emptyList()
        val url = if (page <= 1) "$baseUrl/comix-read/" else "$baseUrl/comix-read/page/$page/"
        val html = postCatalog(url, "rating")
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
        val encoded = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        val url = "$baseUrl/search/$encoded/page/$page/"
        val html = getDocument(url)
        return parseCards(html)
    }

    private fun parseCards(html: String): List<MangaItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val items = mutableListOf<MangaItem>()
        val seen = HashSet<String>()
        for (el in doc.select("#dle-content > .readed")) {
            val link = el.selectFirst(".readed__title > a") ?: continue
            val href = link.absUrl("href").ifBlank { normalizeUrl(link.attr("href")) }
            val pathId = href.removePrefix(baseUrl).trimStart('/').substringBefore("?")
            if (pathId.isBlank() || !seen.add(pathId)) continue

            val rawTitle = link.ownText().ifBlank { link.text() }.trim()
            val normalizedSep = rawTitle.replace(" / ", " | ")
            val ruTitle = normalizedSep.substringAfterLast(" | ").trim().ifBlank { rawTitle }
            val origTitle = if (normalizedSep.contains(" | ")) {
                normalizedSep.substringBefore(" | ").trim()
            } else {
                ""
            }
            val img = el.selectFirst("img")
            val cover = normalizeUrl(img?.attr("data-src")?.ifBlank { img.attr("src") }.orEmpty())

            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = pathId,
                    title = ruTitle,
                    altTitle = origTitle,
                    coverUrl = cover,
                    language = MangaLanguage.RU,
                    contentType = ContentType.MANGA,
                    extraRef = href
                )
            )
        }
        return items
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val url = manga.extraRef.takeIf { it.startsWith("http") } ?: "$baseUrl/${manga.id.trimStart('/')}"
        val html = getDocument(url)
        val doc = Jsoup.parse(html, baseUrl)

        val title = doc.selectFirst("header.page__header h1")?.text()?.trim().orEmpty().ifBlank { manga.title }
        val origTitle = doc.selectFirst(".page__title-original")?.text()?.trim().orEmpty().ifBlank { manga.altTitle }
        val cover = doc.selectFirst("div.page__poster img")?.let {
            normalizeUrl(it.attr("data-src").ifBlank { it.attr("src") })
        }.orEmpty().ifBlank { manga.coverUrl }
        val description = doc.selectFirst("div.page__text")?.text()?.trim().orEmpty()
        val genres = doc.select("div.page__tags a").eachText().distinct().take(15)
        val author = doc.selectFirst(".page__list > li:has(> div:contains(Автор))")?.let {
            it.selectFirst("a")?.text() ?: it.ownText()
        }.orEmpty().trim()
        val status = doc.selectFirst(".page__list > li:has(> div:contains(Статус))")?.let {
            it.selectFirst("a")?.text() ?: it.ownText()
        }.orEmpty().trim()

        val chapters = mutableListOf<ChapterItem>()
        val scriptData = doc.selectFirst("script:containsData(window.__DATA__)")?.data()
        if (!scriptData.isNullOrBlank()) {
            try {
                val jsonText = scriptData
                    .substringAfter("window.__DATA__ = ")
                    .substringBefore("window.")
                    .substringBeforeLast(";")
                    .trim()
                val root = JsonParser.parseString(jsonText).asJsonObject
                val comicId = root.str("news_id")
                val arr = root.getAsJsonArray("chapters")
                arr?.forEach { chEl ->
                    val chObj = chEl.asJsonObject
                    val chId = chObj.str("id")
                    if (chId.isBlank()) return@forEach
                    val rawName = Parser.unescapeEntities(chObj.str("title"), false)
                        .replace(Regex("\\s{2,}"), " ").trim()
                    val numStr = chObj.str("number").removeSuffix(".0")
                    val date = chObj.str("date")
                    chapters.add(
                        ChapterItem(
                            sourceId = info.id,
                            mangaId = manga.id,
                            id = "${comicId}_$chId",
                            title = rawName,
                            number = numStr,
                            language = MangaLanguage.RU,
                            contentType = ContentType.MANGA,
                            date = date,
                            extraRef = "$baseUrl/reader/$comicId/$chId"
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }

        return MangaDetails(
            manga = manga.copy(title = title, altTitle = origTitle, coverUrl = cover, status = status),
            description = description.ifBlank { "Описание отсутствует." },
            author = author,
            status = status,
            genres = genres,
            chapters = chapters
        )
    }

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> =
        getChapterPages(chapter, null)

    override suspend fun getChapterPages(chapter: ChapterItem, preferredServerId: String?): List<PageItem> {
        val url = chapter.extraRef.takeIf { it.startsWith("http") }
            ?: "$baseUrl/reader/${chapter.id.replace('_', '/')}"
        val html = getDocument(url)
        if (html.contains("Выпуск был удален по требованию правообладателя")) {
            throw IOException("Глава удалена по требованию правообладателя")
        }
        val doc = Jsoup.parse(html, baseUrl)
        val scriptData = doc.selectFirst("script:containsData(window.__DATA__)")?.data()
            ?: throw IOException("Не найдены данные страниц Com-X")
        val jsonText = scriptData
            .substringAfter("window.__DATA__ = ")
            .substringBefore("window.")
            .substringBeforeLast(";")
            .trim()
        val root = JsonParser.parseString(jsonText).asJsonObject
        val hostGlobal = root.str("host").ifBlank { "img.com-x.life" }
        val hostRu = root.str("host_ru").ifBlank { hostGlobal }
        val chosenHost = if (preferredServerId == "ru") hostRu else hostGlobal
        val images = root.getAsJsonArray("images") ?: return emptyList()

        return images.mapIndexedNotNull { idx, el ->
            val path = el.asString.trim()
            if (path.isBlank()) return@mapIndexedNotNull null
            val fullUrl = if (path.startsWith("http")) path else "https://$chosenHost/comix/${path.trimStart('/')}"
            PageItem(index = idx, imageUrl = fullUrl, referer = "$baseUrl/")
        }
    }
}
