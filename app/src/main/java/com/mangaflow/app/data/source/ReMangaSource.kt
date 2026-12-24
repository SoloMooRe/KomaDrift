package com.mangaflow.app.data.source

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.net.URLEncoder

class ReMangaSource(
    private val client: OkHttpClient
) : MangaSource {

    override val info = SourceInfo(
        id = "remanga",
        name = "ReManga",
        baseUrl = "https://remanga.org",
        loginUrl = "https://remanga.org/auth",
        languages = setOf(MangaLanguage.RU),
        supportsDirectLogin = true,
        supportsTokenAuth = true,
        description = "Манга, манхва и вебтуны на русском с поддержкой аккаунта"
    )

    private val apiBase = "https://api.remanga.org/api"
    private val headers = mapOf(
        "Referer" to "https://remanga.org/",
        "Origin" to "https://remanga.org",
        "Accept" to "application/json"
    )

    override fun cookieDomains(): List<String> = listOf(
        "https://remanga.org",
        "https://api.remanga.org",
        "https://xn--80aaig9ahr.xn--c1avg"
    )

    override suspend fun directLogin(username: String, password: String): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            try {
                val payload = """{"user":"${username.replace("\"", "\\\"")}","password":"${password.replace("\"", "\\\"")}"}"""
                val body = payload.toRequestBody("application/json; charset=utf-8".toMediaType())
                val req = Request.Builder()
                    .url("$apiBase/users/login/")
                    .headers(okhttp3.Headers.headersOf("Referer", "https://remanga.org/", "Origin", "https://remanga.org"))
                    .post(body)
                    .build()
                client.newCall(req).execute().use { resp ->
                    val respText = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception("Ошибка входа (${resp.code}). Попробуйте вход через браузер."))
                    }
                    val root = JsonParser.parseString(respText).asJsonObject
                    val content = root.obj("content") ?: root
                    val token = content.str("access_token").ifBlank { content.str("token") }
                    val user = content.str("username").ifBlank { username }
                    if (token.isBlank()) {
                        Result.failure(Exception("Токен не получен. Используйте вход через встроенный браузер."))
                    } else {
                        Result.success(user to token)
                    }
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun mapTypeId(t: MangaTypeFilter): Int = when (t) {
        MangaTypeFilter.MANGA -> 1
        MangaTypeFilter.MANHWA -> 2
        MangaTypeFilter.MANHUA -> 3
        MangaTypeFilter.COMICS -> 4
        MangaTypeFilter.RUMANGA -> 5
        MangaTypeFilter.OEL -> 22
    }

    private fun mapGenreId(g: MangaGenreFilter): Int = when (g) {
        MangaGenreFilter.ACTION -> 2
        MangaGenreFilter.MARTIAL_ARTS -> 3
        MangaGenreFilter.HAREM -> 5
        MangaGenreFilter.DETECTIVE -> 8
        MangaGenreFilter.JOSEI -> 9
        MangaGenreFilter.DRAMA -> 11
        MangaGenreFilter.HISTORY -> 13
        MangaGenreFilter.COMEDY -> 50
        MangaGenreFilter.MYSTERY -> 19
        MangaGenreFilter.SLICE_OF_LIFE -> 21
        MangaGenreFilter.ADVENTURE -> 23
        MangaGenreFilter.PSYCHOLOGY -> 24
        MangaGenreFilter.ROMANCE -> 25
        MangaGenreFilter.SUPERNATURAL -> 27
        MangaGenreFilter.SHOJO -> 28
        MangaGenreFilter.SHONEN -> 30
        MangaGenreFilter.SPORT -> 32
        MangaGenreFilter.SEINEN -> 33
        MangaGenreFilter.TRAGEDY -> 34
        MangaGenreFilter.THRILLER -> 35
        MangaGenreFilter.HORROR -> 36
        MangaGenreFilter.SCIFI -> 37
        MangaGenreFilter.FANTASY -> 38
        MangaGenreFilter.SCHOOL -> 39
        MangaGenreFilter.ECCHI -> 40
        MangaGenreFilter.ISEKAI -> 38
    }

    private fun buildFilterParams(filter: CatalogFilter): String {
        if (filter.isEmpty) return ""
        val sb = StringBuilder()
        filter.includedTypes.forEach { sb.append("&types=").append(mapTypeId(it)) }
        filter.excludedTypes.forEach { sb.append("&exclude_types=").append(mapTypeId(it)) }
        filter.includedGenres.forEach { sb.append("&genres=").append(mapGenreId(it)) }
        filter.excludedGenres.forEach { sb.append("&exclude_genres=").append(mapGenreId(it)) }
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
        val raw = client.getString("$apiBase/v2/search/catalog/?count=20&page=$page&ordering=-views$extra", headers)
        return parseCatalog(raw)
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
        val raw = client.getString("$apiBase/v2/search/?query=$encoded&count=20&page=$page", headers)
        return parseCatalog(raw)
    }

    private fun normalizeMediaUrl(path: String): String {
        if (path.isBlank()) return ""
        return when {
            path.startsWith("http://") || path.startsWith("https://") -> path
            path.startsWith("/") -> "https://remanga.org$path"
            else -> "https://remanga.org/$path"
        }
    }

    private fun parseCatalog(raw: String): List<MangaItem> {
        val root = JsonParser.parseString(raw).asJsonObject
        val arr = root.getAsJsonArray("results") ?: root.getAsJsonArray("content") ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.asJsonObject
            val dir = obj.str("dir")
            if (dir.isBlank()) return@mapNotNull null
            val mainName = obj.str("main_name").ifBlank { obj.str("rus_name") }
            val secName = obj.str("secondary_name").ifBlank { obj.str("en_name") }
            val coverObj = obj.obj("cover") ?: obj.obj("img")
            val coverRaw = coverObj?.str("high")?.ifBlank { coverObj.str("mid") }?.ifBlank { coverObj.str("low") }.orEmpty()
            val rating = obj.str("avg_rating")
            val status = obj.obj("status")?.str("name").orEmpty()
            MangaItem(
                sourceId = info.id,
                sourceName = info.name,
                id = dir,
                title = mainName.ifBlank { secName },
                altTitle = secName,
                coverUrl = normalizeMediaUrl(coverRaw),
                language = MangaLanguage.RU,
                rating = rating,
                status = status,
                extraRef = dir
            )
        }
    }

    override suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails {
        val dir = manga.extraRef.ifBlank { manga.id }
        val raw = client.getString("$apiBase/v2/titles/$dir/", headers)
        val root = JsonParser.parseString(raw).asJsonObject
        val data = root.obj("content") ?: root

        val rawDesc = data.str("description")
        val description = if (rawDesc.isNotBlank()) Jsoup.parse(rawDesc).text() else "Описание отсутствует."
        val status = data.obj("status")?.str("name").orEmpty().ifBlank { manga.status }
        val genres = mutableListOf<String>()
        data.getAsJsonArray("genres")?.forEach { g ->
            g.asJsonObject.str("name").takeIf { it.isNotBlank() }?.let { genres.add(it) }
        }
        val coverObj = data.obj("cover") ?: data.obj("img")
        val coverUrl = normalizeMediaUrl(
            coverObj?.str("high")?.ifBlank { coverObj.str("mid") }.orEmpty()
        ).ifBlank { manga.coverUrl }

        val branches = data.getAsJsonArray("branches")
        val branchInfos = mutableListOf<Pair<String, String>>()
        branches?.take(4)?.forEach { bEl ->
            val bObj = bEl.asJsonObject
            val bId = bObj.str("id")
            val bName = bObj.getAsJsonArray("publishers")
                ?.mapNotNull { it.asJsonObject.str("name").takeIf(String::isNotBlank) }
                ?.joinToString(" & ")
                .orEmpty()
            if (bId.isNotBlank()) branchInfos.add(bId to bName)
        }

        val chapters = coroutineScope {
            branchInfos.map { (branchId, branchPublisher) ->
                async {
                    val list = mutableListOf<ChapterItem>()
                    try {
                        val chRaw = client.getString(
                            "$apiBase/v2/titles/chapters/?branch_id=$branchId&ordering=-index&count=150&page=1",
                            headers
                        )
                        val chRoot = JsonParser.parseString(chRaw).asJsonObject
                        val chArr = chRoot.getAsJsonArray("results") ?: chRoot.getAsJsonArray("content")
                        if (chArr != null) {
                            for (el in chArr) {
                                val obj = el.asJsonObject
                                val chId = obj.str("id")
                                if (chId.isBlank()) continue
                                val tome = obj.str("tome")
                                val chNum = obj.str("chapter")
                                val chName = obj.str("name")
                                val isPaid = obj.get("is_paid")?.let { !it.isJsonNull && it.asBoolean } == true &&
                                    obj.get("is_bought")?.let { !it.isJsonNull && it.asBoolean } != true
                                val date = obj.str("upload_date").take(10)
                                val pub = obj.getAsJsonArray("publishers")
                                    ?.firstOrNull()?.asJsonObject?.str("name").orEmpty()
                                    .ifBlank { branchPublisher }
                                list.add(
                                    ChapterItem(
                                        sourceId = info.id,
                                        mangaId = manga.id,
                                        id = chId,
                                        title = chName,
                                        number = chNum,
                                        volume = tome,
                                        language = MangaLanguage.RU,
                                        scanlator = pub,
                                        date = date,
                                        isPaid = isPaid,
                                        extraRef = chId
                                    )
                                )
                            }
                        }
                    } catch (_: Exception) {
                    }
                    list
                }
            }.awaitAll().flatten()
        }

        return MangaDetails(
            manga = manga.copy(coverUrl = coverUrl, status = status),
            description = description,
            status = status,
            genres = genres,
            chapters = chapters
        )
    }

    override suspend fun getAvailableImageServers(): List<ImageServerOption> = listOf(
        ImageServerOption(id = "primary", label = "Основной"),
        ImageServerOption(id = "fallback", label = "Резервный")
    )

    override suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> =
        getChapterPages(chapter, null)

    override suspend fun getChapterPages(chapter: ChapterItem, preferredServerId: String?): List<PageItem> {
        val chId = chapter.extraRef.ifBlank { chapter.id }
        val raw = client.getString("$apiBase/v2/titles/chapters/$chId/", headers)
        val root = JsonParser.parseString(raw).asJsonObject
        val data = root.obj("content") ?: root
        val pagesEl = data.get("pages") ?: return emptyList()
        if (!pagesEl.isJsonArray) return emptyList()

        val serverObj = data.obj("server")
        val primaryBase = serverObj?.str("link")?.trimEnd('/').orEmpty()
        val fallbackBase = serverObj?.str("fallback_link")?.trimEnd('/').orEmpty()
        val useFallback = preferredServerId == "fallback" && fallbackBase.isNotBlank()

        fun resolveLink(rawLink: String): String {
            if (rawLink.isBlank()) return ""
            val normalized = when {
                rawLink.startsWith("http://") || rawLink.startsWith("https://") -> rawLink
                rawLink.startsWith("/") -> {
                    val base = if (useFallback) fallbackBase else primaryBase.ifBlank { "https://remanga.org" }
                    "$base$rawLink"
                }
                else -> rawLink
            }
            if (useFallback && fallbackBase.startsWith("http")) {
                return if (primaryBase.isNotBlank() && normalized.startsWith(primaryBase)) {
                    fallbackBase + normalized.removePrefix(primaryBase)
                } else {
                    normalized.replaceFirst(Regex("^https?://[^/]+"), fallbackBase)
                }
            }
            if (preferredServerId == "primary" && primaryBase.startsWith("http") && fallbackBase.isNotBlank() && normalized.startsWith(fallbackBase)) {
                return primaryBase + normalized.removePrefix(fallbackBase)
            }
            return normalized
        }

        val result = mutableListOf<PageItem>()
        var pageIndex = 0
        for (item in pagesEl.asJsonArray) {
            if (item.isJsonArray) {
                // Sliced webtoon pages array-of-arrays
                for (sub in item.asJsonArray) {
                    if (sub.isJsonObject) {
                        val link = resolveLink(sub.asJsonObject.str("link"))
                        if (link.isNotBlank()) {
                            result.add(PageItem(pageIndex++, link, referer = "https://remanga.org/"))
                        }
                    }
                }
            } else if (item.isJsonObject) {
                val link = resolveLink(item.asJsonObject.str("link"))
                if (link.isNotBlank()) {
                    result.add(PageItem(pageIndex++, link, referer = "https://remanga.org/"))
                }
            }
        }
        return result
    }
}
