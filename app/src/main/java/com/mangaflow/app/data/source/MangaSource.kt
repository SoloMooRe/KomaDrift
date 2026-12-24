package com.mangaflow.app.data.source

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mangaflow.app.data.model.CatalogFilter
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ImageServerOption
import com.mangaflow.app.data.model.MangaDetails
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.PageItem
import com.mangaflow.app.data.model.SourceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

interface MangaSource {
    val info: SourceInfo

    suspend fun getPopular(language: MangaLanguage, page: Int = 1): List<MangaItem>

    suspend fun getPopular(
        language: MangaLanguage,
        page: Int = 1,
        filter: CatalogFilter
    ): List<MangaItem> = getPopular(language, page)

    suspend fun search(query: String, language: MangaLanguage, page: Int = 1): List<MangaItem>

    suspend fun search(
        query: String,
        language: MangaLanguage,
        page: Int = 1,
        filter: CatalogFilter
    ): List<MangaItem> = search(query, language, page)

    suspend fun getMangaDetails(manga: MangaItem, language: MangaLanguage): MangaDetails

    suspend fun getChapterPages(chapter: ChapterItem): List<PageItem> = emptyList()

    suspend fun getChapterPages(chapter: ChapterItem, preferredServerId: String?): List<PageItem> =
        getChapterPages(chapter)

    /** Returns selectable image servers/quality tiers if supported by this site. */
    suspend fun getAvailableImageServers(): List<ImageServerOption> = emptyList()

    /** For ranobe/light novel sources: returns ordered list of text paragraphs */
    suspend fun getChapterText(chapter: ChapterItem): List<String> = emptyList()

    /** Optional direct credential login (returns Pair(username, bearerToken)) */
    suspend fun directLogin(username: String, password: String): Result<Pair<String, String>> =
        Result.failure(UnsupportedOperationException("Используйте вход через встроенный браузер или токен"))

    fun cookieDomains(): List<String> = listOf(info.baseUrl)
}

suspend fun OkHttpClient.getString(
    url: String,
    headers: Map<String, String> = emptyMap()
): String = withContext(Dispatchers.IO) {
    val reqBuilder = Request.Builder().url(url).get()
    headers.forEach { (k, v) -> reqBuilder.header(k, v) }
    newCall(reqBuilder.build()).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
            throw IOException("HTTP ${response.code} for $url")
        }
        body
    }
}

fun JsonObject.str(key: String): String {
    val el: JsonElement = get(key) ?: return ""
    return if (el.isJsonNull) "" else try {
        el.asString
    } catch (_: Exception) {
        ""
    }
}

fun JsonObject.obj(key: String): JsonObject? {
    val el = get(key) ?: return null
    return if (el.isJsonObject) el.asJsonObject else null
}
