package com.notanime.es.scraper

import com.notanime.es.util.DebugCapture
import com.notanime.es.util.UnAnimeLog
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.util.Base64

object MultiserverPro {

    private val pkRegex = Regex(""""pk"\s*:\s*"([^"]+)"""")

    fun parse(html: String): List<EmbedServer> {
        val doc = Jsoup.parse(html)
        val config = configOf(doc)
        val keys = listOfNotNull(
            config?.optString("pk")?.takeIf { it.isNotEmpty() },
            pkRegex.find(html)?.groupValues?.get(1)
        ).distinct()
        val fromHtml = parseButtons(doc, keys)
        val fromConfig = parseConfig(config, keys)
        val servers = (fromHtml + fromConfig).distinctBy { it.url }
        UnAnimeLog.d(
            "multiserver",
            "html=${fromHtml.size} config=${fromConfig.size} total=${servers.size} " +
                "bytes=${html.length} keys=${keys.size} lists=${doc.select("ul.msp-list").size} " +
                "buttons=${doc.select("button.msp-server").size}"
        )
        if (servers.isEmpty()) {
            UnAnimeLog.w("multiserver", "no servers parsed, head=${html.take(160).replace(Regex("\\s+"), " ")}")
            DebugCapture.capture("embed_empty.html", html)
        }
        return servers
    }

    fun bannerOf(html: String): String? {
        val direct = Regex(""""bg"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)
        if (direct != null) return direct
        return configOf(Jsoup.parse(html))?.optString("bg")?.takeIf { it.startsWith("http") }
    }

    private fun configOf(doc: Document): JSONObject? {
        val raw = doc.selectFirst("script#msp-data")?.data()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    private fun parseButtons(doc: Document, keys: List<String>): List<EmbedServer> {
        val langs = doc.select("button.msp-lang").associate { tab ->
            tab.attr("data-lang") to tab.attr("title").trim()
        }
        val servers = mutableListOf<EmbedServer>()
        for (list in doc.select("ul.msp-list")) {
            val lang = langs[list.attr("data-lang")].orEmpty().ifEmpty { "Servidor" }
            for (button in list.select("button.msp-server")) {
                val url = resolve(button.attr("data-url"), keys) ?: continue
                val name = button.selectFirst(".msp-server-name")?.text()?.trim().orEmpty()
                val icon = button.selectFirst(".msp-server-ico img")?.attr("src").orEmpty()
                servers.add(EmbedServer(name.ifEmpty { hostOf(url) }, lang, url, icon))
            }
        }
        return servers
    }

    private fun parseConfig(config: JSONObject?, keys: List<String>): List<EmbedServer> {
        val langs = config?.optJSONArray("langs") ?: return emptyList()
        val servers = mutableListOf<EmbedServer>()
        for (i in 0 until langs.length()) {
            val lang = langs.optJSONObject(i) ?: continue
            val langName = lang.optString("name").ifEmpty { "Servidor" }
            val items = lang.optJSONArray("items") ?: continue
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                val url = resolve(item.optString("url"), keys) ?: continue
                val name = item.optString("name").ifEmpty { hostOf(url) }
                servers.add(
                    EmbedServer(name, langName, url, item.optString("image"), item.optString("color"))
                )
            }
        }
        return servers
    }

    private fun resolve(value: String, keys: List<String>): String? {
        if (value.isEmpty()) return null
        if (value.startsWith("http")) return value
        for (key in keys) {
            val decoded = decode(value, key) ?: continue
            if (decoded.startsWith("http")) return decoded
        }
        return null
    }

    private fun decode(value: String, key: String): String? = runCatching {
        val bytes = Base64.getDecoder().decode(value)
        val out = CharArray(bytes.size)
        for (i in bytes.indices) {
            out[i] = (bytes[i].toInt() xor key[i % key.length].code).toChar()
        }
        String(out)
    }.getOrNull()

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.removePrefix("www.").orEmpty() }.getOrDefault("")
}
