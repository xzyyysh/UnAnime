package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import java.io.IOException
import java.net.URI

object Lulustream {

    private val fileRegex = Regex("""file\s*:\s*["']([^"']+)["']""")
    private val m3u8Regex = Regex("""https?://[^"'\s]+?\.m3u8[^"'\s]*""", RegexOption.IGNORE_CASE)
    private val idRegex = Regex("/[ed]/([a-z0-9]+)")

    suspend fun resolve(url: String): StreamInfo {
        UnAnimeLog.d("lulustream", "resolving $url")
        val host = runCatching { URI(url).host }.getOrNull() ?: "lulustream"
        val response = CronetHttp.get(url, mapOf("referer" to "https://darkanimes.com/"))
        if (!response.isSuccessful) throw IOException("lulustream ${response.code}")
        val js = Packer.unpack(response.body) ?: response.body
        val file = fileRegex.find(js)?.groupValues?.get(1)
            ?: m3u8Regex.find(js)?.value
            ?: throw IOException("lulustream: stream not found")
        val media = file.replace("\\/", "/")
        return StreamInfo(
            host = host,
            videoId = idRegex.find(url)?.groupValues?.get(1),
            qualities = if (media.contains(".m3u8")) {
                Hls.masterWithVariants(media, url)
            } else {
                listOf(StreamQuality("original", media))
            },
            referer = url
        ).also { UnAnimeLog.d("lulustream", "ok ${media.take(80)}") }
    }
}
