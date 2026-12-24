package com.mangaflow.app.data.source

import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.SourceInfo
import okhttp3.OkHttpClient

class SourceRegistry(client: OkHttpClient) {
    val sources: List<MangaSource> = listOf(
        // === MANGA SOURCES ===
        SocialLibSource(
            client = client,
            siteId = 1,
            fallbackImageServer = "https://img3.cdnlibs.org",
            info = SourceInfo(
                id = "mangalib",
                name = "MangaLib",
                baseUrl = "https://mangalib.me",
                loginUrl = "https://mangalib.me/ru/auth/login",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA,
                supportsTokenAuth = true,
                description = "Крупнейший каталог манги, манхвы и маньхуа на русском"
            )
        ),
        SocialLibSource(
            client = client,
            siteId = 4,
            fallbackImageServer = "https://img3h.hentaicdn.org",
            info = SourceInfo(
                id = "hentailib",
                name = "HentaiLib",
                baseUrl = "https://hentailib.me",
                loginUrl = "https://hentailib.me/ru/auth/login",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA,
                isAdult = true,
                supportsTokenAuth = true,
                description = "Подсайт MangaLib 18+ (манга, додзинси, вебтуны)"
            )
        ),
        SocialLibSource(
            client = client,
            siteId = 2,
            fallbackImageServer = "https://img3.hentaicdn.org",
            info = SourceInfo(
                id = "slashlib",
                name = "SlashLib",
                baseUrl = "https://slashlib.me",
                loginUrl = "https://slashlib.me/ru/auth/login",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA,
                supportsTokenAuth = true,
                description = "Подсайт MangaLib (яой, сёнэн-ай и романтика)"
            )
        ),
        GroupLeSource(
            client = client,
            mirrors = listOf("https://a.zazaza.me", "https://1.readmanga.club", "https://readmanga.live"),
            info = SourceInfo(
                id = "readmanga",
                name = "ReadManga",
                baseUrl = "https://a.zazaza.me",
                loginUrl = "https://a.zazaza.me/internal/auth",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA,
                description = "ReadManga.club / GroupLe — огромная база русской манги"
            )
        ),
        GroupLeSource(
            client = client,
            mirrors = listOf("https://1.seimanga.me"),
            info = SourceInfo(
                id = "seimanga",
                name = "SeiManga",
                baseUrl = "https://1.seimanga.me",
                loginUrl = "https://1.seimanga.me/internal/auth",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA,
                isAdult = true,
                description = "Подсайт ReadManga (взрослая манга и сэйнэн)"
            )
        ),
        GroupLeSource(
            client = client,
            mirrors = listOf("https://1.selfmanga.live"),
            info = SourceInfo(
                id = "selfmanga",
                name = "SelfManga",
                baseUrl = "https://1.selfmanga.live",
                loginUrl = "https://1.selfmanga.live/internal/auth",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA,
                description = "Подсайт ReadManga (авторская и руманга)"
            )
        ),
        GroupLeSource(
            client = client,
            mirrors = listOf("https://2.mintmanga.one", "https://1.seimanga.me"),
            info = SourceInfo(
                id = "mintmanga",
                name = "MintManga",
                baseUrl = "https://2.mintmanga.one",
                loginUrl = "https://3.grouple.co/internal/auth/login",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA,
                isAdult = true,
                description = "Подсайт ReadManga (18+ и дзёсэй / вебтуны)"
            )
        ),
        ReMangaSource(client),
        MangaBuffSource(client),
        SenkuroSource(client),
        ComXSource(client),
        MangaDexSource(client),
        WeebCentralSource(client),
        MangaPillSource(client),

        // === RANOBE (LIGHT NOVEL) SOURCES ===
        SocialLibSource(
            client = client,
            siteId = 3,
            fallbackImageServer = "https://img3.cdnlibs.org",
            info = SourceInfo(
                id = "ranobelib",
                name = "RanobeLib",
                baseUrl = "https://ranobelib.me",
                loginUrl = "https://ranobelib.me/ru/auth/login",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.RANOBE,
                supportsTokenAuth = true,
                description = "Крупнейший сайт ранобэ и новелл на русском (сеть Lib)"
            )
        ),
        GroupLeSource(
            client = client,
            mirrors = listOf("https://1.librebook.me"),
            info = SourceInfo(
                id = "librebook",
                name = "LibreBook",
                baseUrl = "https://1.librebook.me",
                loginUrl = "https://1.librebook.me/internal/auth",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.RANOBE,
                description = "Книги и ранобэ от сети ReadManga / GroupLe"
            )
        ),
        GroupLeSource(
            client = client,
            mirrors = listOf("https://1.selflib.me"),
            info = SourceInfo(
                id = "selflib",
                name = "SelfLib",
                baseUrl = "https://1.selflib.me",
                loginUrl = "https://1.selflib.me/internal/auth",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.RANOBE,
                description = "Самиздат и авторские ранобэ от сети ReadManga"
            )
        ),
        FreeWebNovelSource(client),
        NovelBinSource(client)
    )

    private val byId = sources.associateBy { it.info.id }

    fun getById(id: String): MangaSource? = byId[id]

    fun getAllInfo(): List<SourceInfo> = sources.map { it.info }

    fun getInfoByType(contentType: ContentType): List<SourceInfo> =
        sources.map { it.info }.filter { it.contentType == contentType }

    fun getActiveSources(
        enabledIds: Set<String>,
        language: MangaLanguage,
        contentType: ContentType = ContentType.MANGA
    ): List<MangaSource> {
        return sources.filter { source ->
            source.info.contentType == contentType &&
                source.info.id in enabledIds &&
                when (language) {
                    MangaLanguage.ALL -> true
                    MangaLanguage.RU -> MangaLanguage.RU in source.info.languages
                    MangaLanguage.EN -> MangaLanguage.EN in source.info.languages
                }
        }
    }
}
