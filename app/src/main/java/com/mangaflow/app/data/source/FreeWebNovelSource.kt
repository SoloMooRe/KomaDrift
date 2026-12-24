package com.mangaflow.app.data.source

import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.SourceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException

class FreeWebNovelSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "freewebnovel",
        name = "FreeWebNovel",
        baseUrl = "https://freewebnovel.com",
        loginUrl = "https://freewebnovel.com/login",
        languages = setOf(MangaLanguage.EN),
        contentType = ContentType.RANOBE,
        description = "Популярные ранобэ и веб-новеллы на английском языке"
    )

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU) return emptyList()
        val url = if (page <= 1) "${info.baseUrl}/sort/most-popular" else "${info.baseUrl}/sort/most-popular/$page"
        return parseList(client.getString(url))
    }

    override suspend fun search(query: String, language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU || page > 1) return emptyList()
        val html = withContext(Dispatchers.IO) {
            val body = FormBody.Builder().add("searchkey", query.trim()).build()
            val req = Request.Builder()
                .url("${info.baseUrl}/search")
                .header("Referer", "${info.baseUrl}/")
                .post(body)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
        return parseList(html)
    }

    private fun parseList(html: String): List<MangaItem> {
        val doc = Jsoup.parse(html, info.baseUrl)
        val items = mutableListOf<MangaItem>()
        for (row in doc.select("div.li-row")) {
            val link = row.selectFirst("h3.tit a, .pic a") ?: continue
            val href = link.attr("href")
            val abs = link.absUrl("href").ifBlank { "${info.baseUrl}$href" }
            val slug = href.trimStart('/').removePrefix("novel/").removeSuffix(".html")
            val title = row.selectFirst("h3.tit a")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: link.attr("title").trim()
            if (title.isBlank()) continue
            val img = row.selectFirst(".pic img")
            val cover = img?.absUrl("src")?.ifBlank { img.attr("data-src") }.orEmpty()
            val rating = row.selectFirst(".core span")?.text()?.trim().orEmpty()
            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = slug,
                    title = title,
                    coverUrl = cover,
                    language = MangaLanguage.EN,
                    contentType = ContentType.RANOBE,
                    rating = rating,
                    extraRef = abs
                )
            )
        }
        return items
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val url = manga.extraRef.ifBlank { "${info.baseUrl}/novel/${manga.id}" }
        val html = client.getString(url)
        val doc = Jsoup.parse(html, info.baseUrl)

        val description = doc.select(".m-desc .txt .inner p, .m-desc .txt p")
            .eachText().joinToString("\n\n").trim()
        val author = doc.select(".m-imgtxt a[href*=/author/]").eachText().joinToString(", ")
        val genres = doc.select(".m-imgtxt a[href*=/genre/]").eachText().distinct()
        val cover = doc.selectFirst(".m-imgtxt .pic img")?.absUrl("src").orEmpty().ifBlank { manga.coverUrl }

        val seen = HashSet<String>()
        val chapters = doc.select("ul#idData li a, .m-newest2 ul.ul-list5 li a").mapNotNull { a ->
            val href = a.attr("href")
            if (href.isBlank() || !seen.add(href)) return@mapNotNull null
            val abs = a.absUrl("href").ifBlank { "${info.baseUrl}$href" }
            val title = a.attr("title").ifBlank { a.text().trim() }
            val num = Regex("chapter[-\\s_]*([0-9]+(?:\\.[0-9]+)?)", RegexOption.IGNORE_CASE)
                .find(href + " " + title)?.groupValues?.get(1).orEmpty()
            ChapterItem(
                sourceId = info.id,
                mangaId = manga.id,
                id = href.trimStart('/'),
                title = title,
                number = num,
                language = MangaLanguage.EN,
                contentType = ContentType.RANOBE,
                extraRef = abs
            )
        }

        return MangaDetails(
            manga = manga.copy(coverUrl = cover, contentType = ContentType.RANOBE),
            description = description.ifBlank { "No description available." },
            author = author,
            genres = genres,
            chapters = chapters.reversed()
        )
    }

    override suspend fun getChapterText(chapter: ChapterItem): List<String> {
        val url = chapter.extraRef.ifBlank { "${info.baseUrl}/${chapter.id}" }
        val html = client.getString(url)
        val doc = Jsoup.parse(html, info.baseUrl)
        val container = doc.selectFirst("div#article, div.txt, div.m-read .txt") ?: doc.body()
        container.select("script, style, ins, .ads, .sub-nav").remove()
        return container.select("p")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.contains("freewebnovel", ignoreCase = true) }
    }
}
