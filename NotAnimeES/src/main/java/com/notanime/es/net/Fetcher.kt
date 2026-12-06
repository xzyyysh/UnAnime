package com.notanime.es.net

import com.notanime.es.NotAnimeConfig
import com.notanime.es.util.UnAnimeLog
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

interface Fetcher {
    suspend fun html(url: String): String
    suspend fun json(url: String): JSONObject
    suspend fun postForm(url: String, fields: Map<String, String>, referer: String? = null): String
}

class DirectFetcher(
    private val userAgent: String? = null,
    private val cookieProvider: (() -> String?)? = null
) : Fetcher {

    override suspend fun html(url: String): String =
        fetch(url, accept = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8", dest = "document", site = "none")

    override suspend fun json(url: String): JSONObject =
        JSONObject(fetch(url, accept = "application/json", dest = "empty", site = "same-origin"))

    override suspend fun postForm(url: String, fields: Map<String, String>, referer: String?): String =
        fetch(
            url,
            accept = "*/*",
            dest = "empty",
            site = "same-origin",
            body = encode(fields),
            referer = referer
        )

    private fun encode(fields: Map<String, String>): String =
        fields.entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        }

    private suspend fun fetch(
        url: String,
        accept: String,
        dest: String,
        site: String,
        body: String? = null,
        referer: String? = null
    ): String {
        val ua = userAgent ?: CronetHttp.USER_AGENT
        val chromeVersion = CHROME_VERSION.find(ua)?.groupValues?.get(1) ?: "157"
        val headers = buildMap {
            put("accept", accept)
            put("accept-language", "es-ES,es;q=0.9,en;q=0.8")
            put("sec-ch-ua", "\"Chromium\";v=\"$chromeVersion\", \"Google Chrome\";v=\"$chromeVersion\", \"Not?A_Brand\";v=\"99\"")
            put("sec-ch-ua-mobile", "?1")
            put("sec-ch-ua-platform", "\"Android\"")
            put("sec-fetch-dest", dest)
            put("sec-fetch-mode", if (dest == "document") "navigate" else "cors")
            put("sec-fetch-site", site)
            if (body != null) put("x-requested-with", "XMLHttpRequest")
            if (referer != null) put("referer", referer)
            if (cookieProvider != null && NotAnimeConfig.isOriginHost(url)) {
                cookieProvider.invoke()?.let { put("cookie", it) }
            }
        }
        var response = execute(url, body, headers)
        if (response.code >= 500 && body == null) {
            UnAnimeLog.w("net", "server error ${response.code}, retrying $url")
            delay(RETRY_DELAY_MS)
            response = execute(url, body, headers)
        }
        if (!response.isSuccessful) {
            UnAnimeLog.e("net", "fetch failed ${response.code} $url [${challengeMarker(response.body)}] ${response.body.take(250).replace(Regex("\\s+"), " ")}")
            throw IOException(
                if (response.code >= 500) "El sitio está caído (${response.code})" else "direct ${response.code} $url"
            )
        }
        return response.body
    }

    private suspend fun execute(url: String, body: String?, headers: Map<String, String>) =
        if (body != null) {
            CronetHttp.post(url, body, FORM_CONTENT_TYPE, headers, userAgent)
        } else {
            CronetHttp.get(url, headers, userAgent)
    }

    private fun challengeMarker(body: String): String = when {
        body.contains("cdn-cgi/challenge-platform", ignoreCase = true) -> "challenge-js"
        body.contains("cf-challenge", ignoreCase = true) -> "challenge-managed"
        body.contains("Attention Required", ignoreCase = true) -> "access-denied"
        body.contains("error code: 1020", ignoreCase = true) -> "ip-blocked-1020"
        body.contains("Just a moment", ignoreCase = true) -> "challenge"
        else -> "unknown"
    }

    private companion object {
        const val RETRY_DELAY_MS = 700L
        const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded; charset=UTF-8"
        val CHROME_VERSION = Regex("""Chrome/(\d+)""")
    }
}
