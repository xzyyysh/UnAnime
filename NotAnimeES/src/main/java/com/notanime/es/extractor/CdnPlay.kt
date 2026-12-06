package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import java.io.IOException
import java.net.URI

object CdnPlay {

    private val playIdRegex = Regex("""/play/([A-Za-z0-9]{16,64})/?$""")

    fun matches(url: String): Boolean = playIdRegex.containsMatchIn(pathOf(url))

    private fun pathOf(url: String): String = runCatching { URI(url).path.orEmpty() }.getOrDefault("")

    fun idOf(url: String): String? = playIdRegex.find(pathOf(url))?.groupValues?.get(1)

    suspend fun resolve(url: String): StreamInfo {
        val id = idOf(url) ?: throw IOException("cdnplay: no id")
        val origin = originOf(url) ?: throw IOException("cdnplay: no origin")
        val stream = "$origin/m3u8/$id"
        val page = CronetHttp.get(stream, mapOf("referer" to "https://darkanimes.com/"))
        if (!page.isSuccessful) throw IOException("cdnplay ${page.code}")
        if (!page.body.trimStart().startsWith("#EXTM3U")) throw IOException("cdnplay: not a playlist")
        UnAnimeLog.d("cdnplay", "resolved $url -> $stream")
        return StreamInfo(
            host = URI(url).host?.lowercase() ?: "cdn",
            videoId = id,
            qualities = listOf(StreamQuality("auto", stream)),
            referer = url
        )
    }

    private fun originOf(url: String): String? = runCatching {
        val uri = URI(url)
        "${uri.scheme}://${uri.authority}"
    }.getOrNull()
}
