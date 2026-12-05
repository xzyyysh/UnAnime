package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

object Peeplayer {

    private val idRegex = Regex("MSG_ID\\s*=\\s*(\\d+)")
    private val tokenRegex = Regex("""STOK\s*=\s*"([^"]+)"""")

    suspend fun resolve(url: String): StreamInfo {
        val host = runCatching { URI(url).host }.getOrNull()
            ?: throw IOException("peeplayer: invalid url")
        val page = CronetHttp.get(url, mapOf("referer" to "https://$host/"))
        if (!page.isSuccessful) throw IOException("peeplayer ${page.code}")
        val id = idRegex.find(page.body)?.groupValues?.get(1)
            ?: throw IOException("peeplayer: id not found")
        val token = tokenRegex.find(page.body)?.groupValues?.get(1)
        val media = buildString {
            append("https://$host/m/$id/native.m3u8")
            if (token != null) append("?t=").append(URLEncoder.encode(token, "UTF-8"))
        }
        val check = CronetHttp.get(media, mapOf("referer" to url))
        if (!check.isSuccessful || !check.body.startsWith("#EXTM3U")) {
            throw IOException("peeplayer: stream unavailable")
        }
        UnAnimeLog.d("peeplayer", "ok id=$id")
        return StreamInfo(
            host = "peeplayer",
            videoId = id,
            qualities = listOf(StreamQuality("original", media)),
            referer = url
        )
    }
}
