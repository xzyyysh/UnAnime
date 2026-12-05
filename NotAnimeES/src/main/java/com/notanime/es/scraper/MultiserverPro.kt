package com.notanime.es.scraper

import com.notanime.es.util.UnAnimeLog
import org.jsoup.Jsoup
import java.util.Base64

object MultiserverPro {

    private val pkRegex = Regex(""""pk"\s*:\s*"([^"]+)""""")

    fun parse(html: String): List<EmbedServer> {
        val doc = Jsoup.parse(html)
        val pk = pkRegex.find(html)?.groupValues?.get(1)
        val langs = doc.select("button.msp-lang").associate { tab ->
            tab.attr("data-lang") to tab.attr("title").trim()
        }
        val servers = mutableListOf<EmbedServer>()
        for (list in doc.select("ul.msp-list")) {
            val lang = langs[list.attr("data-lang")].orEmpty().ifEmpty { "Servidor" }
            for (button in list.select("button.msp-server")) {
                val raw = button.attr("data-url").takeIf { it.isNotEmpty() } ?: continue
                val url = decode(raw, pk)?.takeIf { it.startsWith("http") } ?: continue
                val name = button.selectFirst(".msp-server-name")?.text()?.trim().orEmpty()
                val icon = button.selectFirst(".msp-server-ico img")?.attr("src").orEmpty()
                servers.add(
                    EmbedServer(
                        name = name.ifEmpty { hostOf(url) },
                        lang = lang,
                        url = url,
                        icon = icon
                    )
                )
            }
        }
        UnAnimeLog.d("multiserver", "servers=${servers.size} langs=${servers.map { it.lang }.distinct()}")
        return servers.distinctBy { it.url }
    }

    private fun decode(value: String, pk: String?): String? {
        if (pk.isNullOrEmpty()) return value
        return runCatching {
            val bytes = Base64.getDecoder().decode(value)
            val out = CharArray(bytes.size)
            for (i in bytes.indices) {
                out[i] = (bytes[i].toInt() xor pk[i % pk.length].code).toChar()
            }
            String(out)
        }.getOrNull()
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.removePrefix("www.").orEmpty() }.getOrDefault("")
}
