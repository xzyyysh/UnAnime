package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import java.io.IOException

object Youupload {

    private val videoMetaRegex = Regex(
        """(?:og:video|file)\W{0,20}content="([^"]+\.mp4[^"]*)"""",
        RegexOption.IGNORE_CASE
    )
    private val plainMp4Regex = Regex("""https?://[^"'\s<>]+?\.mp4[^"'\s<>]*""", RegexOption.IGNORE_CASE)

    suspend fun resolve(url: String): StreamInfo {
        UnAnimeLog.d("yourupload", "resolving $url")
        val page = CronetHttp.get(url, mapOf("referer" to "https://darkanimes.com/"))
        if (!page.isSuccessful) throw IOException("yourupload ${page.code}")
        val video = videoMetaRegex.find(page.body)?.groupValues?.get(1)
            ?: plainMp4Regex.find(page.body)?.value
            ?: throw IOException("yourupload: stream not found")
        return StreamInfo(
            host = "yourupload",
            videoId = null,
            qualities = listOf(StreamQuality("auto", video)),
            referer = url
        )
    }
}
