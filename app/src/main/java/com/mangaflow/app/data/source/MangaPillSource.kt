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

class MangaPillSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "mangapill",
        name = "MangaPill",
        baseUrl = "https://mangapill.com",
        loginUrl = "https://mangapill.com",
        languages = setOf(MangaLanguage.EN),
        supportsDirectLogin = false,
        supportsTokenAuth = false,
        description = "Быстрый англоязычный каталог популярной манги"
    )

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU || page > 1) return emptyList()
        val html = client.getString("${info.baseUrl}/mangas/new")
        return parseCards(html)
    }

    override suspend fun search(query: String, language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU || page > 1) return emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val html = client.getString("${info.baseUrl}/search?q=$encoded")
        return parseCards(html)
    }

    private fun parseCards(html: String): List<MangaItem> {
        val doc = Jsoup.parse(html, info.baseUrl)
        val seen = HashSet<String>()
        val result = mutableListOf<MangaItem>()
        for (a in doc.select("a[href^=/manga/]")) {
            val href = a.attr("href")
            if (!href.matches(Regex("^/manga/\\d+/[^/]+$"))) continue
            if (!seen.add(href)) continue
            val parent = a.parent()
            val img = a.selectFirst("img") ?: parent?.selectFirst("img")
            val cover = img?.attr("data-src")?.ifBlank { img.attr("src") }.orEmpty()
            val title = parent?.selectFirst("div.mt-3, div.font-black, div.leading-tight")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: img?.attr("alt")?.trim()?.takeIf { it.isNotBlank() }
                ?: href.substringAfterLast("/").replace("-", " ").replaceFirstChar { it.uppercase() }
            result.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = href.removePrefix("/manga/"),
                    title = title,
                    coverUrl = cover,
                    language = MangaLanguage.EN,
                    extraRef = "${info.baseUrl}$href"
                )
            )
        }
        return result
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val url = manga.extraRef.ifBlank { "${info.baseUrl}/manga/${manga.id}" }
        val html = client.getString(url)
        val doc = Jsoup.parse(html, info.baseUrl)

        val description = doc.selectFirst("p.text-sm.text--secondary")?.text()?.trim()
            ?: doc.selectFirst("meta[name=description]")?.attr("content").orEmpty()
        val genres = doc.select("a[href^=/search?genre=]").map { it.text().trim() }.filter { it.isNotBlank() }
        val status = doc.select("div:has(> div:containsOwn(Status)) > div:last-child").text().trim()

        val chapters = doc.select("a[href^=/chapters/]").mapNotNull { a ->
            val href = a.attr("href")
            val text = a.text().trim()
            val num = Regex("([0-9]+(?:\\.[0-9]+)?)").find(text)?.groupValues?.get(1).orEmpty()
            ChapterItem(
                sourceId = info.id,
                mangaId = manga.id,
                id = href.removePrefix("/chapters/"),
                title = text,
                number = num,
                language = MangaLanguage.EN,
                extraRef = "${info.baseUrl}$href"
            )
        }

        return MangaDetails(
            manga = manga.copy(status = status),
            description = description.ifBlank { "No description available." },
            status = status,
            genres = genres,
            chapters = chapters
        )
    }

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> {
        val url = chapter.extraRef.ifBlank { "${info.baseUrl}/chapters/${chapter.id}" }
        val html = client.getString(url)
        val doc = Jsoup.parse(html, info.baseUrl)
        return doc.select("img.js-page, chapter-page img").mapIndexedNotNull { idx, img ->
            val src = img.attr("data-src").ifBlank { img.attr("src") }
            if (src.isBlank()) return@mapIndexedNotNull null
            PageItem(
                index = idx,
                imageUrl = src,
                referer = "${info.baseUrl}/"
            )
        }
    }
}
