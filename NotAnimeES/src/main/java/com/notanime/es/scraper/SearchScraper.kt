package com.notanime.es.scraper

import com.notanime.es.NotAnimeConfig
import com.notanime.es.net.Fetcher
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import com.notanime.es.util.UnAnimeLog
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class SearchResult(
    val title: String,
    val url: String,
    val image: String,
    val rating: String?
)

object SearchScraper {

    private const val NONCE_TTL_MS = 30 * 60 * 1000L

    private val nonceCache = ConcurrentHashMap<String, Pair<String, Long>>()

    private suspend fun nonceFor(fetcher: Fetcher, origin: String): String {
        nonceCache[origin]?.let { (value, at) ->
            if (System.currentTimeMillis() - at < NONCE_TTL_MS) return value
        }
        val html = fetcher.html("$origin/")
        val nonce = HomeScraper.extractNonce(html) ?: throw IllegalStateException("nonce not found")
        UnAnimeLog.d("search", "nonce refreshed for $origin")
        nonceCache[origin] = nonce to System.currentTimeMillis()
        return nonce
    }

    private suspend fun query(fetcher: Fetcher, origin: String, keyword: String, nonce: String): JSONObject {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        return fetcher.json(
            "$origin/wp-json/dooplay/search?keyword=$encoded&nonce=$nonce"
        )
    }

    suspend fun search(fetcher: Fetcher, keyword: String): List<SearchResult> {
        val q = keyword.trim()
        if (q.length < 3) return emptyList()
        return coroutineScope {
            NotAnimeConfig.origins
                .map { origin ->
                    async {
                        runCatching { searchSite(fetcher, origin, q) }
                            .onFailure { UnAnimeLog.w("search", "$origin failed: ${it.message}") }
                            .getOrDefault(emptyList())
                    }
                }
                .awaitAll()
                .flatten()
                .distinctBy { it.url }
        }
    }

    private suspend fun searchSite(fetcher: Fetcher, origin: String, q: String): List<SearchResult> {
        var data = query(fetcher, origin, q, nonceFor(fetcher, origin))
        if (data.optString("error") == "no_verify_nonce") {
            nonceCache.remove(origin)
            UnAnimeLog.d("search", "nonce rejected by $origin, refreshing")
            data = query(fetcher, origin, q, nonceFor(fetcher, origin))
        }
        val error = data.optString("error")
        if (error.isNotEmpty()) {
            if (error == "no_posts") {
                UnAnimeLog.d("search", "\"$q\" -> 0 results on $origin")
            } else {
                UnAnimeLog.w("search", "site error for \"$q\" on $origin: $error")
            }
            return emptyList()
        }
        val results = mutableListOf<SearchResult>()
        val keys = data.keys()
        while (keys.hasNext()) {
            val entry = data.optJSONObject(keys.next()) ?: continue
            val url = entry.optString("url")
            if (url.isEmpty()) continue
            val imdb = entry.optJSONObject("extra")?.opt("imdb") as? String
            results.add(
                SearchResult(
                    title = entry.optString("title"),
                    url = url,
                    image = entry.optString("img"),
                    rating = imdb
                )
            )
        }
        UnAnimeLog.d("search", "\"$q\" -> ${results.size} results on $origin")
        return results
    }
}
