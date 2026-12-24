package com.mangaflow.app.data.source

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.mangaflow.app.data.model.CatalogFilter
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaGenreFilter
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.MangaTypeFilter
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.SourceInfo
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * Unified SocialLib (`api.cdnlibs.org`) adapter powering:
 * - MangaLib  (siteId = 1, MANGA)
 * - SlashLib  (siteId = 2, MANGA)
 * - RanobeLib (siteId = 3, RANOBE)
 * - HentaiLib (siteId = 4, MANGA 18+)
 */
class SocialLibSource(
    private val client: OkHttpClient,
    private val siteId: Int,
    private val fallbackImageServer: String,
    override val info: SourceInfo
) : MangaSource {

    private val apiBase = "https://api.cdnlibs.org/api"
    private val apiHeaders = mapOf(
        "Site-Id" to siteId.toString(),
        "Referer" to "${info.baseUrl}/",
        "Origin" to info.baseUrl,
        "Accept" to "application/json"
    )

    @Volatile
    private var cachedServers: List<ImageServerOption>? = null

    override fun cookieDomains(): List<String> = listOf(
        info.baseUrl,
        "https://api.cdnlibs.org",
        "https://auth.lib.social"
    )

    override suspend fun getAvailableImageServers(): List<ImageServerOption> {
        if (info.contentType == ContentType.RANOBE) return emptyList()
        cachedServers?.let { return it }
        return try {
            val raw = client.getString("$apiBase/constants?fields[]=imageServers", apiHeaders)
            val root = JsonParser.parseString(raw).asJsonObject
            val servers = root.obj("data")?.getAsJsonArray("imageServers")
            val result = mutableListOf<ImageServerOption>()
            if (servers != null) {
                for (el in servers) {
                    val obj = el.asJsonObject
                    val id = obj.str("id")
                    val label = obj.str("label").ifBlank { id }
                    val url = obj.str("url").trimEnd('/')
                    val siteIds = obj.getAsJsonArray("site_ids")
                    val matchesSite = siteIds == null || siteIds.any { it.asInt == siteId }
                    if (matchesSite && id != "crop" && url.startsWith("http")) {
                        result.add(ImageServerOption(id = id, label = label, url = url))
                    }
                }
            }
            val finalList = result.distinctBy { it.id }.ifEmpty {
                listOf(ImageServerOption("compress", "Сжатия", fallbackImageServer))
            }
            finalList.also { cachedServers = it }
        } catch (_: Exception) {
            listOf(ImageServerOption("compress", "Сжатия", fallbackImageServer))
        }
    }

    private suspend fun resolveImageServerBase(preferredServerId: String?): String {
        val list = getAvailableImageServers()
        if (!preferredServerId.isNullOrBlank()) {
            list.firstOrNull { it.id == preferredServerId }?.url?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return list.firstOrNull { it.id == "compress" || it.id == "download" }?.url
            ?: list.firstOrNull()?.url
            ?: fallbackImageServer
    }

    private fun buildFilterParams(filter: CatalogFilter): String {
        if (filter.isEmpty) return ""
        val sb = StringBuilder()
        filter.types.forEach { t ->
            val id = when (t) {
                MangaTypeFilter.MANGA -> 1
                MangaTypeFilter.OEL -> 4
                MangaTypeFilter.MANHWA -> 5
                MangaTypeFilter.MANHUA -> 6
                MangaTypeFilter.RUMANGA -> 8
                MangaTypeFilter.COMICS -> 9
            }
            sb.append("&types[]=").append(id)
        }
        filter.genres.forEach { g ->
            val id = when (g) {
                MangaGenreFilter.ACTION -> 34
                MangaGenreFilter.FANTASY -> 69
                MangaGenreFilter.ADVENTURE -> 54
                MangaGenreFilter.ROMANCE -> 56
                MangaGenreFilter.COMEDY -> 47
                MangaGenreFilter.DRAMA -> 43
                MangaGenreFilter.MARTIAL_ARTS -> 35
                MangaGenreFilter.ISEKAI -> 79
                MangaGenreFilter.SCHOOL -> 70
                MangaGenreFilter.SLICE_OF_LIFE -> 52
                MangaGenreFilter.SHONEN -> 61
                MangaGenreFilter.SEINEN -> 64
                MangaGenreFilter.SHOJO -> 59
                MangaGenreFilter.JOSEI -> 41
                MangaGenreFilter.PSYCHOLOGY -> 55
                MangaGenreFilter.DETECTIVE -> 40
                MangaGenreFilter.THRILLER -> 66
                MangaGenreFilter.HORROR -> 67
                MangaGenreFilter.MYSTERY -> 50
                MangaGenreFilter.SCIFI -> 68
                MangaGenreFilter.SUPERNATURAL -> 58
                MangaGenreFilter.HISTORY -> 45
                MangaGenreFilter.SPORT -> 63
                MangaGenreFilter.HAREM -> 37
                MangaGenreFilter.ECCHI -> 72
                MangaGenreFilter.TRAGEDY -> 65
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
        val raw = client.getString("$apiBase/manga?site_id[]=$siteId&page=$page&sort_by=views$extra", apiHeaders)
        return parseList(raw)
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
        val extra = buildFilterParams(filter)
        val raw = client.getString("$apiBase/manga?site_id[]=$siteId&q=$encoded&page=$page$extra", apiHeaders)
        return parseList(raw)
    }

    private fun parseList(raw: String): List<MangaItem> {
        val root = JsonParser.parseString(raw).asJsonObject
        val data = root.getAsJsonArray("data") ?: return emptyList()
        return data.mapNotNull { el ->
            val obj = el.asJsonObject
            val slugUrl = obj.str("slug_url").ifBlank { obj.str("slug") }
            if (slugUrl.isBlank()) return@mapNotNull null
            val rusName = obj.str("rus_name")
            val name = obj.str("name")
            val engName = obj.str("eng_name")
            val displayTitle = rusName.ifBlank { name.ifBlank { engName } }
            val coverObj = obj.obj("cover")
            val coverUrl = coverObj?.str("default")?.ifBlank { coverObj.str("thumbnail") }.orEmpty()
            val rating = obj.obj("rating")?.str("averageFormated").orEmpty()
            val typeLabel = obj.obj("type")?.str("label").orEmpty()
            MangaItem(
                sourceId = info.id,
                sourceName = info.name,
                id = slugUrl,
                title = displayTitle,
                altTitle = engName.ifBlank { name },
                coverUrl = coverUrl,
                language = MangaLanguage.RU,
                contentType = info.contentType,
                rating = rating,
                status = typeLabel,
                extraRef = slugUrl
            )
        }
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val slugUrl = manga.extraRef.ifBlank { manga.id }
        val detailsUrl = "$apiBase/manga/$slugUrl?fields[]=summary&fields[]=genres&fields[]=authors&fields[]=status_id"
        var description = ""
        var author = ""
        var status = manga.status
        val genres = mutableListOf<String>()
        var updatedCover = manga.coverUrl

        try {
            val rawDetails = client.getString(detailsUrl, apiHeaders)
            val data = JsonParser.parseString(rawDetails).asJsonObject.obj("data")
            if (data != null) {
                description = extractRichText(data.get("summary")).joinToString("\n\n")
                data.getAsJsonArray("genres")?.forEach { g ->
                    g.asJsonObject.str("name").takeIf { it.isNotBlank() }?.let { genres.add(it) }
                }
                val authorsArr = data.getAsJsonArray("authors")
                if (authorsArr != null && authorsArr.size() > 0) {
                    author = authorsArr.mapNotNull { it.asJsonObject.str("name").takeIf(String::isNotBlank) }
                        .joinToString(", ")
                }
                data.obj("status")?.str("label")?.takeIf { it.isNotBlank() }?.let { status = it }
                data.obj("cover")?.str("default")?.takeIf { it.isNotBlank() }?.let { updatedCover = it }
            }
        } catch (_: Exception) {
        }

        val chaptersRaw = client.getString("$apiBase/manga/$slugUrl/chapters", apiHeaders)
        val chArr = JsonParser.parseString(chaptersRaw).asJsonObject.getAsJsonArray("data")
        val chapters = mutableListOf<ChapterItem>()
        if (chArr != null) {
            for (el in chArr) {
                val obj = el.asJsonObject
                val chId = obj.str("id")
                val volume = obj.str("volume")
                val number = obj.str("number")
                val name = obj.str("name")
                val isBundle = obj.get("bundle_id")?.let { !it.isJsonNull } == true
                val branches = obj.getAsJsonArray("branches")
                if (branches != null && branches.size() > 0) {
                    for (bEl in branches) {
                        val bObj = bEl.asJsonObject
                        val branchId = bObj.str("branch_id")
                        val bRecordId = bObj.str("id")
                        val date = bObj.str("created_at").take(10)
                        val scanlator = bObj.getAsJsonArray("teams")
                            ?.mapNotNull { it.asJsonObject.str("name").takeIf(String::isNotBlank) }
                            ?.joinToString(" & ")
                            .orEmpty()
                        val uniqueChapterId = when {
                            bRecordId.isNotBlank() && branches.size() > 1 -> bRecordId
                            branchId.isNotBlank() && branches.size() > 1 -> "${chId}_b$branchId"
                            chId.isNotBlank() -> chId
                            else -> "${volume}_${number}"
                        }
                        chapters.add(
                            ChapterItem(
                                sourceId = info.id,
                                mangaId = manga.id,
                                id = uniqueChapterId,
                                title = name,
                                number = number,
                                volume = volume,
                                language = MangaLanguage.RU,
                                contentType = info.contentType,
                                scanlator = scanlator,
                                date = date,
                                isPaid = isBundle,
                                extraRef = "$slugUrl|$volume|$number|$branchId"
                            )
                        )
                    }
                } else {
                    chapters.add(
                        ChapterItem(
                            sourceId = info.id,
                            mangaId = manga.id,
                            id = chId.ifBlank { "${volume}_${number}" },
                            title = name,
                            number = number,
                            volume = volume,
                            language = MangaLanguage.RU,
                            contentType = info.contentType,
                            isPaid = isBundle,
                            extraRef = "$slugUrl|$volume|$number|"
                        )
                    )
                }
            }
        }

        return MangaDetails(
            manga = manga.copy(coverUrl = updatedCover, status = status, contentType = info.contentType),
            description = description.ifBlank { "Описание отсутствует." },
            author = author,
            status = status,
            genres = genres,
            chapters = chapters.reversed()
        )
    }

    private fun buildChapterUrl(chapter: ChapterItem): String {
        val parts = chapter.extraRef.split("|")
        val slugUrl = parts.getOrNull(0).orEmpty().ifBlank { chapter.mangaId }
        val volume = parts.getOrNull(1).orEmpty().ifBlank { chapter.volume.ifBlank { "1" } }
        val number = parts.getOrNull(2).orEmpty().ifBlank { chapter.number }
        val branchId = parts.getOrNull(3).orEmpty()

        return buildString {
            append("$apiBase/manga/$slugUrl/chapter?number=")
            append(URLEncoder.encode(number, "UTF-8"))
            append("&volume=")
            append(URLEncoder.encode(volume, "UTF-8"))
            if (branchId.isNotBlank() && branchId != "null") {
                append("&branch_id=$branchId")
            }
        }
    }

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> =
        getChapterPages(chapter, null)

    override suspend fun getChapterPages(chapter: ChapterItem, preferredServerId: String?): List<PageItem> {
        if (info.contentType == ContentType.RANOBE) return emptyList()
        val raw = client.getString(buildChapterUrl(chapter), apiHeaders)
        val data = JsonParser.parseString(raw).asJsonObject.obj("data") ?: return emptyList()
        val pagesArr = data.getAsJsonArray("pages") ?: return emptyList()
        val serverBase = resolveImageServerBase(preferredServerId)

        return pagesArr.mapIndexedNotNull { index, el ->
            val path = el.asJsonObject.str("url")
            if (path.isBlank()) return@mapIndexedNotNull null
            val fullUrl = when {
                path.startsWith("http://") || path.startsWith("https://") -> path
                else -> "$serverBase/${path.trimStart('/')}"
            }
            PageItem(
                index = index,
                imageUrl = fullUrl,
                referer = "${info.baseUrl}/"
            )
        }
    }

    override suspend fun getChapterText(chapter: ChapterItem): List<String> {
        val raw = client.getString(buildChapterUrl(chapter), apiHeaders)
        val data = JsonParser.parseString(raw).asJsonObject.obj("data") ?: return emptyList()
        val contentEl = data.get("content") ?: return emptyList()
        return extractRichText(contentEl)
    }

    private fun extractRichText(el: JsonElement?): List<String> {
        if (el == null || el.isJsonNull) return emptyList()
        if (el.isJsonPrimitive) {
            val html = el.asString.trim()
            if (html.isBlank()) return emptyList()
            val doc = Jsoup.parseBodyFragment(html)
            val paragraphs = doc.select("p, h1, h2, h3, h4, li, blockquote")
                .map { it.text().trim() }
                .filter { it.isNotBlank() }
            return if (paragraphs.isNotEmpty()) {
                paragraphs
            } else {
                doc.text().split("\n").map { it.trim() }.filter { it.isNotBlank() }
            }
        }
        if (el.isJsonObject) {
            val paragraphs = mutableListOf<String>()
            fun walk(node: JsonElement, currentLine: StringBuilder) {
                if (node.isJsonObject) {
                    val o = node.asJsonObject
                    val type = o.str("type")
                    if (o.has("text") && o.get("text").isJsonPrimitive) {
                        currentLine.append(o.get("text").asString)
                    }
                    if (o.has("content") && o.get("content").isJsonArray) {
                        val isBlock = type in setOf("paragraph", "heading", "blockquote", "listItem")
                        val target = if (isBlock) StringBuilder() else currentLine
                        for (child in o.getAsJsonArray("content")) {
                            walk(child, target)
                        }
                        if (isBlock) {
                            val text = target.toString().trim()
                            if (text.isNotBlank()) paragraphs.add(text)
                        }
                    }
                } else if (node.isJsonArray) {
                    for (child in node.asJsonArray) walk(child, currentLine)
                }
            }
            val leftover = StringBuilder()
            walk(el, leftover)
            leftover.toString().trim().takeIf { it.isNotBlank() }?.let { paragraphs.add(it) }
            return paragraphs
        }
        return emptyList()
    }
}
