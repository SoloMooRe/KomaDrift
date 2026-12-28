package com.mangaflow.app

import com.mangaflow.app.data.local.ProxyConfig
import com.mangaflow.app.data.local.ProxyProtocol
import com.mangaflow.app.data.model.ChapterItem
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaLanguage
import com.mangaflow.app.data.model.SourceInfo
import com.mangaflow.app.data.network.ImageValidation
import com.mangaflow.app.data.network.ProxyHostMatcher
import com.mangaflow.app.data.source.GroupLeSource
import com.mangaflow.app.data.source.SourceRegistry
import com.mangaflow.app.data.update.AppUpdateManager
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaModelsTest {

    @Test
    fun libraryCategoriesMatchRequiredRussianLabels() {
        assertEquals("Читаю", LibraryCategory.READING.labelRu)
        assertEquals("В планах", LibraryCategory.PLANNED.labelRu)
        assertEquals("Прочитано", LibraryCategory.COMPLETED.labelRu)
        assertEquals("Брошено", LibraryCategory.DROPPED.labelRu)
        assertEquals(LibraryCategory.DROPPED, LibraryCategory.fromKey("dropped"))
        assertEquals(LibraryCategory.PLANNED, LibraryCategory.fromKey("unknown"))
    }

    @Test
    fun chapterDisplayTitleFormatsVolumeAndNumber() {
        val ch = ChapterItem(
            sourceId = "mangalib",
            mangaId = "7965--chainsaw-man",
            id = "223269",
            title = "Собака и бензопила",
            number = "1",
            volume = "1"
        )
        assertEquals("Том 1 Глава 1 — Собака и бензопила", ch.displayTitle)
    }

    @Test
    fun sourceRegistryIncludesReadMangaHentaiLibAndRanobeSources() {
        val registry = SourceRegistry(OkHttpClient())
        val allIds = registry.getAllInfo().map { it.id }.toSet()

        val ruManga = registry.getActiveSources(allIds, MangaLanguage.RU, ContentType.MANGA).map { it.info.id }
        assertTrue("mangalib" in ruManga)
        assertTrue("hentailib" in ruManga)
        assertTrue("slashlib" in ruManga)
        assertTrue("readmanga" in ruManga)
        assertTrue("seimanga" in ruManga)
        assertTrue("selfmanga" in ruManga)
        assertTrue("mintmanga" in ruManga)
        assertTrue("comx" !in allIds)
        assertTrue("ranobelib" !in ruManga)

        val ruRanobe = registry.getActiveSources(allIds, MangaLanguage.RU, ContentType.RANOBE).map { it.info.id }
        assertTrue("ranobelib" in ruRanobe)
        assertTrue("librebook" in ruRanobe)
        assertTrue("selflib" in ruRanobe)
        assertTrue("freewebnovel" !in ruRanobe)

        val enRanobe = registry.getActiveSources(allIds, MangaLanguage.EN, ContentType.RANOBE).map { it.info.id }
        assertTrue("freewebnovel" in enRanobe)
        assertTrue("novelbin" in enRanobe)
    }

    @Test
    fun updateVersionComparisonAndRepoNormalizationWork() {
        assertTrue(AppUpdateManager.isNewerVersion("1.2.1", "1.2.0"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.10.0", "1.2.0"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(AppUpdateManager.isNewerVersion("1.2.0", "1.2.0"))
        assertFalse(AppUpdateManager.isNewerVersion("1.1.9", "1.2.0"))

        assertEquals("user/KomaDrift", AppUpdateManager.normalizeRepoSlug("https://github.com/user/KomaDrift.git"))
        assertEquals("user/KomaDrift", AppUpdateManager.normalizeRepoSlug("user/KomaDrift"))
        assertNull(AppUpdateManager.normalizeRepoSlug("invalid-repo"))

        val sampleJson = """
            {
              "tag_name": "v1.3.0",
              "name": "KomaDrift v1.3.0",
              "body": "- Новые источники",
              "html_url": "https://github.com/user/KomaDrift/releases/tag/v1.3.0",
              "assets": [
                {
                  "name": "KomaDrift.apk",
                  "size": 12345678,
                  "browser_download_url": "https://github.com/user/KomaDrift/releases/download/v1.3.0/KomaDrift.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdateManager.parseReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("1.3.0", parsed!!.versionName)
        assertEquals("KomaDrift.apk", parsed.apkFileName)
        assertEquals(12345678L, parsed.apkSizeBytes)
        assertTrue(parsed.apkDownloadUrl.endsWith("KomaDrift.apk"))
    }

    @Test
    fun chapterSortingOrdersMixedTranslatorsChronologically() {
        val mixed = listOf(
            ChapterItem("remanga", "m1", "c4", "", number = "4", volume = "", scanlator = "Team B"),
            ChapterItem("remanga", "m1", "c1", "", number = "1", volume = "1", scanlator = "Team A"),
            ChapterItem("remanga", "m1", "c3", "", number = "3", volume = "1", scanlator = "Team B"),
            ChapterItem("remanga", "m1", "c2", "", number = "2", volume = "", scanlator = "Team A"),
            ChapterItem("remanga", "m1", "c10", "", number = "10", volume = "2", scanlator = "Team C")
        )
        val sorted = ChapterItem.sortAscending(mixed)
        assertEquals(listOf("1", "2", "3", "4", "10"), sorted.map { it.number })

        val perVol = listOf(
            ChapterItem("rm", "m2", "v2c1", "", number = "1", volume = "2", scanlator = "Team B"),
            ChapterItem("rm", "m2", "v1c2", "", number = "2", volume = "1", scanlator = "Team A"),
            ChapterItem("rm", "m2", "v1c1", "", number = "1", volume = "1", scanlator = "Team A")
        )
        val sortedPerVol = ChapterItem.sortAscending(perVol)
        assertEquals(listOf("v1c1", "v1c2", "v2c1"), sortedPerVol.map { it.id })
    }

    @Test
    fun groupLePageParsingHandlesAllTupleFormatsServersAndValidation() {
        val src = GroupLeSource(
            client = OkHttpClient(),
            mirrors = listOf("https://a.zazaza.me"),
            info = SourceInfo(
                id = "readmanga",
                name = "ReadManga",
                baseUrl = "https://a.zazaza.me",
                loginUrl = "https://a.zazaza.me/internal/auth",
                languages = setOf(MangaLanguage.RU),
                contentType = ContentType.MANGA
            )
        )
        val block = """
            [
              ['https://h1.one-way.work/', '', 'auto/12/34/01.jpg?t=123', 1000, 1400, 'https://stale.rmr.rocks/alt.jpg'],
              ['auto/12/34/', 'https://h2.one-way.work/', '02.jpg', 1000, 1400],
              ['https://resh3.one-way.work/', 'https://old.example/manga/', 'auto/12/34/page #3.png?t=9', 1000, 1400]
            ]
        """.trimIndent()
        val afterPics = """, false, [{path:"https://h4.one-way.work/", res:true}, {'path':'https://m2.rmr.rocks/'}]);"""
        val servers = src.extractReaderServers(afterPics)
        assertTrue("https://h4.one-way.work/" in servers)
        assertTrue("https://m2.rmr.rocks/" in servers)

        val pages = src.buildPagesFromBlock(block, servers, "https://a.zazaza.me", isUserVip = false)
        assertEquals(3, pages.size)
        // Official application_reader.js uses g[5] when !current_user_vip, with g[0]+g[2] as immediate fallback
        assertEquals("https://stale.rmr.rocks/alt.jpg", pages[0].imageUrl)
        assertTrue("https://h1.one-way.work/auto/12/34/01.jpg" in pages[0].fallbackUrls)
        assertTrue(pages[0].fallbackUrls.any { it.startsWith("https://h4.one-way.work/") })

        // VIP mode uses g[0]+g[2] as primary and g[5] as fallback
        val vipPages = src.buildPagesFromBlock(block, servers, "https://a.zazaza.me", isUserVip = true)
        assertEquals("https://h1.one-way.work/auto/12/34/01.jpg", vipPages[0].imageUrl)
        assertTrue("https://stale.rmr.rocks/alt.jpg" in vipPages[0].fallbackUrls)
        // middle + host + end format
        assertEquals("https://h2.one-way.work/auto/12/34/02.jpg", pages[1].imageUrl)
        // /manga/ prefix + //resh -> //h + space/# encoding
        assertEquals("https://h3.one-way.work/auto/12/34/page%20%233.png", pages[2].imageUrl)

        // Image magic validation rejects HTML/stubs and accepts real JPEG/PNG
        val htmlStub = "<!DOCTYPE html><html><body>Error 404</body></html>".repeat(3).toByteArray()
        assertFalse(ImageValidation.isValidImageBytes(htmlStub))
        val jpegBytes = ByteArray(128).apply {
            this[0] = 0xFF.toByte(); this[1] = 0xD8.toByte(); this[2] = 0xFF.toByte()
        }
        assertTrue(ImageValidation.isValidImageBytes(jpegBytes))
        val pngBytes = ByteArray(128).apply {
            this[0] = 0x89.toByte(); this[1] = 0x50; this[2] = 0x4E; this[3] = 0x47
        }
        assertTrue(ImageValidation.isValidImageBytes(pngBytes))
    }

    @Test
    fun proxyStringParsingAndPerSiteRoutingWorkCorrectly() {
        val base = ProxyConfig()
        val p1 = ProxyConfig.parseProxyString("http://alice:sec123@185.10.20.30:8080", base)
        assertNotNull(p1)
        assertEquals(ProxyProtocol.HTTP, p1!!.protocol)
        assertEquals("185.10.20.30", p1.host)
        assertEquals(8080, p1.port)
        assertEquals("alice", p1.username)
        assertEquals("sec123", p1.password)

        val p2 = ProxyConfig.parseProxyString("192.168.1.5:3128:bob:pass99", base)
        assertNotNull(p2)
        assertEquals("192.168.1.5", p2!!.host)
        assertEquals(3128, p2.port)
        assertEquals("bob", p2.username)
        assertEquals("pass99", p2.password)

        val p3 = ProxyConfig.parseProxyString("socks5://127.0.0.1:10808", base)
        assertNotNull(p3)
        assertEquals(ProxyProtocol.SOCKS5, p3!!.protocol)
        assertEquals("127.0.0.1", p3.host)
        assertEquals(10808, p3.port)

        val cfg = p1.copy(
            enabled = true,
            proxiedSourceIds = setOf("mangadex", "mangalib"),
            proxyGithubUpdates = false
        )
        assertTrue(ProxyHostMatcher.shouldProxyHost("api.mangadex.org", cfg))
        assertTrue(ProxyHostMatcher.shouldProxyHost("uploads.mangadex.org", cfg))
        assertTrue(ProxyHostMatcher.shouldProxyHost("img3.cdnlibs.org", cfg))
        assertFalse(ProxyHostMatcher.shouldProxyHost("a.zazaza.me", cfg))
        assertFalse(ProxyHostMatcher.shouldProxyHost("api.github.com", cfg))
        assertFalse(ProxyHostMatcher.shouldProxyHost("127.0.0.1", cfg))
        assertFalse(ProxyHostMatcher.shouldProxyHost("185.10.20.30", cfg))
    }
}
