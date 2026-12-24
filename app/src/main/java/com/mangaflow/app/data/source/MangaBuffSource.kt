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
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder

class MangaBuffSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "mangabuff",
        name = "MangaBuff",
        baseUrl = "https://mangabuff.ru",
        loginUrl = "https://mangabuff.ru/login",
        languages = setOf(MangaLanguage.RU),
        contentType = ContentType.MANGA,
        description = "Крупный русскоязычный каталог манги, манхвы и маньхуа"
    )

    private val baseUrl = "https://mangabuff.ru"
    private val headers = mapOf(
        "Referer" to "$baseUrl/",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    override fun cookieDomains(): List<String> = listOf(baseUrl)

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$baseUrl$trimmed"
            else -> "$baseUrl/$trimmed"
        }
    }

    private fun extractBgUrl(style: String): String {
        val m = Regex("""url\(['"]?([^'")]+)['"]?\)""").find(style) ?: return ""
        return normalizeUrl(m.groupValues[1])
    }

    private fun buildFilterParams(filter: CatalogFilter): String {
        if (filter.isEmpty) return ""
        val sb = StringBuilder()
        filter.types.forEach { t ->
            val id = when (t) {
                MangaTypeFilter.MANGA -> 1
                MangaTypeFilter.OEL -> 2
                MangaTypeFilter.MANHWA -> 3
                MangaTypeFilter.MANHUA -> 4
                MangaTypeFilter.RUMANGA -> 6
                MangaTypeFilter.COMICS -> 7
            }
            sb.append("&type_id[]=").append(id)
        }
        filter.genres.forEach { g ->
            val id = when (g) {
                MangaGenreFilter.ACTION -> 2
                MangaGenreFilter.SCHOOL -> 3
                MangaGenreFilter.MARTIAL_ARTS -> 4
                MangaGenreFilter.HAREM -> 6
                MangaGenreFilter.DETECTIVE -> 9
                MangaGenreFilter.JOSEI -> 10
                MangaGenreFilter.DRAMA -> 12
                MangaGenreFilter.HISTORY -> 13
                MangaGenreFilter.COMEDY -> 14
                MangaGenreFilter.MYSTERY -> 16
                MangaGenreFilter.SLICE_OF_LIFE -> 19
                MangaGenreFilter.TRAGEDY -> 23
                MangaGenreFilter.ADVENTURE -> 24
                MangaGenreFilter.PSYCHOLOGY -> 25
                MangaGenreFilter.ROMANCE -> 26
                MangaGenreFilter.SCIFI -> 27
                MangaGenreFilter.SHONEN -> 29
                MangaGenreFilter.SUPERNATURAL -> 30
                MangaGenreFilter.SHOJO -> 31
                MangaGenreFilter.SPORT -> 32
                MangaGenreFilter.SEINEN -> 33
                MangaGenreFilter.THRILLER -> 34
                MangaGenreFilter.HORROR -> 35
                MangaGenreFilter.FANTASY -> 36
                MangaGenreFilter.ISEKAI -> 36
                MangaGenreFilter.ECCHI -> 38
            }
            sb.append("&genres[]=").append(id)
        }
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
        val extra = buildFilterParams(filter)
        val html = client.getString("$baseUrl/manga?sort=real_views&page=$page$extra", headers)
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
        if (language == MangaLanguage.EN || page > 1) return emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val html = client.getString("$baseUrl/search?type=manga&q=$encoded", headers)
        return parseCards(html)
    }

    private fun parseCards(html: String): List<MangaItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<MangaItem>()

        for (card in doc.select("a.cards__item")) {
            val href = card.absUrl("href").ifBlank { normalizeUrl(card.attr("href")) }
            if (!href.contains("/manga/")) continue
            val slug = href.substringAfter("/manga/").substringBefore("?").substringBefore("#").trim('/')
            if (slug.isBlank() || slug == "top" || !seen.add(slug)) continue

            val title = card.selectFirst(".cards__name")?.text()?.trim().orEmpty()
            if (title.isBlank()) continue

            val imgDiv = card.selectFirst(".cards__img")
            val cover = imgDiv?.attr("style")?.let { extractBgUrl(it) }.orEmpty()
                .ifBlank {
                    card.selectFirst("img")?.let {
                        normalizeUrl(it.attr("data-src").ifBlank { it.attr("src") })
                    }.orEmpty()
                }
            val rating = card.selectFirst(".cards__rating")?.text()?.trim().orEmpty()
            val status = card.selectFirst(".cards__info")?.text()?.trim().orEmpty()

            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = slug,
                    title = title,
                    coverUrl = cover,
                    language = MangaLanguage.RU,
                    contentType = ContentType.MANGA,
                    rating = rating,
                    status = status,
                    extraRef = href
                )
            )
        }
        return items
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val slug = manga.id.trim('/')
        val pageUrl = manga.extraRef.takeIf { it.startsWith("http") } ?: "$baseUrl/manga/$slug"
        val html = client.getString(pageUrl, headers)
        val doc = Jsoup.parse(html, baseUrl)

        val description = doc.selectFirst(".manga__description")?.text()?.trim().orEmpty()
        val cover = doc.selectFirst(".manga__img img, meta[property=og:image]")?.let { el ->
            val raw = el.attr("data-src").ifBlank { el.attr("src") }.ifBlank { el.attr("content") }
            normalizeUrl(raw)
        }.orEmpty().ifBlank { manga.coverUrl }

        val genres = doc.select(".tags__item")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.startsWith("+") && !it.equals("Все", ignoreCase = true) }
            .distinct()
            .take(15)

        val status = doc.select(".manga__middle-links a")
            .map { it.text().trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .ifBlank { manga.status }

        val chapters = mutableListOf<ChapterItem>()
        val seenHrefs = HashSet<String>()
        parseChaptersFromDoc(doc, manga.id, seenHrefs, chapters)

        // Load older chapters (>100) via MangaBuff AJAX endpoint when available
        val hasMoreTrigger = doc.selectFirst(".load-chapters-trigger") != null
        if (hasMoreTrigger) {
            val csrfToken = doc.selectFirst("meta[name=csrf-token]")?.attr("content").orEmpty()
            val numericMangaId = doc.selectFirst(".manga[data-id], [data-manga-id], .bookmark-btn[data-id], [data-id]")
                ?.let { it.attr("data-manga-id").ifBlank { it.attr("data-id") } }
                ?.takeIf { it.all(Char::isDigit) && it.isNotBlank() }
                .orEmpty()

            if (csrfToken.isNotBlank() && numericMangaId.isNotBlank()) {
                try {
                    val moreHtml = loadRemainingChaptersHtml(numericMangaId, csrfToken, pageUrl)
                    if (moreHtml.isNotBlank()) {
                        val moreDoc = Jsoup.parseBodyFragment(moreHtml, baseUrl)
                        parseChaptersFromDoc(moreDoc, manga.id, seenHrefs, chapters)
                    }
                } catch (_: Exception) {
                }
            }
        }

        return MangaDetails(
            manga = manga.copy(coverUrl = cover, status = status),
            description = description.ifBlank { "Описание отсутствует." },
            status = status,
            genres = genres,
            chapters = chapters
        )
    }

    private fun parseChaptersFromDoc(
        doc: Document,
        mangaSlug: String,
        seenHrefs: MutableSet<String>,
        out: MutableList<ChapterItem>
    ) {
        for (a in doc.select("a.chapters__item")) {
            val absUrl = a.absUrl("href").ifBlank { normalizeUrl(a.attr("href")) }.substringBefore("?")
            if (absUrl.isBlank() || !seenHrefs.add(absUrl)) continue

            val relPath = absUrl.substringAfter("/manga/$mangaSlug/", "").trim('/')
            val pathParts = relPath.split("/").filter { it.isNotBlank() }

            val volume = a.selectFirst(".chapters__volume span")?.text()?.trim().orEmpty()
                .ifBlank { pathParts.getOrNull(0).orEmpty() }
            val number = a.attr("data-chapter").trim()
                .ifBlank { a.selectFirst(".chapters__value span")?.text()?.trim().orEmpty() }
                .ifBlank { pathParts.getOrNull(1).orEmpty() }
            val title = a.selectFirst(".chapters__name")?.text()?.trim().orEmpty()
            val date = a.attr("data-chapter-date").trim()
                .ifBlank { a.selectFirst(".chapters__add-date")?.text()?.trim().orEmpty() }
            val isPaid = a.hasClass("chapters__item--paid") || a.selectFirst(".chapters__price, .fa-lock") != null

            out.add(
                ChapterItem(
                    sourceId = info.id,
                    mangaId = mangaSlug,
                    id = relPath.ifBlank { "${volume}_${number}" },
                    title = title,
                    number = number,
                    volume = volume,
                    language = MangaLanguage.RU,
                    contentType = ContentType.MANGA,
                    date = date,
                    isPaid = isPaid,
                    extraRef = absUrl
                )
            )
        }
    }

    private suspend fun loadRemainingChaptersHtml(
        numericMangaId: String,
        csrfToken: String,
        refererUrl: String
    ): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("manga_id", numericMangaId)
            .build()
        val req = Request.Builder()
            .url("$baseUrl/chapters/load")
            .header("X-CSRF-TOKEN", csrfToken)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", refererUrl)
            .header("Origin", baseUrl)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .post(body)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext ""
            val raw = resp.body?.string().orEmpty()
            if (raw.startsWith("{")) {
                val obj = JsonParser.parseString(raw).asJsonObject
                obj.str("content")
            } else {
                raw
            }
        }
    }

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> {
        val chapterUrl = chapter.extraRef.takeIf { it.startsWith("http") }
            ?: "$baseUrl/manga/${chapter.mangaId}/${chapter.id.trimStart('/')}"
        val html = client.getString(chapterUrl, headers)
        val doc = Jsoup.parse(html, baseUrl)

        val imgs = doc.select("div.reader__item img").ifEmpty {
            doc.select(".reader__pages img")
        }
        val pages = mutableListOf<PageItem>()
        imgs.forEachIndexed { idx, img ->
            val src = img.attr("data-src").ifBlank { img.attr("src") }
            val fullUrl = normalizeUrl(src)
            if (fullUrl.startsWith("http")) {
                pages.add(
                    PageItem(
                        index = idx,
                        imageUrl = fullUrl,
                        referer = "$baseUrl/"
                    )
                )
            }
        }
        return pages
    }
}
