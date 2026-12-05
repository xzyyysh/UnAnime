package com.notanime.es

import java.net.URI

object NotAnimeConfig {
    const val ORIGIN = "https://veranime.ninja"
    const val ADULT_ORIGIN = "https://ww1.verhentai.ninja"

    val origins = listOf(ORIGIN, ADULT_ORIGIN)

    private val hosts = setOf("veranime.ninja", "verhentai.ninja")
    private val adultHosts = setOf("verhentai.ninja")

    private fun hostOf(url: String): String? =
        runCatching { URI(url).host }.getOrNull()?.lowercase()

    private fun matches(host: String?, set: Set<String>): Boolean =
        host != null && set.any { host == it || host.endsWith(".$it") }

    fun isOriginHost(url: String): Boolean = matches(hostOf(url), hosts)

    fun isAdultHost(url: String): Boolean = matches(hostOf(url), adultHosts)

    fun originOf(url: String): String = if (isAdultHost(url)) ADULT_ORIGIN else ORIGIN
}
