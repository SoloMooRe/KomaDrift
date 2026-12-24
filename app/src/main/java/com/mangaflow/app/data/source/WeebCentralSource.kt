package com.mangaflow.app.data.source

import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.SourceInfo
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.net.URLEncoder

class WeebCentralSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "weebcentral",
        name = "WeebCentral",
        baseUrl = "https://weebcentral.com",
        loginUrl = "https://weebcentral.com/login",
        languages = setOf(MangaLanguage.EN),
        supportsDirectLogin = false,
        supportsTokenAuth = false,
        description = "Большая английская библиотека манги и официальных сканов"
    )

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU) return emptyList()
        val offset = (page - 1) * 24
        val url = "${info.baseUrl}/search/data?limit=24&offset=$offset&sort=Popularity&order=Descending&official=Any&anime=Any&adult=Any&display_mode=Full+Display"
        return parseSearchHtml(client.getString(url))
    }

    override suspend fun search(query: String, language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU) return emptyList()
        val offset = (page - 1) * 24
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${info.baseUrl}/search/data?limit=24&offset=$offset&text=$encoded&sort=Best+Match&order=Descending&official=Any&anime=Any&adult=Any&display_mode=Full+Display"
        return parseSearchHtml(client.getString(url))
    }

    private fun parseSearchHtml(html: String): List<MangaItem> {
        val doc = Jsoup.parse(html, info.baseUrl)
        val articles = doc.select("article.bg-base-300")
        val items = mutableListOf<MangaItem>()
        for (article in articles) {
            val link = article.selectFirst("a[href*=/series/]") ?: continue
            val absUrl = link.absUrl("href").ifBlank { link.attr("href") }
            val seriesMatch = Regex("/series/([A-Za-z0-9]+)").find(absUrl) ?: continue
            val seriesId = seriesMatch.groupValues[1]

            val titleEl = article.selectFirst("a.link.link-hover")
                ?: article.selectFirst("section:nth-of-type(2) a")
                ?: link
            val title = titleEl.text().trim().ifBlank {
                absUrl.substringAfterLast("/").replace("-", " ")
            }

            val coverUrl = article.selectFirst("picture source")?.attr("srcset")
                ?.substringBefore(" ")
                ?.takeIf { it.isNotBlank() }
                ?: article.selectFirst("img")?.absUrl("src").orEmpty()

            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = seriesId,
                    title = title,
                    coverUrl = coverUrl,
                    language = MangaLanguage.EN,
                    extraRef = absUrl
                )
            )
        }
        return items
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val seriesUrl = manga.extraRef.ifBlank { "${info.baseUrl}/series/${manga.id}" }
        var description = ""
        var author = ""
        var status = ""
        val genres = mutableListOf<String>()

        try {
            val html = client.getString(seriesUrl)
            val doc = Jsoup.parse(html, info.baseUrl)
            description = doc.selectFirst("section p.whitespace-pre-line")?.text()?.trim()
                ?: doc.select("li:contains(Description) p").text().trim()
            author = doc.select("li:contains(Author) a").eachText().joinToString(", ")
            status = doc.select("li:contains(Status) a").text().trim()
            doc.select("li:contains(Tags) a").forEach { a ->
                val t = a.text().trim()
                if (t.isNotBlank()) genres.add(t)
            }
        } catch (_: Exception) {
        }

        val chaptersHtml = client.getString("${info.baseUrl}/series/${manga.id}/full-chapter-list")
        val chDoc = Jsoup.parse(chaptersHtml, info.baseUrl)
        val chapters = chDoc.select("a[href*=/chapters/]").mapNotNull { a ->
            val href = a.attr("href")
            val chId = Regex("/chapters/([A-Za-z0-9]+)").find(href)?.groupValues?.get(1) ?: return@mapNotNull null
            val label = a.selectFirst("span.grow > span")?.text()?.trim()
                ?: a.text().trim().substringBefore("Last Read").trim()
            val date = a.selectFirst("time")?.attr("datetime")?.take(10).orEmpty()
            val numMatch = Regex("([0-9]+(?:\\.[0-9]+)?)").find(label)?.groupValues?.get(1).orEmpty()
            ChapterItem(
                sourceId = info.id,
                mangaId = manga.id,
                id = chId,
                title = label,
                number = numMatch,
                language = MangaLanguage.EN,
                date = date,
                extraRef = chId
            )
        }

        return MangaDetails(
            manga = manga.copy(status = status),
            description = description.ifBlank { "No description available." },
            author = author,
            status = status,
            genres = genres,
            chapters = chapters
        )
    }

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> {
        val chId = chapter.extraRef.ifBlank { chapter.id }
        val url = "${info.baseUrl}/chapters/$chId/images?is_prev=False&current_page=1&reading_style=long_strip"
        val html = client.getString(url)
        val doc = Jsoup.parse(html, info.baseUrl)
        return doc.select("section#chapter-images img, img[alt^=Page]").mapIndexedNotNull { idx, img ->
            val src = img.absUrl("src").ifBlank { img.attr("src") }
            if (src.isBlank() || src.contains("broken_image")) return@mapIndexedNotNull null
            PageItem(
                index = idx,
                imageUrl = src,
                referer = "${info.baseUrl}/"
            )
        }
    }
}
