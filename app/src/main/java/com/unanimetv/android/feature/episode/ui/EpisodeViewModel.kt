package com.unanimetv.android.feature.episode.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.notanime.es.NotAnimeConfig
import com.notanime.es.scraper.EmbedServer
import com.notanime.es.scraper.SeasonEpisodes
import com.notanime.es.scraper.SourceServer
import com.notanime.es.scraper.TitleScraper
import com.notanime.es.extractor.WebViewRequiredException
import com.unanimetv.android.core.playback.ui.LanguageGroup
import com.unanimetv.android.core.network.ApiClient
import com.unanimetv.android.core.history.HistoryEntry
import com.unanimetv.android.core.history.HistoryStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class EpisodeViewModel(
    initialUrl: String
) : ViewModel() {

    private var currentUrl: String = initialUrl

    private val _uiState = MutableStateFlow(EpisodeUiState(url = initialUrl))
    val uiState: StateFlow<EpisodeUiState> = _uiState.asStateFlow()

    private var resolveJob: Job? = null
    private var webviewServer: SourceServer? = null

    init {
        load()
    }

    fun selectLanguage(lang: String) {
        _uiState.update { it.copy(selectedLanguage = lang, selectedServer = null) }
    }

    fun selectServer(server: SourceServer) {
        if (server.stream != null || server.error != null || (server.skipReason != null && !server.resolvable)) {
            _uiState.update { it.copy(selectedServer = server, resolvingUrl = null) }
            return
        }
        _uiState.update { it.copy(selectedServer = server, resolvingUrl = server.url) }
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            try {
                val resolved = ApiClient.resolveServer(
                    EmbedServer(name = server.name, lang = server.lang, url = server.url)
                )
                _uiState.update { state ->
                    state.copy(
                        languages = state.languages.mapServers(server.url) { resolved },
                        selectedServer = resolved,
                        resolvingUrl = null
                    )
                }
            } catch (e: WebViewRequiredException) {
                webviewServer = server
                _uiState.update { it.copy(webviewUrl = server.url, resolvingUrl = null) }
            } catch (e: Exception) {
                val failed = server.copy(error = e.message ?: "Error al resolver")
                _uiState.update { state ->
                    state.copy(
                        languages = state.languages.mapServers(server.url) { failed },
                        selectedServer = failed,
                        resolvingUrl = null
                    )
                }
            }
        }
    }

    fun onWebviewStream(url: String, mediaUrl: String, referer: String?) {
        val server = webviewServer ?: return
        _uiState.update { it.copy(webviewUrl = null, resolvingUrl = url) }
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            try {
                val info = ApiClient.resolveWebviewStream(url, mediaUrl, referer)
                val resolved = server.copy(stream = info, error = null, skipReason = null, resolvable = true)
                _uiState.update { state ->
                    state.copy(
                        languages = state.languages.mapServers(url) { resolved },
                        selectedServer = resolved,
                        resolvingUrl = null
                    )
                }
            } catch (e: Exception) {
                val failed = server.copy(error = e.message ?: "Error al resolver")
                _uiState.update { state ->
                    state.copy(
                        languages = state.languages.mapServers(url) { failed },
                        selectedServer = failed,
                        resolvingUrl = null
                    )
                }
            }
        }
    }

    fun dismissWebview() {
        webviewServer = null
        _uiState.update { it.copy(webviewUrl = null) }
    }

    fun onWebviewTimeout() {
        onWebviewError("El stream no respondió")
    }

    fun onWebviewError(message: String) {
        val server = webviewServer
        webviewServer = null
        if (server == null) {
            _uiState.update { it.copy(webviewUrl = null) }
            return
        }
        val failed = server.copy(error = message)
        _uiState.update { state ->
            state.copy(
                webviewUrl = null,
                languages = state.languages.mapServers(server.url) { failed },
                selectedServer = failed
            )
        }
    }

    fun openEpisode(url: String) {
        if (url == currentUrl) return
        resolveJob?.cancel()
        currentUrl = url
        _uiState.value = EpisodeUiState(url = url)
        load()
    }

    fun reload() {
        resolveJob?.cancel()
        _uiState.value = EpisodeUiState(url = currentUrl)
        load()
    }

    private fun load() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val episode = ApiClient.episode(currentUrl)
                val groups = ApiClient.episodeServerGroups(currentUrl)
                val entry = episode.seasonEpisodes
                    .flatMap { it.episodes }
                    .firstOrNull { it.url == currentUrl }
                val entryTitle = entry?.title?.takeIf { it.isNotEmpty() }
                HistoryStore.record(
                    HistoryEntry(
                        url = currentUrl,
                        type = "episode",
                        title = entryTitle ?: episode.title.orEmpty(),
                        image = episode.image ?: entry?.image.orEmpty(),
                        animeTitle = episode.title?.substringBefore(" - ")?.takeIf { it.isNotBlank() },
                        animeUrl = episode.nav.titleUrl,
                        label = entry?.let { "${it.season} - ${it.episode}" },
                        watchedAt = System.currentTimeMillis()
                    )
                )
                _uiState.value = EpisodeUiState(
                    isLoading = false,
                    url = currentUrl,
                    title = entryTitle ?: episode.title,
                    animeTitle = episode.animeTitle
                        ?: episode.title?.substringBefore(" - ")?.takeIf { it.isNotBlank() },
                    titleUrl = episode.nav.titleUrl?.absoluteUrl(),
                    image = episode.image ?: entry?.image?.takeIf { it.isNotEmpty() },
                    playerBanner = episode.playerBanner,
                    posterUrl = posterCache[episode.nav.titleUrl.orEmpty()],
                    seasonNumber = episode.season,
                    episodeNumber = episode.episode,
                    prevUrl = episode.nav.prev?.absoluteUrl(),
                    nextUrl = episode.nav.next?.absoluteUrl(),
                    languages = groups.map { LanguageGroup(it.lang, it.servers) },
                    selectedLanguage = groups.firstOrNull()?.lang,
                    seasons = episode.seasonEpisodes,
                    gallery = episode.gallery
                )
                loadPoster(episode.nav.titleUrl?.absoluteUrl(), episode.image ?: entry?.image)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = e.message ?: "Error inesperado")
                }
            }
        }
    }

    private fun loadPoster(titleUrl: String?, thumbnail: String?) {
        if (titleUrl == null) return
        posterCache[titleUrl]?.let { cached ->
            _uiState.update { it.copy(posterUrl = cached) }
            return
        }
        viewModelScope.launch {
            val stored = HistoryStore.episode(titleUrl)
                ?.takeIf { it.type == "title" && it.image.isNotEmpty() }?.image
                ?: runCatching { ApiClient.title(titleUrl).poster.takeIf { it.isNotEmpty() } }
                    .getOrNull()
            val resolved = stored?.let { poster ->
                val tmdb = TitleScraper.tmdbImageUrl(poster)
                if (tmdb != poster && tmdbReachable(tmdb)) tmdb else thumbnail
            }
            if (resolved != null) {
                posterCache[titleUrl] = resolved
                _uiState.update { it.copy(posterUrl = resolved) }
            }
        }
    }

    private suspend fun tmdbReachable(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "HEAD"
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            val ok = connection.responseCode in 200..299
            connection.disconnect()
            ok
        }.getOrDefault(false)
    }

    companion object {
        private val posterCache = mutableMapOf<String, String>()
    }

    private fun String.absoluteUrl(): String =
        if (startsWith("http")) this else "${NotAnimeConfig.ORIGIN}$this"

    private fun List<LanguageGroup>.mapServers(
        url: String,
        transform: (SourceServer) -> SourceServer
    ): List<LanguageGroup> = map { group ->
        group.copy(servers = group.servers.map { if (it.url == url) transform(it) else it })
    }
}
