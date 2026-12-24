package com.mangaflow.app.data.model

enum class ContentType(val key: String, val labelRu: String) {
    MANGA("manga", "Манга"),
    RANOBE("ranobe", "Ранобэ");

    companion object {
        fun fromKey(key: String?): ContentType =
            entries.firstOrNull { it.key == key } ?: MANGA
    }
}

enum class MangaLanguage(val code: String, val labelRu: String, val badge: String) {
    ALL("all", "Все (RU + EN)", "RU/EN"),
    RU("ru", "Русский", "RU"),
    EN("en", "English", "EN")
}

enum class MangaTypeFilter(val key: String, val labelRu: String) {
    MANGA("manga", "Манга"),
    MANHWA("manhwa", "Манхва"),
    MANHUA("manhua", "Маньхуа"),
    COMICS("comics", "Комикс"),
    OEL("oel", "OEL-манга"),
    RUMANGA("rumanga", "Руманга")
}

enum class MangaGenreFilter(val key: String, val labelRu: String) {
    ACTION("action", "Экшен"),
    FANTASY("fantasy", "Фэнтези"),
    ADVENTURE("adventure", "Приключения"),
    ROMANCE("romance", "Романтика"),
    COMEDY("comedy", "Комедия"),
    DRAMA("drama", "Драма"),
    MARTIAL_ARTS("martial_arts", "Боевые искусства"),
    ISEKAI("isekai", "Исекай"),
    SCHOOL("school", "Школа"),
    SLICE_OF_LIFE("slice_of_life", "Повседневность"),
    SHONEN("shonen", "Сёнэн"),
    SEINEN("seinen", "Сэйнэн"),
    SHOJO("shojo", "Сёдзё"),
    JOSEI("josei", "Дзёсэй"),
    PSYCHOLOGY("psychology", "Психология"),
    DETECTIVE("detective", "Детектив"),
    THRILLER("thriller", "Триллер"),
    HORROR("horror", "Ужасы"),
    MYSTERY("mystery", "Мистика"),
    SCIFI("scifi", "Фантастика"),
    SUPERNATURAL("supernatural", "Сверхъестественное"),
    HISTORY("history", "История"),
    SPORT("sport", "Спорт"),
    HAREM("harem", "Гарем"),
    ECCHI("ecchi", "Этти"),
    TRAGEDY("tragedy", "Трагедия")
}

data class CatalogFilter(
    val types: Set<MangaTypeFilter> = emptySet(),
    val genres: Set<MangaGenreFilter> = emptySet()
) {
    val isEmpty: Boolean get() = types.isEmpty() && genres.isEmpty()
    val activeCount: Int get() = types.size + genres.size
}

enum class LibraryCategory(val key: String, val labelRu: String) {
    READING("reading", "Читаю"),
    PLANNED("planned", "В планах"),
    COMPLETED("completed", "Прочитано"),
    DROPPED("dropped", "Брошено");

    companion object {
        fun fromKey(key: String?): LibraryCategory =
            entries.firstOrNull { it.key == key } ?: PLANNED
    }
}

enum class ReaderMode(val key: String, val labelRu: String) {
    WEBTOON("webtoon", "Сверху вниз (вебтун)"),
    BOTTOM_TO_TOP("btt", "Снизу вверх"),
    LTR("ltr", "Слева направо"),
    RTL("rtl", "Справа налево");

    companion object {
        fun fromKey(key: String?): ReaderMode =
            entries.firstOrNull { it.key == key } ?: WEBTOON
    }
}

enum class NovelTheme(val key: String, val labelRu: String) {
    DARK("dark", "Тёмная"),
    SEPIA("sepia", "Сепия"),
    LIGHT("light", "Светлая");

    companion object {
        fun fromKey(key: String?): NovelTheme =
            entries.firstOrNull { it.key == key } ?: DARK
    }
}

data class SourceInfo(
    val id: String,
    val name: String,
    val baseUrl: String,
    val loginUrl: String,
    val languages: Set<MangaLanguage>,
    val contentType: ContentType = ContentType.MANGA,
    val isAdult: Boolean = false,
    val supportsDirectLogin: Boolean = false,
    val supportsTokenAuth: Boolean = false,
    val description: String = ""
) {
    val languageLabel: String
        get() = when {
            languages.contains(MangaLanguage.RU) && languages.contains(MangaLanguage.EN) -> "RU / EN"
            languages.contains(MangaLanguage.RU) -> "RU"
            else -> "EN"
        }
}

data class MangaItem(
    val sourceId: String,
    val sourceName: String,
    val id: String,
    val title: String,
    val altTitle: String = "",
    val coverUrl: String,
    val language: MangaLanguage,
    val contentType: ContentType = ContentType.MANGA,
    val rating: String = "",
    val status: String = "",
    val extraRef: String = "",
    val alternateSources: List<MangaItem> = emptyList()
) {
    val uniqueKey: String get() = "$sourceId::$id"
}

data class MangaLibImportResult(
    val totalImported: Int,
    val readingCount: Int,
    val plannedCount: Int,
    val completedCount: Int,
    val droppedCount: Int,
    val favoritesAsCompleted: Int
)

data class MangaDetails(
    val manga: MangaItem,
    val description: String,
    val author: String = "",
    val status: String = "",
    val genres: List<String> = emptyList(),
    val chapters: List<ChapterItem> = emptyList()
)

data class ChapterItem(
    val sourceId: String,
    val mangaId: String,
    val id: String,
    val title: String,
    val number: String,
    val volume: String = "",
    val language: MangaLanguage = MangaLanguage.RU,
    val contentType: ContentType = ContentType.MANGA,
    val scanlator: String = "",
    val date: String = "",
    val isPaid: Boolean = false,
    val extraRef: String = ""
) {
    val uniqueKey: String get() = "$sourceId::$mangaId::$id"

    val displayTitle: String
        get() {
            val base = buildString {
                if (volume.isNotBlank() && volume != "0") {
                    append("Том $volume ")
                }
                if (number.isNotBlank()) {
                    append("Глава $number")
                } else if (title.isNotBlank()) {
                    append(title)
                } else {
                    append("Глава")
                }
            }.trim()
            return if (title.isNotBlank() && !base.contains(title, ignoreCase = true) && number.isNotBlank()) {
                "$base — $title"
            } else {
                base
            }
        }
}

data class PageItem(
    val index: Int,
    val imageUrl: String,
    val localPath: String? = null,
    val referer: String? = null
)

data class ImageServerOption(
    val id: String,
    val label: String,
    val url: String = ""
)

sealed class ChapterContent {
    data class Pages(val pages: List<PageItem>, val isOffline: Boolean) : ChapterContent()
    data class NovelText(val title: String, val paragraphs: List<String>, val isOffline: Boolean) : ChapterContent()
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED
}

data class DownloadTaskState(
    val chapterKey: String,
    val mangaKey: String,
    val mangaTitle: String,
    val chapterTitle: String,
    val currentPage: Int,
    val totalPages: Int,
    val status: DownloadStatus,
    val error: String? = null
)
