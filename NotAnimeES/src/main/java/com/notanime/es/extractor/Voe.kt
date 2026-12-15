package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.Base64

object Voe {

    private val configRegex = Regex(
        "<script type=\"application/json\">(.*?)</script>",
        RegexOption.DOT_MATCHES_ALL
    )
    private val tokens = listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")

    suspend fun resolve(url: String): StreamInfo {
        UnAnimeLog.d("voe", "resolving $url")
        val host = runCatching { URI(url).host }.getOrNull() ?: "voe"
        val response = CronetHttp.get(url, mapOf("referer" to "https://darkanimes.com/"))
        if (!response.isSuccessful) throw IOException("voe ${response.code}")
        val config = decode(response.body) ?: return WebViewStream.resolve(url)
        val source = config.optString("source")
        if (source.isEmpty()) throw IOException("voe: stream not found")
        return StreamInfo(
            host = host,
            videoId = config.optString("file_code"),
            qualities = if (source.contains(".m3u8")) {
                Hls.masterWithVariants(source, url)
            } else {
                listOf(StreamQuality("original", source))
            },
            referer = "https://$host/"
        ).also { UnAnimeLog.d("voe", "ok ${source.take(80)}") }
    }

    fun decode(html: String): JSONObject? {
        val raw = configRegex.find(html)?.groupValues?.get(1) ?: return null
        val packed = runCatching { JSONObject(raw).getString("0") }.getOrNull() ?: return null
        val rotated = packed.map { ch ->
            when (ch) {
                in 'A'..'Z' -> (((ch - 'A' + 13) % 26) + 'A'.code).toChar()
                in 'a'..'z' -> (((ch - 'a' + 13) % 26) + 'a'.code).toChar()
                else -> ch
            }
        }.joinToString("")
        var stage = rotated
        tokens.forEach { stage = stage.replace(it, "_") }
        stage = stage.replace("_", "")
        val first = decode64(stage) ?: return null
        val shifted = String(ByteArray(first.size) { ((first[it] - 3) and 0xFF).toByte() }, Charsets.ISO_8859_1)
        val reversed = shifted.reversed()
        val second = decode64(reversed) ?: return null
        return runCatching { JSONObject(String(second, Charsets.UTF_8)) }.getOrNull()
    }

    private fun decode64(value: String): ByteArray? = runCatching {
        val normalized = value.replace('-', '+').replace('_', '/')
        val padding = (4 - normalized.length % 4) % 4
        Base64.getDecoder().decode(normalized + "=".repeat(padding))
    }.getOrNull()
}
