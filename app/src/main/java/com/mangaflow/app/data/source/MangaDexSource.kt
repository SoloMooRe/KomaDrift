package com.mangaflow.app.data.source

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.SourceInfo
import okhttp3.OkHttpClient
import java.net.URLEncoder

class MangaDexSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "mangadex",
        name = "MangaDex",
        baseUrl = "https://mangadex.org",
        loginUrl = "https://mangadex.org",
        languages = setOf(MangaLanguage.RU, MangaLanguage.EN),
        supportsDirectLogin = false,
        supportsTokenAuth = true,
        description = "Международный каталог манги на русском и английском (API v5)"
    )

    private val apiBase = "https://api.mangadex.org"
    private val headers = mapOf("Accept" to "application/json")

    override fun cookieDomains(): List<String> = listOf(
        "https://mangadex.org",
        "https://auth.mangadex.org",
        "https://api.mangadex.org"
    )

    private fun langParams(language: MangaLanguage): String = when (language) {
        MangaLanguage.RU -> "availableTranslatedLanguage[]=ru"
        MangaLanguage.EN -> "availableTranslatedLanguage[]=en"
        MangaLanguage.ALL -> "availableTranslatedLanguage[]=ru&availableTranslatedLanguage[]=en"
    }

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> {
        val offset = (page - 1) * 20
        val url = "$apiBase/manga?limit=20&offset=$offset&${langParams(language)}&includes[]=cover_art&order[followedCount]=desc&contentRating[]=safe&contentRating[]=suggestive"
        return parseMangaList(client.getString(url, headers), language)
    }

    override suspend fun search(query: String, language: MangaLanguage, page: Int): List<MangaItem> {
        val offset = (page - 1) * 20
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$apiBase/manga?limit=20&offset=$offset&title=$encoded&${langParams(language)}&includes[]=cover_art&order[relevance]=desc&contentRating[]=safe&contentRating[]=suggestive"
        return parseMangaList(client.getString(url, headers), language)
    }

    private fun pickLocalized(obj: JsonObject?, preferRu: Boolean): String {
        if (obj == null) return ""
        val order = if (preferRu) listOf("ru", "en", "ja-ro", "ja") else listOf("en", "ru", "ja-ro", "ja")
        for (k in order) {
            val v = obj.str(k)
            if (v.isNotBlank()) return v
        }
        for (entry in obj.entrySet()) {
            if (entry.value.isJsonPrimitive && entry.value.asString.isNotBlank()) {
                return entry.value.asString
            }
        }
        return ""
    }

    private fun parseMangaList(raw: String, requestedLang: MangaLanguage): List<MangaItem> {
        val root = JsonParser.parseString(raw).asJsonObject
        val data = root.getAsJsonArray("data") ?: return emptyList()
        val preferRu = requestedLang != MangaLanguage.EN
        return data.mapNotNull { el ->
            val obj = el.asJsonObject
            val id = obj.str("id")
            if (id.isBlank()) return@mapNotNull null
            val attrs = obj.obj("attributes") ?: return@mapNotNull null
            val titleObj = attrs.obj("title")
            var title = pickLocalized(titleObj, preferRu)
            var altTitle = pickLocalized(titleObj, !preferRu)
            if (preferRu) {
                val altTitles = attrs.getAsJsonArray("altTitles")
                val ruAlt = altTitles?.firstOrNull { it.asJsonObject.has("ru") }?.asJsonObject?.str("ru")
                if (!ruAlt.isNullOrBlank()) {
                    altTitle = title
                    title = ruAlt
                }
            }
            var coverFile = ""
            obj.getAsJsonArray("relationships")?.forEach { rel ->
                val relObj = rel.asJsonObject
                if (relObj.str("type") == "cover_art") {
                    coverFile = relObj.obj("attributes")?.str("fileName").orEmpty()
                }
            }
            val coverUrl = if (coverFile.isNotBlank()) {
                "https://uploads.mangadex.org/covers/$id/$coverFile.256.jpg"
            } else {
                ""
            }
            val status = attrs.str("status")
            MangaItem(
                sourceId = info.id,
                sourceName = info.name,
                id = id,
                title = title.ifBlank { "Untitled" },
                altTitle = altTitle,
                coverUrl = coverUrl,
                language = if (requestedLang == MangaLanguage.ALL) MangaLanguage.ALL else requestedLang,
                status = status,
                extraRef = id
            )
        }
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val preferRu = language != MangaLanguage.EN
        var description = ""
        var author = ""
        var status = manga.status
        val genres = mutableListOf<String>()
        try {
            val raw = client.getString("$apiBase/manga/${manga.id}?includes[]=author&includes[]=cover_art", headers)
            val data = JsonParser.parseString(raw).asJsonObject.obj("data")
            val attrs = data?.obj("attributes")
            if (attrs != null) {
                description = pickLocalized(attrs.obj("description"), preferRu)
                status = attrs.str("status").ifBlank { status }
                attrs.getAsJsonArray("tags")?.forEach { t ->
                    val nameObj = t.asJsonObject.obj("attributes")?.obj("name")
                    val tagName = pickLocalized(nameObj, preferRu)
                    if (tagName.isNotBlank()) genres.add(tagName)
                }
            }
            data?.getAsJsonArray("relationships")?.forEach { rel ->
                val r = rel.asJsonObject
                if (r.str("type") == "author") {
                    author = r.obj("attributes")?.str("name").orEmpty()
                }
            }
        } catch (_: Exception) {
        }

        val feedLangParams = when (language) {
            MangaLanguage.RU -> "translatedLanguage[]=ru"
            MangaLanguage.EN -> "translatedLanguage[]=en"
            MangaLanguage.ALL -> "translatedLanguage[]=ru&translatedLanguage[]=en"
        }
        val feedUrl = "$apiBase/manga/${manga.id}/feed?limit=150&$feedLangParams&order[chapter]=desc&includes[]=scanlation_group&contentRating[]=safe&contentRating[]=suggestive&contentRating[]=erotica"
        val feedRaw = client.getString(feedUrl, headers)
        val chArr = JsonParser.parseString(feedRaw).asJsonObject.getAsJsonArray("data")
        val chapters = mutableListOf<ChapterItem>()
        if (chArr != null) {
            for (el in chArr) {
                val obj = el.asJsonObject
                val chId = obj.str("id")
                val attrs = obj.obj("attributes") ?: continue
                if (attrs.str("externalUrl").isNotBlank()) continue // skip external redirect chapters
                val langCode = attrs.str("translatedLanguage")
                val chLang = if (langCode == "ru") MangaLanguage.RU else MangaLanguage.EN
                var scanlator = ""
                obj.getAsJsonArray("relationships")?.forEach { rel ->
                    val r = rel.asJsonObject
                    if (r.str("type") == "scanlation_group") {
                        scanlator = r.obj("attributes")?.str("name").orEmpty()
                    }
                }
                chapters.add(
                    ChapterItem(
                        sourceId = info.id,
                        mangaId = manga.id,
                        id = chId,
                        title = attrs.str("title"),
                        number = attrs.str("chapter"),
                        volume = attrs.str("volume"),
                        language = chLang,
                        scanlator = scanlator,
                        date = attrs.str("publishAt").take(10),
                        extraRef = chId
                    )
                )
            }
        }

        return MangaDetails(
            manga = manga.copy(status = status),
            description = description.ifBlank { "Описание отсутствует." },
            author = author,
            status = status,
            genres = genres.take(10),
            chapters = chapters
        )
    }

    override suspend fun getAvailableImageServers(): List<ImageServerOption> = listOf(
        ImageServerOption(id = "data-saver", label = "Сжатие (быстрее)"),
        ImageServerOption(id = "data", label = "Оригинал (HD)")
    )

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> =
        getChapterPages(chapter, null)

    override suspend fun getChapterPages(chapter: ChapterItem, preferredServerId: String?): List<PageItem> {
        val raw = client.getString("$apiBase/at-home/server/${chapter.id}", headers)
        val root = JsonParser.parseString(raw).asJsonObject
        val baseUrl = root.str("baseUrl").trimEnd('/')
        val chObj = root.obj("chapter") ?: return emptyList()
        val hash = chObj.str("hash")
        val wantOriginal = preferredServerId == "data"
        val origArr = chObj.getAsJsonArray("data")?.takeIf { it.size() > 0 }
        val saverArr = chObj.getAsJsonArray("dataSaver")?.takeIf { it.size() > 0 }
        val (quality, dataArr) = if (wantOriginal && origArr != null) {
            "data" to origArr
        } else if (saverArr != null) {
            "data-saver" to saverArr
        } else if (origArr != null) {
            "data" to origArr
        } else {
            return emptyList()
        }

        return dataArr.mapIndexed { idx, el ->
            PageItem(
                index = idx,
                imageUrl = "$baseUrl/$quality/$hash/${el.asString}"
            )
        }
    }
}
