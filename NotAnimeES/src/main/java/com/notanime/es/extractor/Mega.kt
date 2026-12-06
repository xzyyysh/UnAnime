package com.notanime.es.extractor

import com.notanime.es.net.CronetHttp
import com.notanime.es.util.UnAnimeLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64

data class MegaStream(
    val downloadUrl: String,
    val size: Long,
    val key: ByteArray,
    val nonce: ByteArray,
    val name: String?
)

object Mega {

    private val modernRegex = Regex("""mega\.(?:nz|co\.nz)/(?:embed/|file/)?([A-Za-z0-9_-]{8})[#!]([A-Za-z0-9_-]{43,})""")
    private val legacyRegex = Regex("""mega\.(?:nz|co\.nz)/#!([A-Za-z0-9_-]{8})!([A-Za-z0-9_-]{43,})""")
    private val attrPrefix = "MEGA"

    fun parse(url: String): Pair<String, String>? {
        (legacyRegex.find(url) ?: modernRegex.find(url))?.let { match ->
            return match.groupValues[1] to match.groupValues[2]
        }
        return null
    }

    fun handles(url: String): Boolean = url.contains("mega.nz/") || url.contains("mega.co.nz/")

    fun syntheticUrl(fileId: String): String = "https://mega.local/$fileId"

    suspend fun resolve(url: String): StreamInfo {
        val (fileId, keyB64) = parse(url) ?: throw IOException("mega: link inválido")
        val key = decodeKey(keyB64) ?: throw IOException("mega: clave inválida")
        val derived = derive(key)
        val info = query(fileId) ?: throw IOException("mega: sin respuesta")
        val download = info.optString("g")
        if (download.isEmpty()) throw IOException("mega: no disponible")
        val stream = MegaStream(
            downloadUrl = download,
            size = info.optLong("s"),
            key = derived.first,
            nonce = derived.second,
            name = attrName(info.optString("at"), derived.first)
        )
        UnAnimeLog.d("mega", "resolved $fileId size=${stream.size} name=${stream.name}")
        return StreamInfo(
            host = "mega",
            videoId = fileId,
            qualities = listOf(StreamQuality("auto", syntheticUrl(fileId))),
            referer = null,
            mega = stream
        )
    }

    private suspend fun query(fileId: String): JSONObject? {
        val body = JSONArray().put(
            JSONObject()
                .put("a", "g")
                .put("g", 1)
                .put("ssl", 2)
                .put("p", fileId)
        ).toString()
        val response = CronetHttp.post(
            url = "https://g.api.mega.co.nz/cs?id=${System.currentTimeMillis()}",
            body = body,
            contentType = "application/json",
            headers = mapOf("referer" to "https://mega.nz/")
        )
        if (!response.isSuccessful) throw IOException("mega api ${response.code}")
        val payload = JSONArray(response.body)
        if (payload.length() == 0) return null
        return payload.optJSONObject(0)
    }

    private fun derive(key: ByteArray): Triple<ByteArray, ByteArray, ByteArray> {
        val words = IntArray(8) { index ->
            ((key[index * 4].toInt() and 0xFF) shl 24) or
                ((key[index * 4 + 1].toInt() and 0xFF) shl 16) or
                ((key[index * 4 + 2].toInt() and 0xFF) shl 8) or
                (key[index * 4 + 3].toInt() and 0xFF)
        }
        val aesWords = intArrayOf(
            words[0] xor words[4],
            words[1] xor words[5],
            words[2] xor words[6],
            words[3] xor words[7]
        )
        val aesKey = ByteArray(16) { index ->
            (aesWords[index / 4] ushr (24 - 8 * (index % 4))).toByte()
        }
        val nonce = ByteArray(8) { index ->
            (words[4 + index / 4] ushr (24 - 8 * (index % 4))).toByte()
        }
        val metaMac = ByteArray(8) { index ->
            (words[6 + index / 4] ushr (24 - 8 * (index % 4))).toByte()
        }
        return Triple(aesKey, nonce, metaMac)
    }

    private fun decodeKey(value: String): ByteArray? = runCatching {
        val normalized = value.replace('-', '+').replace('_', '/')
        val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
        Base64.getDecoder().decode(padded)
    }.getOrNull()?.takeIf { it.size >= 32 }

    private fun attrName(at: String, aesKey: ByteArray): String? = runCatching {
        if (at.isEmpty()) return null
        val raw = decodeKey(at) ?: return null
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(aesKey, "AES"),
            javax.crypto.spec.IvParameterSpec(ByteArray(16))
        )
        val plain = String(cipher.doFinal(raw), Charsets.UTF_8)
        val json = plain.substringAfter(attrPrefix, plain).trim()
        JSONObject(json).optString("n").takeIf { it.isNotEmpty() }
    }.getOrNull()
}
