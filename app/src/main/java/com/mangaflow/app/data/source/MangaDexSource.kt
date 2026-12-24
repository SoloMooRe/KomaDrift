package com.mangaflow.app.data.source

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mangaflow.app.data.model.CatalogFilter
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaGenreFilter
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.MangaTypeFilter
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

    private fun mapTagId(g: MangaGenreFilter): String? = when (g) {
        MangaGenreFilter.ACTION -> "391b0423-d847-456f-aff0-8b0cfc03066b"
        MangaGenreFilter.FANTASY -> "cdc58593-87dd-415e-bbc0-2ec27bf404cc"
        MangaGenreFilter.ADVENTURE -> "87cc87cd-a395-47af-b27a-93258283bbc6"
        MangaGenreFilter.ROMANCE -> "423e2eae-a7a2-4a8b-ac03-a8351462d71d"
        MangaGenreFilter.COMEDY -> "4d32cc48-9f00-4cca-9b5a-a839f0764984"
        MangaGenreFilter.DRAMA -> "b9af3a63-f058-46de-a9a0-e0c13906197a"
        MangaGenreFilter.MARTIAL_ARTS -> "799c202e-7daa-44eb-9cf7-8a3c0441531e"
        MangaGenreFilter.ISEKAI -> "ace04997-f6bd-436e-b261-779182193d3d"
        MangaGenreFilter.SCHOOL -> "caaa44eb-cd40-4177-b930-79d3ef2afe87"
        MangaGenreFilter.SLICE_OF_LIFE -> "e5301a23-ebd9-49dd-a0cb-2add944c7fe9"
        MangaGenreFilter.PSYCHOLOGY -> "3b60b75c-a2d7-4860-ab56-05f391bb889c"
        MangaGenreFilter.DETECTIVE, MangaGenreFilter.MYSTERY -> "ee968100-4191-4968-93d3-f82d72be7e46"
        MangaGenreFilter.THRILLER -> "07251805-a27e-4d59-b488-f0bfbec15168"
        MangaGenreFilter.HORROR -> "cdad7e68-1419-41dd-bdce-27753074a640"
        MangaGenreFilter.SCIFI -> "256c8bd9-4904-4360-bf4f-508a76d67183"
        MangaGenreFilter.SUPERNATURAL -> "eabc5b4c-6aff-42f3-b657-3e90cbd00b75"
        MangaGenreFilter.HISTORY -> "33771934-028e-4cb3-8744-691e866a923e"
        MangaGenreFilter.SPORT -> "69964a64-2f90-4d33-beeb-f3ed2875eb4c"
        MangaGenreFilter.HAREM -> "aafb99c1-7f60-43fa-b75f-fc9502ce29c7"
        MangaGenreFilter.TRAGEDY -> "f8f62932-27da-4fe4-8ee1-6779a8c5edba"
        else -> null
    }

    private fun buildFilterParams(filter: CatalogFilter): String {
        if (filter.isEmpty) return ""
        val sb = StringBuilder()
        fun appendTypeLangs(param: String, t: MangaTypeFilter) {
            when (t) {
                MangaTypeFilter.MANGA -> sb.append("&$param=ja")
                MangaTypeFilter.MANHWA -> sb.append("&$param=ko")
                MangaTypeFilter.MANHUA -> sb.append("&$param=zh&$param=zh-hk")
                MangaTypeFilter.COMICS, MangaTypeFilter.OEL -> sb.append("&$param=en")
                MangaTypeFilter.RUMANGA -> sb.append("&$param=ru")
            }
        }
        filter.includedTypes.forEach { appendTypeLangs("originalLanguage[]", it) }
        filter.excludedTypes.forEach { appendTypeLangs("excludedOriginalLanguage[]", it) }
        filter.includedGenres.forEach { mapTagId(it)?.let { id -> sb.append("&includedTags[]=").append(id) } }
        filter.excludedGenres.forEach { mapTagId(it)?.let { id -> sb.append("&excludedTags[]=").append(id) } }
        return sb.toString()
    }

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> =
        getPopular(language, page, CatalogFilter())

    override suspend fun getPopular(
        language: MangaLanguage,
        page: Int,
        filter: CatalogFilter
    ): List<MangaItem> {
        val offset = (page - 1) * 20
        val extra = buildFilterParams(filter)
        val url = "$apiBase/manga?limit=20&offset=$offset&${langParams(language)}&includes[]=cover_art&order[followedCount]=desc&contentRating[]=safe&contentRating[]=suggestive$extra"
        return parseMangaList(client.getString(url, headers), language)
    }

    override suspend fun search(query: String, language: MangaLanguage, page: Int): List<MangaItem> =
        search(query, language, page, CatalogFilter())

    override suspend fun search(
        query: String,
        language: MangaLanguage,
        page: Int,
        filter: CatalogFilter
    ): List<MangaItem> {
        val offset = (page - 1) * 20
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val extra = buildFilterParams(filter)
        val url = "$apiBase/manga?limit=20&offset=$offset&title=$encoded&${langParams(language)}&includes[]=cover_art&order[relevance]=desc&contentRating[]=safe&contentRating[]=suggestive$extra"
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
