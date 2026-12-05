package com.notanime.es

import java.net.URI

object NotAnimeConfig {
    const val ORIGIN = "https://veranime.ninja"
    private const val HOST = "veranime.ninja"

    fun isOriginHost(url: String): Boolean =
        runCatching { URI(url).host }.getOrNull()?.equals(HOST, ignoreCase = true) == true
}
