package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import java.io.IOException
import java.net.URI

object Zilla {

    private val idRegex = Regex("/m3u8/([a-z0-9]+)")

    suspend fun resolve(url: String): StreamInfo {
        val host = runCatching { URI(url).host }.getOrNull()
            ?: throw IOException("zilla: invalid url")
        val id = idRegex.find(url)?.groupValues?.get(1)
            ?: throw IOException("zilla: no id")
        UnAnimeLog.d("zilla", "resolving $id")
        val master = if (url.contains("/m3u8/")) url else "$url/m3u8/$id"
        val response = CronetHttp.get(master, mapOf("referer" to "https://darkanimes.com/"))
        if (!response.isSuccessful) throw IOException("zilla ${response.code}")
        if (!response.body.contains("#EXTM3U")) throw IOException("zilla: not a playlist")
        return StreamInfo(
            host = host,
            videoId = id,
            qualities = Hls.masterWithVariants(master, "https://$host/"),
            referer = "https://$host/"
        ).also { UnAnimeLog.d("zilla", "ok $id") }
    }
}
