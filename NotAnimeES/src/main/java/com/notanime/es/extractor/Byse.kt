package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object Byse {

    private val codeRegex = Regex("/(?:e|d|v)/([a-z0-9]+)")

    suspend fun resolve(url: String): StreamInfo {
        val host = runCatching { URI(url).host }.getOrNull()
            ?: throw IOException("byse: invalid url")
        val code = codeRegex.find(url)?.groupValues?.get(1)
            ?: throw IOException("byse: no code")
        UnAnimeLog.d("byse", "resolving $code")
        val response = CronetHttp.get(
            "https://$host/api/videos/$code",
            mapOf("referer" to "https://$host/e/$code", "accept" to "application/json")
        )
        if (!response.isSuccessful) throw IOException("byse ${response.code}")
        val payload = JSONObject(response.body)
        val playback = payload.optJSONObject("playback")
            ?: throw IOException("byse: no playback")
        val data = decrypt(playback)
        val sources = data.optJSONArray("sources") ?: JSONArray()
        val qualities = mutableListOf<StreamQuality>()
        for (i in 0 until sources.length()) {
            val item = sources.optJSONObject(i) ?: continue
            val link = item.optString("url")
            if (link.isEmpty()) continue
            val label = item.optString("label").ifEmpty { item.optString("quality", "auto") }
            qualities.add(StreamQuality(label, link))
        }
        if (qualities.isEmpty()) throw IOException("byse: stream not found")
        return StreamInfo(
            host = host,
            videoId = code,
            qualities = qualities,
            referer = "https://$host/"
        ).also {
            UnAnimeLog.d("byse", "ok $host $code qualities=${qualities.size}")
        }
    }

    private fun decrypt(playback: JSONObject): JSONObject {
        val version = playback.optString("version").toIntOrNull() ?: 0
        val parts = playback.optJSONArray("key_parts")
            ?: throw IOException("byse: no key_parts")
        val order = order(version, parts.length())
        val key = order.map { decode(parts.getString(it)) }
            .fold(ByteArray(0)) { acc, bytes -> acc + bytes }
        val iv = decode(playback.optString("iv"))
        val body = decode(playback.optString("payload"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(body)
        return JSONObject(String(plain, Charsets.UTF_8))
    }

    private fun order(version: Int, size: Int): List<Int> {
        if (version in 1..20) {
            val first = version - 1
            val second = 31 - version - 1
            if (second in 0 until size && first in 0 until size) return listOf(first, second)
        }
        return (0 until size).toList()
    }

    private fun decode(value: String): ByteArray {
        val normalized = value.replace('-', '+').replace('_', '/')
        val padding = (4 - normalized.length % 4) % 4
        return Base64.getDecoder().decode(normalized + "=".repeat(padding))
    }
}
