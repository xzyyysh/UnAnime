package com.notanime.es.scraper

import com.notanime.es.NotAnimeConfig
import com.notanime.es.net.Fetcher
import com.notanime.es.util.UnAnimeLog
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.util.concurrent.ConcurrentHashMap

data class ServerOption(
    val nume: Int,
    val label: String
)

data class EmbedServer(
    val name: String,
    val lang: String,
    val url: String,
    val icon: String = ""
)

data class EpisodeNav(
    val prev: String?,
    val next: String?,
    val titleUrl: String?
)

data class EpisodeScreenshot(
    val thumb: String,
    val full: String
)

data class EpisodeData(
    val postId: Int,
    val type: String,
    val servers: List<ServerOption>,
    val nav: EpisodeNav,
    val seasonEpisodes: List<SeasonEpisodes>,
    val embedUrl: String?,
    val embedServers: List<EmbedServer>,
    val image: String? = null,
    val poster: String? = null,
    val title: String? = null,
    val animeTitle: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val gallery: List<EpisodeScreenshot> = emptyList()
)

object EpisodeScraper {

    private const val CACHE_TTL_MS = 30_000L
    private const val EMBED_TIMEOUT_MS = 4_000L

    private val cache = ConcurrentHashMap<String, Pair<Long, EpisodeData>>()

    private val playerUrlRegex = Regex("go_to_player\\('([^']+)'\\)")
    private val odClassRegex = Regex("\\s+")
    private val episodeHeaderRegex = Regex("(\\d+)\\s*x\\s*(\\d+)")

    fun parseEpisodePage(doc: Document): Triple<Int, String, Pair<List<ServerOption>, EpisodeNav>> {
        val first = doc.selectFirst("li.dooplay_player_option")
        val postId = first?.attr("data-post")?.toIntOrNull() ?: 0
        val type = first?.attr("data-type") ?: "tv"
        val servers = mutableListOf<ServerOption>()
        for (li in doc.select("li.dooplay_player_option")) {
            val nume = li.attr("data-nume").toIntOrNull() ?: 0
            if (nume != 0) {
                servers.add(ServerOption(nume, li.selectFirst(".title")?.text()?.trim().orEmpty()))
            }
        }
        var prev: String? = null
        var next: String? = null
        var titleUrl: String? = null
        for (el in doc.select(".pag_episodes a")) {
            val href = el.attr("href")
            val text = el.text().lowercase()
            when {
                text.contains("anterior") -> prev = href.takeIf { it != "#" }
                text.contains("siguiente") -> next = href.takeIf { it != "#" }
                href.contains("/online/") -> titleUrl = href
            }
        }
        return Triple(postId, type, servers to EpisodeNav(prev, next, titleUrl))
    }

    fun parseEmbed(html: String, embedUrl: String): List<EmbedServer> {
        val doc = Jsoup.parse(html)
        val servers = mutableListOf<EmbedServer>()
        var lang = ""
        for (el in doc.select("[onclick*=go_to_player]")) {
            val group = el.closest(".OD")
            if (group != null) {
                lang = group.className()
                    .split(odClassRegex)
                    .firstOrNull { it.startsWith("OD_") && it != "ODDIV" }
                    ?.substring(3)
                    ?.replace('_', ' ')
                    ?: lang
            }
            val url = playerUrlRegex.find(el.attr("onclick"))?.groupValues?.get(1)
            val name = el.selectFirst("span")?.text()?.trim().orEmpty()
            val icon = el.selectFirst("img")?.attr("src").orEmpty()
            val iconUrl = if (icon.startsWith("http") || icon.isEmpty()) {
                icon
            } else {
                runCatching { java.net.URI(embedUrl).resolve(icon).toString() }.getOrDefault(icon)
            }
            if (url != null) servers.add(EmbedServer(name, lang, url, iconUrl))
        }
        return servers
    }

    private val ogTitleSiteSuffixRegex = Regex("\\|\\s*[^|]+$")
    private val ogTitleTagRegex = Regex("【[^】]*】")

