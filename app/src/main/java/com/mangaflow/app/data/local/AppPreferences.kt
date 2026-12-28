package com.mangaflow.app.data.local

import android.content.Context
import android.content.SharedPreferences
import com.mangaflow.app.BuildConfig
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.NovelTheme
import com.mangaflow.app.data.model.ReaderMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SourceAuthState(
    val isLoggedIn: Boolean = false,
    val username: String = "",
    val bearerToken: String = ""
)

enum class ProxyProtocol(val key: String, val label: String) {
    HTTP("http", "HTTP"),
    SOCKS5("socks5", "SOCKS5");

    companion object {
        fun fromKey(key: String?): ProxyProtocol =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: HTTP
    }
}

enum class DohProvider(val key: String, val label: String, val endpoint: String) {
    OFF("off", "Системный DNS", ""),
    CLOUDFLARE("cloudflare", "Cloudflare (1.1.1.1)", "https://1.1.1.1/dns-query"),
    GOOGLE("google", "Google (8.8.8.8)", "https://8.8.8.8/resolve"),
    ADGUARD("adguard", "AdGuard DNS", "https://dns.adguard-dns.com/resolve");

    companion object {
        fun fromKey(key: String?): DohProvider =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: OFF
    }
}

data class ProxyConfig(
    val enabled: Boolean = false,
    val protocol: ProxyProtocol = ProxyProtocol.HTTP,
    val host: String = "",
    val port: Int = 8080,
    val username: String = "",
    val password: String = "",
    val proxiedSourceIds: Set<String> = emptySet(),
    val proxyGithubUpdates: Boolean = false
) {
    val isValid: Boolean
        get() = host.trim().isNotEmpty() && port in 1..65535

    companion object {
        /**
         * Parses common proxy strings:
         * - http://user:pass@host:port
         * - socks5://user:pass@host:port
         * - user:pass@host:port
         * - host:port:user:pass
         * - host:port
         */
        fun parseProxyString(raw: String, current: ProxyConfig): ProxyConfig? {
            var text = raw.trim()
            if (text.isBlank()) return null

            var protocol = current.protocol
            when {
                text.startsWith("socks5h://", ignoreCase = true) -> {
                    protocol = ProxyProtocol.SOCKS5
                    text = text.substring(10)
                }
                text.startsWith("socks5://", ignoreCase = true) -> {
                    protocol = ProxyProtocol.SOCKS5
                    text = text.substring(9)
                }
                text.startsWith("socks://", ignoreCase = true) -> {
                    protocol = ProxyProtocol.SOCKS5
                    text = text.substring(8)
                }
                text.startsWith("https://", ignoreCase = true) -> {
                    protocol = ProxyProtocol.HTTP
                    text = text.substring(8)
                }
                text.startsWith("http://", ignoreCase = true) -> {
                    protocol = ProxyProtocol.HTTP
                    text = text.substring(7)
                }
            }
            text = text.substringBefore("/").trim()
            if (text.isBlank()) return null

            var user = ""
            var pass = ""
            var hostPort = text

            val atIdx = text.lastIndexOf('@')
            if (atIdx > 0) {
                val creds = text.substring(0, atIdx)
                hostPort = text.substring(atIdx + 1)
                val colon = creds.indexOf(':')
                if (colon >= 0) {
                    user = creds.substring(0, colon)
                    pass = creds.substring(colon + 1)
                } else {
                    user = creds
                }
            } else {
                // Support host:port:user:pass format
                val parts = text.split(":")
                if (parts.size == 4 && parts[1].toIntOrNull() in 1..65535) {
                    return current.copy(
                        protocol = protocol,
                        host = parts[0].trim(),
                        port = parts[1].toInt(),
                        username = parts[2],
                        password = parts[3]
                    )
                }
            }

            val lastColon = hostPort.lastIndexOf(':')
            if (lastColon <= 0) return null
            val host = hostPort.substring(0, lastColon).trim().removePrefix("[").removeSuffix("]")
            val port = hostPort.substring(lastColon + 1).trim().toIntOrNull() ?: return null
            if (host.isBlank() || port !in 1..65535) return null

            return current.copy(
                protocol = protocol,
                host = host,
                port = port,
                username = user,
                password = pass
            )
        }
    }
}

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("mangaflow_prefs", Context.MODE_PRIVATE)

    private val defaultEnabledMangaSources = setOf(
        "mangalib",
        "remanga",
        "mangabuff",
        "senkuro",
        "readmanga",
        "seimanga",
        "selfmanga",
        "hentailib",
        "mangadex",
        "weebcentral",
        "mangapill"
    )

    private val defaultEnabledRanobeSources = setOf(
        "ranobelib",
        "librebook",
        "selflib",
        "freewebnovel",
        "novelbin"
    )

    private val allKnownSourceIds = listOf(
        "mangalib", "hentailib", "slashlib", "remanga", "mangabuff", "senkuro",
        "readmanga", "seimanga", "selfmanga", "mintmanga",
        "mangadex", "weebcentral", "mangapill",
        "ranobelib", "librebook", "selflib", "freewebnovel", "novelbin"
    )

    private val _enabledSources = MutableStateFlow(loadEnabledSources())
    val enabledSources: StateFlow<Set<String>> = _enabledSources.asStateFlow()

    private val _selectedLanguage = MutableStateFlow(loadLanguage())
    val selectedLanguage: StateFlow<MangaLanguage> = _selectedLanguage.asStateFlow()

    private val _ranobeLanguage = MutableStateFlow(loadRanobeLanguage())
    val ranobeLanguage: StateFlow<MangaLanguage> = _ranobeLanguage.asStateFlow()

    private val _readerMode = MutableStateFlow(loadReaderMode())
    val readerMode: StateFlow<ReaderMode> = _readerMode.asStateFlow()

    private val _readerDarkTheme = MutableStateFlow(prefs.getBoolean(KEY_READER_DARK_THEME, true))
    val readerDarkTheme: StateFlow<Boolean> = _readerDarkTheme.asStateFlow()

    private val _readerTrueBlack = MutableStateFlow(prefs.getBoolean(KEY_READER_TRUE_BLACK, false))
    val readerTrueBlack: StateFlow<Boolean> = _readerTrueBlack.asStateFlow()

    private val _readerTrueBlackImages = MutableStateFlow(prefs.getBoolean(KEY_READER_TRUE_BLACK_IMAGES, true))
    val readerTrueBlackImages: StateFlow<Boolean> = _readerTrueBlackImages.asStateFlow()

    // 0.04f..0.25f black-point threshold for OLED image crushing (default 10%)
    private val _readerTrueBlackStrength = MutableStateFlow(
        prefs.getFloat(KEY_READER_TRUE_BLACK_STRENGTH, 0.10f).coerceIn(0.04f, 0.25f)
    )
    val readerTrueBlackStrength: StateFlow<Float> = _readerTrueBlackStrength.asStateFlow()

    private val _readerAutoNextChapter = MutableStateFlow(prefs.getBoolean(KEY_READER_AUTO_NEXT_CHAPTER, false))
    val readerAutoNextChapter: StateFlow<Boolean> = _readerAutoNextChapter.asStateFlow()

    private val _autoDownloadOnRead = MutableStateFlow(prefs.getBoolean(KEY_AUTO_DOWNLOAD_ON_READ, false))
    val autoDownloadOnRead: StateFlow<Boolean> = _autoDownloadOnRead.asStateFlow()

    private val _autoDownloadOnWifi = MutableStateFlow(prefs.getBoolean(KEY_AUTO_DOWNLOAD_WIFI, true))
    val autoDownloadOnWifi: StateFlow<Boolean> = _autoDownloadOnWifi.asStateFlow()

    private val _autoDownloadOnMobile = MutableStateFlow(prefs.getBoolean(KEY_AUTO_DOWNLOAD_MOBILE, false))
    val autoDownloadOnMobile: StateFlow<Boolean> = _autoDownloadOnMobile.asStateFlow()

    // 0.05f..1.0f = custom brightness only inside Reader (defaults to 100% = 1.0f)
    private val _readerBrightness = MutableStateFlow(loadReaderBrightness())
    val readerBrightness: StateFlow<Float> = _readerBrightness.asStateFlow()

    private val _imageServers = MutableStateFlow(loadAllImageServers())
    val imageServers: StateFlow<Map<String, String>> = _imageServers.asStateFlow()

    private val _novelFontSize = MutableStateFlow(prefs.getInt(KEY_NOVEL_FONT_SIZE, 17))
    val novelFontSize: StateFlow<Int> = _novelFontSize.asStateFlow()

    private val _novelTheme = MutableStateFlow(NovelTheme.fromKey(prefs.getString(KEY_NOVEL_THEME, NovelTheme.DARK.key)))
    val novelTheme: StateFlow<NovelTheme> = _novelTheme.asStateFlow()

    private val _offlineOnlyMode = MutableStateFlow(prefs.getBoolean(KEY_OFFLINE_ONLY, false))
    val offlineOnlyMode: StateFlow<Boolean> = _offlineOnlyMode.asStateFlow()

    private val _darkTheme = MutableStateFlow(prefs.getBoolean(KEY_DARK_THEME, true))
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _highRefreshRate = MutableStateFlow(prefs.getBoolean(KEY_HIGH_REFRESH, true))
    val highRefreshRate: StateFlow<Boolean> = _highRefreshRate.asStateFlow()

    private val _githubRepo = MutableStateFlow(loadGithubRepo())
    val githubRepo: StateFlow<String> = _githubRepo.asStateFlow()

    private val _autoCheckUpdates = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true))
    val autoCheckUpdates: StateFlow<Boolean> = _autoCheckUpdates.asStateFlow()

    // Library display preferences (default: "list" matching modern bookmark list design)
    private val _libraryViewMode = MutableStateFlow(prefs.getString(KEY_LIBRARY_VIEW_MODE, "list") ?: "list")
    val libraryViewMode: StateFlow<String> = _libraryViewMode.asStateFlow()

    private val _librarySortBy = MutableStateFlow(prefs.getString(KEY_LIBRARY_SORT_BY, "read_date") ?: "read_date")
    val librarySortBy: StateFlow<String> = _librarySortBy.asStateFlow()

    private val _librarySortDesc = MutableStateFlow(prefs.getBoolean(KEY_LIBRARY_SORT_DESC, true))
    val librarySortDesc: StateFlow<Boolean> = _librarySortDesc.asStateFlow()

    private val _authStates = MutableStateFlow(loadAllAuthStates())
    val authStates: StateFlow<Map<String, SourceAuthState>> = _authStates.asStateFlow()

    private val _proxyConfig = MutableStateFlow(loadProxyConfig())
    val proxyConfig: StateFlow<ProxyConfig> = _proxyConfig.asStateFlow()

    private val _dohProvider = MutableStateFlow(
        DohProvider.fromKey(prefs.getString(KEY_DOH_PROVIDER, DohProvider.OFF.key))
    )
    val dohProvider: StateFlow<DohProvider> = _dohProvider.asStateFlow()

    private fun loadEnabledSources(): Set<String> {
        val migrated = prefs.getBoolean(KEY_V2_SOURCES_MIGRATED, false)
        val mangabuffMigrated = prefs.getBoolean(KEY_V3_MANGABUFF_MIGRATED, false)
        val senkuroComxMigrated = prefs.getBoolean(KEY_V4_SENKURO_COMX_MIGRATED, false)
        val stored = prefs.getStringSet(KEY_ENABLED_SOURCES, null)?.toMutableSet()
        if (stored == null) {
            val defaults = defaultEnabledMangaSources + defaultEnabledRanobeSources
            prefs.edit()
                .putStringSet(KEY_ENABLED_SOURCES, defaults)
                .putBoolean(KEY_V2_SOURCES_MIGRATED, true)
                .putBoolean(KEY_V3_MANGABUFF_MIGRATED, true)
                .putBoolean(KEY_V4_SENKURO_COMX_MIGRATED, true)
                .apply()
            return defaults
        }
        var dirty = false
        if (!migrated) {
            // Preserve existing user toggles and also enable newly added v2 defaults
            stored.addAll(listOf("readmanga", "seimanga", "selfmanga", "hentailib"))
            stored.addAll(defaultEnabledRanobeSources)
            dirty = true
        }
        if (!mangabuffMigrated) {
            stored.add("mangabuff")
            dirty = true
        }
        if (!senkuroComxMigrated) {
            stored.add("senkuro")
            dirty = true
        }
        if (stored.remove("comx")) {
            dirty = true
        }
        if (dirty) {
            prefs.edit()
                .putStringSet(KEY_ENABLED_SOURCES, stored)
                .putBoolean(KEY_V2_SOURCES_MIGRATED, true)
                .putBoolean(KEY_V3_MANGABUFF_MIGRATED, true)
                .putBoolean(KEY_V4_SENKURO_COMX_MIGRATED, true)
                .apply()
        }
        return stored.toSet()
    }

    private fun loadLanguage(): MangaLanguage {
        val code = prefs.getString(KEY_LANGUAGE, MangaLanguage.ALL.code)
        return MangaLanguage.entries.firstOrNull { it.code == code } ?: MangaLanguage.ALL
    }

    private fun loadRanobeLanguage(): MangaLanguage {
        val code = prefs.getString(KEY_RANOBE_LANGUAGE, MangaLanguage.ALL.code)
        return MangaLanguage.entries.firstOrNull { it.code == code } ?: MangaLanguage.ALL
    }

    private fun loadReaderMode(): ReaderMode =
        ReaderMode.fromKey(prefs.getString(KEY_READER_MODE, ReaderMode.WEBTOON.key))

    private fun loadReaderBrightness(): Float {
        val raw = prefs.getFloat(KEY_READER_BRIGHTNESS, 1.0f)
        return if (raw <= 0f) 1.0f else raw.coerceIn(0.05f, 1.0f)
    }

    private fun loadAllImageServers(): Map<String, String> {
        return allKnownSourceIds.mapNotNull { id ->
            val v = prefs.getString("img_server_$id", null)
            if (!v.isNullOrBlank()) id to v else null
        }.toMap()
    }

    private fun loadGithubRepo(): String {
        val saved = prefs.getString(KEY_GITHUB_REPO, null)?.trim()
        return if (!saved.isNullOrBlank()) saved else BuildConfig.GITHUB_REPO
    }

    private fun loadAllAuthStates(): Map<String, SourceAuthState> {
        return allKnownSourceIds.associateWith { id ->
            SourceAuthState(
                isLoggedIn = prefs.getBoolean("auth_logged_$id", false),
                username = prefs.getString("auth_user_$id", "") ?: "",
                bearerToken = prefs.getString("auth_token_$id", "") ?: ""
            )
        }
    }

    private fun loadProxyConfig(): ProxyConfig {
        return ProxyConfig(
            enabled = prefs.getBoolean(KEY_PROXY_ENABLED, false),
            protocol = ProxyProtocol.fromKey(prefs.getString(KEY_PROXY_PROTOCOL, ProxyProtocol.HTTP.key)),
            host = prefs.getString(KEY_PROXY_HOST, "")?.trim().orEmpty(),
            port = prefs.getInt(KEY_PROXY_PORT, 8080).coerceIn(1, 65535),
            username = prefs.getString(KEY_PROXY_USER, "").orEmpty(),
            password = prefs.getString(KEY_PROXY_PASS, "").orEmpty(),
            proxiedSourceIds = prefs.getStringSet(KEY_PROXY_SOURCES, emptySet())?.toSet() ?: emptySet(),
            proxyGithubUpdates = prefs.getBoolean(KEY_PROXY_GITHUB, false)
        )
    }

    fun saveProxyConfig(config: ProxyConfig) {
        val clean = config.copy(
            host = config.host.trim(),
            port = config.port.coerceIn(1, 65535)
        )
        prefs.edit()
            .putBoolean(KEY_PROXY_ENABLED, clean.enabled)
            .putString(KEY_PROXY_PROTOCOL, clean.protocol.key)
            .putString(KEY_PROXY_HOST, clean.host)
            .putInt(KEY_PROXY_PORT, clean.port)
            .putString(KEY_PROXY_USER, clean.username)
            .putString(KEY_PROXY_PASS, clean.password)
            .putStringSet(KEY_PROXY_SOURCES, clean.proxiedSourceIds)
            .putBoolean(KEY_PROXY_GITHUB, clean.proxyGithubUpdates)
            .apply()
        _proxyConfig.value = clean
    }

    fun setDohProvider(provider: DohProvider) {
        prefs.edit().putString(KEY_DOH_PROVIDER, provider.key).apply()
        _dohProvider.value = provider
    }

    fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        val next = _enabledSources.value.toMutableSet()
        if (enabled) next.add(sourceId) else next.remove(sourceId)
        prefs.edit().putStringSet(KEY_ENABLED_SOURCES, next).apply()
        _enabledSources.value = next
    }

    fun setLanguage(language: MangaLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
        _selectedLanguage.value = language
    }

    fun setRanobeLanguage(language: MangaLanguage) {
        prefs.edit().putString(KEY_RANOBE_LANGUAGE, language.code).apply()
        _ranobeLanguage.value = language
    }

    fun setReaderMode(mode: ReaderMode) {
        prefs.edit().putString(KEY_READER_MODE, mode.key).apply()
        _readerMode.value = mode
    }

    fun setReaderDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean(KEY_READER_DARK_THEME, dark).apply()
        _readerDarkTheme.value = dark
    }

    fun setReaderTrueBlack(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_READER_TRUE_BLACK, enabled).apply()
        _readerTrueBlack.value = enabled
        if (enabled && !_readerDarkTheme.value) {
            setReaderDarkTheme(true)
        }
    }

    fun setReaderTrueBlackImages(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_READER_TRUE_BLACK_IMAGES, enabled).apply()
        _readerTrueBlackImages.value = enabled
    }

    fun setReaderTrueBlackStrength(strength: Float) {
        val clamped = strength.coerceIn(0.04f, 0.25f)
        prefs.edit().putFloat(KEY_READER_TRUE_BLACK_STRENGTH, clamped).apply()
        _readerTrueBlackStrength.value = clamped
    }

    fun setReaderAutoNextChapter(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_READER_AUTO_NEXT_CHAPTER, enabled).apply()
        _readerAutoNextChapter.value = enabled
    }

    fun setAutoDownloadOnRead(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD_ON_READ, enabled).apply()
        _autoDownloadOnRead.value = enabled
    }

    fun setAutoDownloadOnWifi(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD_WIFI, enabled).apply()
        _autoDownloadOnWifi.value = enabled
    }

    fun setAutoDownloadOnMobile(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD_MOBILE, enabled).apply()
        _autoDownloadOnMobile.value = enabled
    }

    fun getLastCacheAutoCleanupMs(): Long = prefs.getLong(KEY_LAST_CACHE_CLEANUP_MS, 0L)

    fun setLastCacheAutoCleanupMs(timestampMs: Long) {
        prefs.edit().putLong(KEY_LAST_CACHE_CLEANUP_MS, timestampMs).apply()
    }

    fun setReaderBrightness(brightness: Float) {
        val value = brightness.coerceIn(0.05f, 1.0f)
        prefs.edit().putFloat(KEY_READER_BRIGHTNESS, value).apply()
        _readerBrightness.value = value
    }

    fun getImageServer(sourceId: String): String? = _imageServers.value[sourceId]

    fun setImageServer(sourceId: String, serverId: String) {
        prefs.edit().putString("img_server_$sourceId", serverId).apply()
        _imageServers.value = _imageServers.value.toMutableMap().apply {
            put(sourceId, serverId)
        }
    }

    fun setNovelFontSize(sizeSp: Int) {
        val clamped = sizeSp.coerceIn(13, 28)
        prefs.edit().putInt(KEY_NOVEL_FONT_SIZE, clamped).apply()
        _novelFontSize.value = clamped
    }

    fun setNovelTheme(theme: NovelTheme) {
        prefs.edit().putString(KEY_NOVEL_THEME, theme.key).apply()
        _novelTheme.value = theme
    }

    fun setOfflineOnlyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OFFLINE_ONLY, enabled).apply()
        _offlineOnlyMode.value = enabled
    }

    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
        _darkTheme.value = enabled
    }

    fun setHighRefreshRate(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIGH_REFRESH, enabled).apply()
        _highRefreshRate.value = enabled
    }

    fun setGithubRepo(repo: String) {
        val clean = repo.trim()
        prefs.edit().putString(KEY_GITHUB_REPO, clean).apply()
        _githubRepo.value = clean
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
        _autoCheckUpdates.value = enabled
    }

    fun setLibraryViewMode(mode: String) {
        prefs.edit().putString(KEY_LIBRARY_VIEW_MODE, mode).apply()
        _libraryViewMode.value = mode
    }

    fun setLibrarySortBy(sortBy: String) {
        prefs.edit().putString(KEY_LIBRARY_SORT_BY, sortBy).apply()
        _librarySortBy.value = sortBy
    }

    fun setLibrarySortDesc(desc: Boolean) {
        prefs.edit().putBoolean(KEY_LIBRARY_SORT_DESC, desc).apply()
        _librarySortDesc.value = desc
    }

    fun saveSourceAuth(sourceId: String, isLoggedIn: Boolean, username: String = "", bearerToken: String = "") {
        prefs.edit()
            .putBoolean("auth_logged_$sourceId", isLoggedIn)
            .putString("auth_user_$sourceId", username)
            .putString("auth_token_$sourceId", bearerToken)
            .apply()
        _authStates.value = _authStates.value.toMutableMap().apply {
            put(sourceId, SourceAuthState(isLoggedIn, username, bearerToken))
        }
    }

    fun clearSourceAuth(sourceId: String) {
        saveSourceAuth(sourceId, isLoggedIn = false, username = "", bearerToken = "")
    }

    fun getBearerToken(sourceId: String): String =
        _authStates.value[sourceId]?.bearerToken.orEmpty()

    companion object {
        private const val KEY_ENABLED_SOURCES = "enabled_sources"
        private const val KEY_V2_SOURCES_MIGRATED = "v2_sources_migrated"
        private const val KEY_V3_MANGABUFF_MIGRATED = "v3_mangabuff_migrated"
        private const val KEY_V4_SENKURO_COMX_MIGRATED = "v4_senkuro_comx_migrated"
        private const val KEY_LANGUAGE = "manga_language"
        private const val KEY_RANOBE_LANGUAGE = "ranobe_language"
        private const val KEY_READER_MODE = "reader_mode"
        private const val KEY_READER_DARK_THEME = "reader_dark_theme"
        private const val KEY_READER_TRUE_BLACK = "reader_true_black"
        private const val KEY_READER_TRUE_BLACK_IMAGES = "reader_true_black_images"
        private const val KEY_READER_TRUE_BLACK_STRENGTH = "reader_true_black_strength"
        private const val KEY_READER_AUTO_NEXT_CHAPTER = "reader_auto_next_chapter"
        private const val KEY_AUTO_DOWNLOAD_ON_READ = "auto_download_on_read"
        private const val KEY_AUTO_DOWNLOAD_WIFI = "auto_download_wifi"
        private const val KEY_AUTO_DOWNLOAD_MOBILE = "auto_download_mobile"
        private const val KEY_LAST_CACHE_CLEANUP_MS = "last_cache_auto_cleanup_ms"
        private const val KEY_READER_BRIGHTNESS = "reader_brightness"
        private const val KEY_NOVEL_FONT_SIZE = "novel_font_size"
        private const val KEY_NOVEL_THEME = "novel_theme"
        private const val KEY_OFFLINE_ONLY = "offline_only"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_HIGH_REFRESH = "high_refresh_120hz"
        private const val KEY_GITHUB_REPO = "github_update_repo"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_LIBRARY_VIEW_MODE = "library_view_mode"
        private const val KEY_LIBRARY_SORT_BY = "library_sort_by"
        private const val KEY_LIBRARY_SORT_DESC = "library_sort_desc"
        private const val KEY_PROXY_ENABLED = "proxy_enabled"
        private const val KEY_PROXY_PROTOCOL = "proxy_protocol"
        private const val KEY_PROXY_HOST = "proxy_host"
        private const val KEY_PROXY_PORT = "proxy_port"
        private const val KEY_PROXY_USER = "proxy_user"
        private const val KEY_PROXY_PASS = "proxy_pass"
        private const val KEY_PROXY_SOURCES = "proxy_sources"
        private const val KEY_PROXY_GITHUB = "proxy_github_updates"
        private const val KEY_DOH_PROVIDER = "doh_provider"
    }
}
