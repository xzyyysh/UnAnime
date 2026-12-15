package com.notanime.es.scraper

import com.notanime.es.NotAnimeConfig
import com.notanime.es.net.Fetcher
import com.notanime.es.util.UnAnimeLog
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class ServerOption(
    val nume: Int,
    val label: String
)

data class EmbedServer(
    val name: String,
    val lang: String,
    val url: String,
    val icon: String = "",
    val color: String = ""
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
    val gallery: List<EpisodeScreenshot> = emptyList(),
    val playerBanner: String? = null
)

object EpisodeScraper {

    private const val CACHE_TTL_MS = 30_000L
    private const val EMBED_TIMEOUT_MS = 6_000L
    private const val ATTEMPTS = 2

    private val cache = ConcurrentHashMap<String, Pair<Long, EpisodeData>>()

    private val odClassRegex = Regex("\\s+")
    private val linksNonceRegex = Regex(""""linksnonce":"([a-f0-9]+)"""")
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
                href.contains("/anime/") || href.contains("/online/") -> titleUrl = href
            }
        }
        return Triple(postId, type, servers to EpisodeNav(prev, next, titleUrl))
    }

    fun extractLinksNonce(html: String): String? = linksNonceRegex.find(html)?.groupValues?.get(1)

    fun parseEmbed(html: String): List<EmbedServer> = MultiserverPro.parse(html)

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
        val gallery = parseGallery(doc)
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
        val posterImg = doc.selectFirst(".sheader .poster img")
        val poster = if (posterImg != null) {
            val src = if (posterImg.hasAttr("data-src")) posterImg.attr("data-src") else posterImg.attr("src")
            src.trim().takeIf { it.startsWith("http") }
        } else {
            null
        }
        val animeTitle = doc.selectFirst(".pag_episodes a[href*=/anime/], .pag_episodes a[href*=/online/]")
            ?.attr("title")?.trim()?.takeIf { it.isNotEmpty() }
        val headerNumbers = doc.selectFirst("h1.epih1")?.text()
            ?.let { episodeHeaderRegex.find(it)?.groupValues }
        val season = headerNumbers?.get(1)?.toIntOrNull()
        val episode = headerNumbers?.get(2)?.toIntOrNull()
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.let(::cleanOgTitle)?.takeIf { it.isNotEmpty() }
        UnAnimeLog.d("episode", "postId=$postId type=$type servers=${servers.size}")
        val nonce = extractLinksNonce(html)
        val embeds = loadEmbeds(fetcher, postId, type, servers, nonce, episodeUrl)
        val embedUrl = embeds.url
        val embedServers = embeds.servers
        val image = ogImage ?: gallery.firstOrNull()?.full
        return EpisodeData(
            postId, type, servers, nav, seasonEpisodes, embedUrl, embedServers,
            image, poster, title, animeTitle, season, episode, gallery,
            embeds.banner
        )
    }

    private suspend fun loadEmbeds(
        fetcher: Fetcher,
        postId: Int,
        type: String,
        servers: List<ServerOption>,
        nonce: String?,
        episodeUrl: String
    ): Embeds {
        if (nonce == null) {
            UnAnimeLog.w("episode", "linksnonce not found for postId=$postId")
            return Embeds(null, emptyList())
        }
        val numes = servers.map { it.nume }.ifEmpty { listOf(1) }
        val collected = mutableListOf<EmbedServer>()
        var firstEmbed: String? = null
        var banner: String? = null
        for (nume in numes) {
            val body = mapOf(
                "action" to "doo_player_ajax",
                "post" to postId.toString(),
                "nume" to nume.toString(),
                "type" to type,
                "nonce" to nonce
            )
            val payload = postEmbed(fetcher, episodeUrl, body, nume)
            val embedUrl = payload
                ?.let { runCatching { JSONObject(it).optString("embed_url") }.getOrNull() }
                ?.takeIf { it.startsWith("http") }
                ?: continue
            if (firstEmbed == null) firstEmbed = embedUrl
            val embedHtml = runCatching {
                withTimeoutOrNull(EMBED_TIMEOUT_MS) { fetcher.html(embedUrl) }
            }.getOrNull()
            if (embedHtml == null) {
                UnAnimeLog.w("episode", "embed load failed: $embedUrl")
                continue
            }
            if (banner == null) {
                banner = MultiserverPro.bannerOf(embedHtml)?.takeIf { it.startsWith("http") }
            }
            collected.addAll(parseEmbed(embedHtml))
        }
        val unique = collected.distinctBy { it.url }
        UnAnimeLog.d("episode", "embed=$firstEmbed servers=${unique.size} banner=${banner != null}")
        return Embeds(firstEmbed, unique, banner)
    }

    private suspend fun stillActive(): Boolean = try {
        currentCoroutineContext().ensureActive()
        true
    } catch (_: kotlinx.coroutines.CancellationException) {
        false
    }

    private suspend fun postEmbed(
        fetcher: Fetcher,
        episodeUrl: String,
        body: Map<String, String>,
        nume: Int
    ): String? {
        for (root in ajaxRoots(episodeUrl)) {
            repeat(ATTEMPTS) { attempt ->
                val result = runCatching {
                    withTimeoutOrNull(EMBED_TIMEOUT_MS) {
                        fetcher.postForm("$root/wp-admin/admin-ajax.php", body, episodeUrl)
                    }
                }
                result.getOrNull()?.let { return it }
                val error = result.exceptionOrNull()
                if (error is kotlinx.coroutines.CancellationException && !stillActive()) throw error
                UnAnimeLog.w(
                    "episode",
                    "player ajax failed nume=$nume attempt=${attempt + 1} root=$root: ${error?.message ?: "timeout"}"
                )
                if (clientError(error)) break
                if (attempt < ATTEMPTS - 1) delay(400)
            }
        }
        return null
    }

    private fun clientError(error: Throwable?): Boolean {
        val message = error?.message ?: return false
        if (!message.startsWith("direct ")) return false
        val code = message.removePrefix("direct ").takeWhile { it.isDigit() }.toIntOrNull() ?: return false
        return code in 400..499
    }

    private fun ajaxRoots(episodeUrl: String): List<String> {
        val root = runCatching {
            val uri = java.net.URI(episodeUrl)
            "${uri.scheme}://${uri.host}"
        }.getOrNull()
        val toggled = root?.let { value ->
            val host = value.substringAfter("://")
            if (host.startsWith("www.")) value.replace("://www.", "://") else "https://www.$host"
        }
        return listOfNotNull(root, toggled, NotAnimeConfig.originOf(episodeUrl)).distinct()
    }

    private data class Embeds(
        val url: String?,
        val servers: List<EmbedServer>,
        val banner: String? = null
    )
}
