package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import java.io.IOException
import java.net.URI

object Streamwish {

    private val linksRegex = Regex("""links\s*=\s*\{[^}]*\}""")
    private val entryRegex = Regex("""["']?([A-Za-z_]+\d?)["']?\s*:\s*["']([^"']+)["']""")
    private val m3u8Regex = Regex("""https?://[^"'\s]+?\.m3u8[^"'\s]*""", RegexOption.IGNORE_CASE)

    fun hostOf(url: String): String? = runCatching { URI(url).host }.getOrNull()?.lowercase()

    suspend fun resolve(url: String): StreamInfo {
        val html = fetch(url)
        UnAnimeLog.d("streamwish", "page $url bytes=${html.length}")
        return fromHtml(url, html) ?: throw IOException("streamwish: stream not found")
    }

    fun fromHtml(url: String, html: String): StreamInfo? {
        val js = Packer.unpack(html) ?: return null
        val host = hostOf(url) ?: return null
        val video = findStream(js, host) ?: return null
        UnAnimeLog.d("streamwish", "hit $url -> ${video.take(90)}")
        return StreamInfo(
            host = host,
            videoId = null,
            qualities = listOf(StreamQuality("auto", video)),
            referer = url
        )
    }

    private suspend fun fetch(url: String): String {
        val page = CronetHttp.get(url, mapOf("referer" to "https://darkanimes.com/"))
        if (!page.isSuccessful) throw IOException("embed ${page.code}")
        return page.body
    }

    private fun findStream(js: String, host: String): String? {
        val links = linksRegex.find(js)?.value
        if (links != null) {
            val entries = entryRegex.findAll(links)
                .map { it.groupValues[1] to it.groupValues[2] }
                .filter { (_, value) -> value.contains(".m3u8") || value.contains(".txt") }
                .sortedByDescending { (key, _) -> key.filter { it.isDigit() }.toIntOrNull() ?: 0 }
            for ((_, value) in entries) return absolute(value, host)
        }
        m3u8Regex.find(js)?.let { return absolute(it.value, host) }
        return null
    }

    private fun absolute(value: String, host: String): String =
        if (value.startsWith("http")) value else "https://$host${if (value.startsWith("/")) "" else "/"}$value"
}
