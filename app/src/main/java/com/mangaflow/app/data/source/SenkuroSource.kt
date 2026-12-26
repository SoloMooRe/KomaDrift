package com.mangaflow.app.data.source

import com.google.gson.Gson
import com.google.gson.JsonElement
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class SenkuroSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "senkuro",
        name = "Senkuro",
        baseUrl = "https://senkuro.me",
        loginUrl = "https://senkuro.me",
        languages = setOf(MangaLanguage.RU),
        contentType = ContentType.MANGA,
        description = "Senkuro — каталог манги, манхвы и маньхуа (GraphQL API)"
    )

    private val apiUrl = "https://api.senkuro.me/graphql"
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var cachedLabelSlugByRuName: Map<String, String>? = null

    override fun cookieDomains(): List<String> = listOf(
        "https://senkuro.me",
        "https://api.senkuro.me"
    )

    private suspend fun executeGraphQl(
        operationName: String,
        query: String,
        variables: Map<String, Any?>
    ): com.google.gson.JsonObject = withContext(Dispatchers.IO) {
        val payload = mapOf(
            "operationName" to operationName,
            "query" to query,
            "variables" to variables
        )
        val reqBody = gson.toJson(payload).toRequestBody(jsonMediaType)
        val req = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", "Tachiyomi (+https://github.com/keiyoushi/extensions-source)")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("App-Id", "4026531840100")
            .header("App-Version", "060626")
            .header("Origin", "https://senkuro.me")
            .header("Referer", "https://senkuro.me/")
            .post(reqBody)
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Senkuro HTTP ${resp.code}")
            }
            val root = JsonParser.parseString(raw).asJsonObject
            root.obj("data") ?: throw IOException("Senkuro: пустой ответ API")
        }
    }

    private suspend fun executeWebGraphQl(
        operationName: String,
        query: String,
        variables: Map<String, Any?>
    ): com.google.gson.JsonObject = withContext(Dispatchers.IO) {
        val payload = mapOf(
            "operationName" to operationName,
            "query" to query,
            "variables" to variables
        )
        val reqBody = gson.toJson(payload).toRequestBody(jsonMediaType)
        val req = Request.Builder()
            .url(apiUrl)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("Origin", "https://senkuro.me")
            .header("Referer", "https://senkuro.me/")
            .post(reqBody)
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Senkuro Web HTTP ${resp.code}")
            }
            val root = JsonParser.parseString(raw).asJsonObject
            root.obj("data") ?: throw IOException("Senkuro: пустой ответ веб-API")
        }
    }

    private suspend fun ensureLabelMap(): Map<String, String> {
        cachedLabelSlugByRuName?.let { return it }
        return try {
            val data = executeGraphQl("fetchTachiyomiSearchFilters", FILTERS_QUERY, emptyMap())
            val labels = data.obj("mangaTachiyomiSearchFilters")?.getAsJsonArray("labels")
            val map = mutableMapOf<String, String>()
            labels?.forEach { el ->
                val obj = el.asJsonObject
                val slug = obj.str("slug")
                if (slug.isBlank()) return@forEach
                obj.getAsJsonArray("titles")?.forEach { tEl ->
                    val tObj = tEl.asJsonObject
                    if (tObj.str("lang").equals("RU", ignoreCase = true)) {
                        val ruName = tObj.str("content").trim().lowercase()
                        if (ruName.isNotBlank()) map[ruName] = slug
                    }
                }
            }
            map.also { cachedLabelSlugByRuName = it }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private suspend fun buildVariables(
        query: String?,
        page: Int,
        filter: CatalogFilter
    ): Map<String, Any?> {
        val vars = mutableMapOf<String, Any?>(
            "orderBy" to mapOf("direction" to "DESC", "field" to "POPULARITY_SCORE"),
            "offset" to ((page - 1).coerceAtLeast(0) * 10)
        )
        if (!query.isNullOrBlank()) {
            vars["query"] = query.trim()
        }
        if (filter.includedTypes.isNotEmpty() || filter.excludedTypes.isNotEmpty()) {
            fun mapType(t: MangaTypeFilter): String = when (t) {
                MangaTypeFilter.MANGA -> "MANGA"
                MangaTypeFilter.MANHWA -> "MANHWA"
                MangaTypeFilter.MANHUA -> "MANHUA"
                MangaTypeFilter.COMICS -> "COMICS"
                MangaTypeFilter.OEL -> "OEL_MANGA"
                MangaTypeFilter.RUMANGA -> "RU_MANGA"
            }
            vars["type"] = mapOf(
                "include" to filter.includedTypes.map(::mapType),
                "exclude" to filter.excludedTypes.map(::mapType)
            )
        }
        if (filter.includedGenres.isNotEmpty() || filter.excludedGenres.isNotEmpty()) {
            val labelMap = ensureLabelMap()
            fun mapSlug(g: MangaGenreFilter): String? =
                labelMap[g.labelRu.lowercase()]
                    ?: if (g == MangaGenreFilter.ISEKAI) labelMap["исэкай"] else null
            val inc = filter.includedGenres.mapNotNull(::mapSlug)
            val exc = filter.excludedGenres.mapNotNull(::mapSlug)
            if (inc.isNotEmpty() || exc.isNotEmpty()) {
                vars["label"] = mapOf("include" to inc, "exclude" to exc)
            }
        }
        return vars
    }

    override suspend fun getPopular(language: MangaLanguage, page: Int): List<MangaItem> =
        getPopular(language, page, CatalogFilter())

    override suspend fun getPopular(
        language: MangaLanguage,
        page: Int,
        filter: CatalogFilter
    ): List<MangaItem> {
        if (language == MangaLanguage.EN) return emptyList()
        val data = executeGraphQl("searchTachiyomiManga", SEARCH_QUERY, buildVariables(null, page, filter))
        return parseSearchList(data)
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
        val data = executeGraphQl("searchTachiyomiManga", SEARCH_QUERY, buildVariables(query, page, filter))
        return parseSearchList(data)
    }

    private fun parseSearchList(data: com.google.gson.JsonObject): List<MangaItem> {
        val mangas = data.obj("mangaTachiyomiSearch")?.getAsJsonArray("mangas") ?: return emptyList()
        return mangas.mapNotNull { el ->
            val obj = el.asJsonObject
            val mangaId = obj.str("id")
            val slug = obj.str("slug")
            if (mangaId.isBlank()) return@mapNotNull null

            val titles = obj.getAsJsonArray("titles")
            val ruTitle = titles?.firstOrNull { it.asJsonObject.str("lang") == "RU" }?.asJsonObject?.str("content").orEmpty()
            val enTitle = titles?.firstOrNull { it.asJsonObject.str("lang") == "EN" }?.asJsonObject?.str("content").orEmpty()
            val origTitle = obj.obj("originalName")?.str("content").orEmpty()
            val displayTitle = ruTitle.ifBlank { enTitle.ifBlank { origTitle } }
            if (displayTitle.isBlank()) return@mapNotNull null

            val altTitle = enTitle.ifBlank { origTitle }
            val coverUrl = obj.obj("cover")?.obj("original")?.str("url").orEmpty()
            val compoundId = "$mangaId,,$slug"

            MangaItem(
                sourceId = info.id,
                sourceName = info.name,
                id = compoundId,
                title = displayTitle,
                altTitle = altTitle,
                coverUrl = coverUrl,
                language = MangaLanguage.RU,
                contentType = ContentType.MANGA,
                extraRef = compoundId
            )
        }
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails = coroutineScope {
        val mangaId = manga.id.substringBefore(",,")

        val infoDeferred = async {
            try {
                executeGraphQl("fetchTachiyomiManga", DETAILS_QUERY, mapOf("mangaId" to mangaId))
                    .obj("mangaTachiyomiInfo")
            } catch (_: Exception) {
                null
            }
        }
        val chaptersDeferred = async {
            executeGraphQl("fetchTachiyomiChapters", CHAPTERS_QUERY, mapOf("mangaId" to mangaId))
                .obj("mangaTachiyomiChapters")
        }

        val infoObj = infoDeferred.await()
        val chaptersObj = chaptersDeferred.await()

        var description = ""
        var author = ""
        var status = manga.status
        var updatedCover = manga.coverUrl
        var updatedAlt = manga.altTitle
        val genres = mutableListOf<String>()

        if (infoObj != null) {
            infoObj.obj("cover")?.obj("original")?.str("url")?.takeIf { it.isNotBlank() }?.let { updatedCover = it }
            infoObj.obj("originalName")?.str("content")?.takeIf { it.isNotBlank() }?.let {
                if (updatedAlt.isBlank()) updatedAlt = it
            }
            val rawStatus = infoObj.str("status")
            status = when (rawStatus) {
                "ONGOING" -> "Онгоинг"
                "FINISHED" -> "Завершён"
                "HIATUS" -> "Приостановлен"
                "ANNOUNCE" -> "Анонс"
                else -> rawStatus
            }
            val locs = infoObj.getAsJsonArray("localizations")
            val ruLoc = locs?.firstOrNull { it.asJsonObject.str("lang") == "RU" }?.asJsonObject
                ?: locs?.firstOrNull()?.asJsonObject
            if (ruLoc != null) {
                description = extractDescription(ruLoc.get("description"))
            }
            infoObj.getAsJsonArray("labels")?.forEach { lEl ->
                val lObj = lEl.asJsonObject
                val ruName = lObj.getAsJsonArray("titles")
                    ?.firstOrNull { it.asJsonObject.str("lang") == "RU" }
                    ?.asJsonObject?.str("content").orEmpty()
                if (ruName.isNotBlank()) genres.add(ruName.replaceFirstChar { it.uppercase() })
            }
            val staff = infoObj.getAsJsonArray("mainStaff")
            if (staff != null && staff.size() > 0) {
                author = staff.mapNotNull { it.asJsonObject.obj("person")?.str("name")?.takeIf(String::isNotBlank) }
                    .distinct()
                    .joinToString(", ")
            }
        }

        val teamsMap = mutableMapOf<String, String>()
        chaptersObj?.getAsJsonArray("teams")?.forEach { tEl ->
            val tObj = tEl.asJsonObject
            val tid = tObj.str("id")
            val tname = tObj.str("name")
            if (tid.isNotBlank() && tname.isNotBlank()) teamsMap[tid] = tname
        }

        val chapters = mutableListOf<ChapterItem>()
        chaptersObj?.getAsJsonArray("chapters")?.forEach { chEl ->
            val chObj = chEl.asJsonObject
            val chId = chObj.str("id")
            if (chId.isBlank()) return@forEach
            val chSlug = chObj.str("slug")
            val vol = chObj.str("volume")
            val num = chObj.str("number")
            val name = chObj.str("name")
            val date = chObj.str("updatedAt").ifBlank { chObj.str("createdAt") }.take(10)
            val teamNames = chObj.getAsJsonArray("teamIds")
                ?.mapNotNull { teamsMap[it.asString] }
                ?.joinToString(" & ")
                .orEmpty()

            chapters.add(
                ChapterItem(
                    sourceId = info.id,
                    mangaId = manga.id,
                    id = chId,
                    title = name,
                    number = num,
                    volume = vol,
                    language = MangaLanguage.RU,
                    contentType = ContentType.MANGA,
                    scanlator = teamNames,
                    date = date,
                    extraRef = "$mangaId,,$chId,,$chSlug"
                )
            )
        }

        MangaDetails(
            manga = manga.copy(coverUrl = updatedCover, altTitle = updatedAlt, status = status),
            description = description.ifBlank { "Описание отсутствует." },
            author = author,
            status = status,
            genres = genres.distinct().take(15),
            chapters = chapters
        )
    }

    private fun extractDescription(el: JsonElement?): String {
        if (el == null || el.isJsonNull) return ""
        if (el.isJsonPrimitive) return el.asString.trim()
        val parts = mutableListOf<String>()
        fun walk(node: JsonElement) {
            when {
                node.isJsonArray -> node.asJsonArray.forEach { walk(it) }
                node.isJsonObject -> {
                    val o = node.asJsonObject
                    if (o.has("text") && o.get("text").isJsonPrimitive) {
                        val t = o.get("text").asString
                        if (t.isNotBlank()) parts.add(t)
                    }
                    o.get("content")?.let { walk(it) }
                }
            }
        }
        walk(el)
        return parts.joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> {
        val parts = chapter.extraRef.split(",,")
        val mangaId = parts.getOrNull(0).orEmpty().ifBlank { chapter.mangaId.substringBefore(",,") }
        val chapterId = parts.getOrNull(1).orEmpty().ifBlank { chapter.id }
        val chapterSlug = parts.getOrNull(2).orEmpty().ifBlank {
            // Decode Senkuro base64 chapter ID "MANGA_CHAPTER:<numeric_slug>" if slug wasn't stored
            runCatching {
                val decoded = String(android.util.Base64.decode(chapterId, android.util.Base64.DEFAULT))
                decoded.substringAfter(":", "")
            }.getOrDefault("")
        }

        // 1. Try Senkuro official web GraphQL query first when slug is available (uses user's Bearer access_token
        //    and returns full pages including 18+ / auth-gated titles without Tachiyomi banner pages)
        if (chapterSlug.isNotBlank()) {
            try {
                val webData = executeWebGraphQl(
                    "fetchMangaChapter",
                    WEB_CHAPTER_PAGES_QUERY,
                    mapOf("slug" to chapterSlug)
                )
                val webPages = webData.obj("mangaChapter")?.getAsJsonArray("pages")
                if (webPages != null && webPages.size() > 0) {
                    val parsed = webPages.mapNotNull { el ->
                        val pObj = el.asJsonObject
                        val url = pObj.obj("image")?.obj("original")?.str("url").orEmpty()
                        if (url.isBlank()) return@mapNotNull null
                        val num = pObj.get("number")?.takeIf { !it.isJsonNull }?.asInt ?: Int.MAX_VALUE
                        num to url
                    }.sortedBy { it.first }
                        .mapIndexed { idx, (_, url) ->
                            PageItem(
                                index = idx,
                                imageUrl = url,
                                referer = "https://senkuro.me/"
                            )
                        }
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (_: Exception) {
            }
        }

        // 2. Fallback to Tachiyomi GraphQL endpoint (now also carries Authorization: Bearer if logged in)
        val data = executeGraphQl(
            "fetchTachiyomiChapterPages",
            PAGES_QUERY,
            mapOf("mangaId" to mangaId, "chapterId" to chapterId)
        )
        val pages = data.obj("mangaTachiyomiChapterPages")?.getAsJsonArray("pages") ?: return emptyList()
        val rawUrls = pages.mapNotNull { el ->
            el.asJsonObject.str("url").takeIf { it.isNotBlank() }
        }
        val filtered = rawUrls.filterNot { it.contains("/system/tachiyomi-op.", ignoreCase = true) }
            .ifEmpty { rawUrls }
        return filtered.mapIndexed { idx, url ->
            PageItem(index = idx, imageUrl = url, referer = "https://senkuro.me/")
        }
    }

    companion object {
        private const val SEARCH_QUERY = """
query searchTachiyomiManga(
  ${'$'}query: String,
  ${'$'}type: MangaTachiyomiSearchTypeFilter,
  ${'$'}label: MangaTachiyomiSearchLabelFilter,
  ${'$'}orderBy: MangaTachiyomiOrder,
  ${'$'}offset: Int
) {
  mangaTachiyomiSearch(
    query: ${'$'}query,
    type: ${'$'}type,
    label: ${'$'}label,
    orderBy: ${'$'}orderBy,
    offset: ${'$'}offset
  ) {
    mangas {
      id
      slug
      originalName { lang content }
      titles { lang content }
      cover { original { url } }
    }
  }
}
"""
        private const val FILTERS_QUERY = """
query fetchTachiyomiSearchFilters {
  mangaTachiyomiSearchFilters {
    labels {
      slug
      titles { lang content }
    }
  }
}
"""
        private const val DETAILS_QUERY = """
query fetchTachiyomiManga(${'$'}mangaId: ID!) {
  mangaTachiyomiInfo(mangaId: ${'$'}mangaId) {
    id
    slug
    originalName { lang content }
    titles { lang content }
    localizations { lang description }
    status
    labels { titles { lang content } }
    cover { original { url } }
    mainStaff { person { name } }
  }
}
"""
        private const val CHAPTERS_QUERY = """
query fetchTachiyomiChapters(${'$'}mangaId: ID!) {
  mangaTachiyomiChapters(mangaId: ${'$'}mangaId) {
    chapters {
      id
      slug
      name
      teamIds
      number
      volume
      createdAt
      updatedAt
    }
    teams {
      id
      name
    }
  }
}
"""
        private const val PAGES_QUERY = """
query fetchTachiyomiChapterPages(${'$'}mangaId: ID!, ${'$'}chapterId: ID!) {
  mangaTachiyomiChapterPages(mangaId: ${'$'}mangaId, chapterId: ${'$'}chapterId) {
    pages { url }
  }
}
"""
        private const val WEB_CHAPTER_PAGES_QUERY = """
query fetchMangaChapter(${'$'}slug: String!) {
  mangaChapter(slug: ${'$'}slug) {
    id
    pages {
      id
      number
      image {
        original { url }
      }
    }
  }
}
"""
    }
}
