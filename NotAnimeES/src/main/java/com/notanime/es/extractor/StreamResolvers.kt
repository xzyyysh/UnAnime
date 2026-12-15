package com.notanime.es.extractor

import com.notanime.es.util.UnAnimeLog
import java.io.IOException
import java.net.URI

object StreamResolvers {

    private val resolvers: Map<String, suspend (String) -> StreamInfo> = mapOf(
        "gupload.site" to { url -> Gupload.resolve(url) },
        "streamtape.com" to { url -> Streamtape.resolve(url) },
        "streamtape.to" to { url -> Streamtape.resolve(url) },
        "uqload.vc" to { url -> Uqload.resolve(url) },
        "mp4upload.com" to { url -> Mp4upload.resolve(url) },
        "www.mp4upload.com" to { url -> Mp4upload.resolve(url) },
        "savefiles.top" to { url -> Savefiles.resolve(url) },
        "savefiles.com" to { url -> Savefiles.resolve(url) },
        "vidara.to" to { url -> Vidara.resolve(url) },
        "hexload.com" to { url -> Hexload.resolve(url) },
        "peeplayer.com" to { url -> Peeplayer.resolve(url) },
        "yourupload.com" to { url -> Youupload.resolve(url) },
        "www.yourupload.com" to { url -> Youupload.resolve(url) },
        "ghbrisk.com" to { url -> Streamwish.resolve(url) },
        "ryderjet.com" to { url -> Streamwish.resolve(url) },
        "streamwish.com" to { url -> Streamwish.resolve(url) },
        "streamwish.to" to { url -> Streamwish.resolve(url) },
        "swhoi.com" to { url -> Streamwish.resolve(url) },
        "mega.nz" to { url -> Mega.resolve(url) },
        "mega.co.nz" to { url -> Mega.resolve(url) },
        "player.zilla-networks.com" to { url -> Zilla.resolve(url) },
        "voe.sx" to { url -> Voe.resolve(url) },
        "byselapuix.com" to { url -> Byse.resolve(url) },
        "bysewihe.com" to { url -> Byse.resolve(url) },
        "byseraguci.com" to { url -> Byse.resolve(url) },
        "lplaygo.com" to { url -> Lulustream.resolve(url) },
        "luplaylu.com" to { url -> Lulustream.resolve(url) },
        "lulustream.com" to { url -> Lulustream.resolve(url) },
        "lulustream.co" to { url -> Lulustream.resolve(url) },
        "allisonargueworker.com" to { url -> Voe.resolve(url) },
        "juliaeachsomeone.com" to { url -> Voe.resolve(url) },
        "loritrainingstate.com" to { url -> Voe.resolve(url) }
    )

    private val resolverPatterns: List<Pair<Regex, suspend (String) -> StreamInfo>> = listOf(
        Regex("uqload", RegexOption.IGNORE_CASE) to { url -> Uqload.resolve(url) },
        Regex("ghbrisk|ryderjet|streamwish|swhoi|swoons|streamhg", RegexOption.IGNORE_CASE) to
            { url -> Streamwish.resolve(url) },
        Regex("filemoo", RegexOption.IGNORE_CASE) to { url -> WebViewStream.resolve(url) },
        Regex("dood", RegexOption.IGNORE_CASE) to { url -> WebViewStream.resolve(url) },
        Regex("voe\\.(sx|re|st)|allisonargueworker|juliaeachsomeone|loritrainingstate", RegexOption.IGNORE_CASE) to
            { url -> Voe.resolve(url) },
        Regex("byse|byseraguci", RegexOption.IGNORE_CASE) to { url -> Byse.resolve(url) },
        Regex("lplaygo|lulustream|luplaylu", RegexOption.IGNORE_CASE) to { url -> Lulustream.resolve(url) },
        Regex("zilla-networks", RegexOption.IGNORE_CASE) to { url -> Zilla.resolve(url) }
    )

    private val webviewHosts = setOf(
        "playmogo.com",
        "anonstream.co",
        "firestream.to",
        "frstream.life",
        "filelions.top",
        "streamwish.top"
    )

    private val webviewPatterns = listOf(
        Regex("filelion|vidhide|earnvids", RegexOption.IGNORE_CASE),
        Regex("streamwish|swhoi|swoons", RegexOption.IGNORE_CASE)
    )

    private val skippedHosts: Map<String, String> = mapOf(
        "mxdrop.sx" to "captcha-gate",
        "mixdrop.top" to "captcha-gate",
        "vixeo.io" to "host-down-522",
        "playmate.to" to "host-down-525"
    )

    private val skippedHostPatterns: List<Pair<Regex, String>> = listOf(
        Regex("mxdrop", RegexOption.IGNORE_CASE) to "captcha-gate",
        Regex("hqq\\.(ac|tv|to|watch)", RegexOption.IGNORE_CASE) to "Host con anti-bot y popunder"
    )

    fun hostOf(url: String): String? = try {
        URI(url).host?.lowercase()
    } catch (_: Exception) {
        null
    }

    fun resolverFor(url: String): (suspend (String) -> StreamInfo)? {
        val host = hostOf(url) ?: return null
        if (CdnPlay.matches(url)) return { target -> CdnPlay.resolve(target) }
        resolvers[host]?.let { return it }
        resolverPatterns.firstOrNull { it.first.containsMatchIn(host) }?.let { return it.second }
        if (host in webviewHosts) return { target -> WebViewStream.resolve(target) }
        if (webviewPatterns.any { it.containsMatchIn(host) }) return { target -> WebViewStream.resolve(target) }
        return null
    }

    suspend fun resolveStream(url: String): StreamInfo {
        resolverFor(url)?.let { return it(url) }
        skipReasonFor(url)?.let { throw IOException(it) }
        runCatching { return Streamwish.resolve(url) }
            .onSuccess { return it }
            .onFailure { UnAnimeLog.d("streams", "packer miss ${hostOf(url)}: ${it.message}") }
        return WebViewStream.resolve(url)
    }

    fun canTryNative(url: String): Boolean = resolverFor(url) != null

    fun skipReasonFor(url: String): String? {
        val host = hostOf(url) ?: return null
        skippedHosts[host]?.let { return it }
        return skippedHostPatterns.firstOrNull { it.first.containsMatchIn(host) }?.second
    }
}