    fun cleanOgTitle(raw: String): String = raw
        .replace(ogTitleTagRegex, " ")
        .replace(ogTitleSiteSuffixRegex, "")
        .replace("▷", " ")
        .replace(odClassRegex, " ")
        .trim()

    fun parseGallery(doc: Document): List<EpisodeScreenshot> =
        doc.select("#dt_galery .g-item").mapNotNull { item ->
            val a = item.selectFirst("a") ?: return@mapNotNull null
            val img = item.selectFirst("img") ?: return@mapNotNull null
            val full = a.attr("href").trim().takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val thumb = img.attr("data-src").trim().takeIf { it.startsWith("http") } ?: full
            EpisodeScreenshot(thumb = thumb, full = full)
        }

    suspend fun getEpisode(fetcher: Fetcher, episodeUrl: String): EpisodeData {
        cache[episodeUrl]?.let { (at, data) ->
            if (System.currentTimeMillis() - at < CACHE_TTL_MS) return data
        }
        val data = loadEpisode(fetcher, episodeUrl)
        cache[episodeUrl] = System.currentTimeMillis() to data
        return data
    }

    private suspend fun loadEpisode(fetcher: Fetcher, episodeUrl: String): EpisodeData {
        val html = fetcher.html(episodeUrl)
        val doc = Jsoup.parse(html)
        val (postId, type, serversAndNav) = parseEpisodePage(doc)
        if (postId == 0) throw IllegalStateException("postId not found for $episodeUrl")
        val (servers, nav) = serversAndNav
        val seasonEpisodes = TitleScraper.parseSeasonBoxes(doc)
        val image = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
        val posterImg = doc.selectFirst(".sheader .poster img")
        val poster = if (posterImg != null) {
            val src = if (posterImg.hasAttr("data-src")) posterImg.attr("data-src") else posterImg.attr("src")
            src.trim().takeIf { it.startsWith("http") }
        } else {
            null
        }
        val animeTitle = doc.selectFirst(".pag_episodes a[href*=/online/]")
            ?.attr("title")?.trim()?.takeIf { it.isNotEmpty() }
        val headerNumbers = doc.selectFirst("h1.epih1")?.text()
            ?.let { episodeHeaderRegex.find(it)?.groupValues }
        val season = headerNumbers?.get(1)?.toIntOrNull()
        val episode = headerNumbers?.get(2)?.toIntOrNull()
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.let(::cleanOgTitle)?.takeIf { it.isNotEmpty() }
        UnAnimeLog.d("episode", "postId=$postId type=$type servers=${servers.size}")
        var embedUrl: String? = null
        try {
            val data = withTimeoutOrNull(EMBED_TIMEOUT_MS) {
                fetcher.json(
                    "${NotAnimeConfig.ORIGIN}/wp-json/dooplayer/v1/post/$postId?type=$type&source=1"
                )
            }
            embedUrl = data?.optString("embed_url")?.takeIf { it.isNotEmpty() }
            UnAnimeLog.d("episode", "embed=$embedUrl")
        } catch (e: Exception) {
            UnAnimeLog.w("episode", "dooplayer failed for postId=$postId", e)
            embedUrl = null
        }
        val embedServers = embedUrl?.let { url ->
            try {
                val html = withTimeoutOrNull(EMBED_TIMEOUT_MS) { fetcher.html(url) }
                if (html == null) {
                    UnAnimeLog.w("episode", "embed timed out: $url")
                    emptyList()
                } else {
                    parseEmbed(html, url).also {
                        UnAnimeLog.d("episode", "embed servers=${it.size}")
                    }
                }
            } catch (e: Exception) {
                UnAnimeLog.w("episode", "embed parse failed: ${e.message}")
                emptyList()
            }
        } ?: emptyList()
        return EpisodeData(
            postId, type, servers, nav, seasonEpisodes, embedUrl, embedServers,
            image, poster, title, animeTitle, season, episode, parseGallery(doc)
        )
    }
}
