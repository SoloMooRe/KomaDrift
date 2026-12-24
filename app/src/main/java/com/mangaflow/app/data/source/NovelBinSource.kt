package com.mangaflow.app.data.source

import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.SourceInfo
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.net.URLEncoder

class NovelBinSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "novelbin",
        name = "NovelBin",
        baseUrl = "https://novelbin.com",
        loginUrl = "https://novelbin.com",
        languages = setOf(MangaLanguage.EN),
        contentType = ContentType.RANOBE,
        description = "Крупный каталог английских ранобэ, сянься и веб-новелл"
    )

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU) return emptyList()
        val url = "${info.baseUrl}/sort/top-view-novel?page=$page"
        return parseList(client.getString(url))
    }

    override suspend fun search(query: String, language: MangaLanguage, page: Int): List<MangaItem> {
        if (language == MangaLanguage.RU) return emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${info.baseUrl}/search?keyword=$encoded&page=$page"
        return parseList(client.getString(url))
    }

    private fun parseList(html: String): List<MangaItem> {
        val doc = Jsoup.parse(html, info.baseUrl)
        val items = mutableListOf<MangaItem>()
        for (row in doc.select("div.list-novel div.row")) {
            val link = row.selectFirst("h3.novel-title a") ?: continue
            val abs = link.absUrl("href").ifBlank { link.attr("href") }
            val slug = abs.substringAfter("/b/").trimEnd('/')
            val title = link.text().trim()
            if (slug.isBlank() || title.isBlank()) continue
            val img = row.selectFirst("img.cover")
            val cover = img?.attr("data-src")?.ifBlank { img.attr("src") }.orEmpty()
            items.add(
                MangaItem(
                    sourceId = info.id,
                    sourceName = info.name,
                    id = slug,
                    title = title,
                    coverUrl = cover,
                    language = MangaLanguage.EN,
                    contentType = ContentType.RANOBE,
                    extraRef = abs
                )
            )
        }
        return items
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val url = manga.extraRef.ifBlank { "${info.baseUrl}/b/${manga.id}" }
        val html = client.getString(url)
        val doc = Jsoup.parse(html, info.baseUrl)

        val description = doc.selectFirst(".desc-text")?.text()?.trim().orEmpty()
        val author = doc.select("ul.info-meta li:contains(Author) a").eachText().joinToString(", ")
        val status = doc.select("ul.info-meta li:contains(Status) a").text().trim()
        val genres = doc.select("ul.info-meta li:contains(Genre) a").eachText()
        val cover = doc.selectFirst(".book img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
            .orEmpty().ifBlank { manga.coverUrl }

        val novelId = doc.selectFirst("[data-novel-id]")?.attr("data-novel-id").orEmpty().ifBlank { manga.id }
        val chHtml = try {
            client.getString("${info.baseUrl}/ajax/chapter-archive?novelId=$novelId")
        } catch (_: Exception) {
            html
        }
        val chDoc = Jsoup.parse(chHtml, info.baseUrl)
        val chapters = chDoc.select("ul.list-chapter li a").mapIndexed { idx, a ->
            val abs = a.absUrl("href").ifBlank { a.attr("href") }
            val title = a.attr("title").ifBlank { a.text().trim() }
            val num = Regex("Chapter\\s*([0-9]+(?:\\.[0-9]+)?)", RegexOption.IGNORE_CASE)
                .find(title)?.groupValues?.get(1) ?: (idx + 1).toString()
            ChapterItem(
                sourceId = info.id,
                mangaId = manga.id,
                id = abs.substringAfterLast("/"),
                title = title,
                number = num,
                language = MangaLanguage.EN,
                contentType = ContentType.RANOBE,
                extraRef = abs
            )
        }

        return MangaDetails(
            manga = manga.copy(coverUrl = cover, status = status, contentType = ContentType.RANOBE),
            description = description.ifBlank { "No description available." },
            author = author,
            status = status,
            genres = genres,
            chapters = chapters.reversed()
        )
    }

    override suspend fun getChapterText(chapter: ChapterItem): List<String> {
        val url = chapter.extraRef
        val html = client.getString(url)
        val doc = Jsoup.parse(html, info.baseUrl)
        val container = doc.selectFirst("#chr-content, .chr-c") ?: doc.body()
        container.select("script, style, ins, .ads").remove()
        return container.select("p")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.contains("novelbin", ignoreCase = true) }
    }
}
