package com.unanimetv.android.core.links

import android.content.Intent
import android.net.Uri
import com.unanimetv.android.core.navigation.episodeRoute
import com.unanimetv.android.core.navigation.titleRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ShareLinks {

    private val siteHosts = setOf("veranime.ninja", "verhentai.ninja")

    private val urlRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    private val reservedPaths = setOf(
        "inicio", "ver", "anime", "episodio", "episodios", "genero", "generos",
        "pelicula", "peliculas", "temporada", "temporadas", "series", "buscar", "estrenos",
        "contacto", "blog", "peticiones", "perfil", "dmca", "politicas", "online", "hentai"
    )

    private val titlePaths = setOf("anime", "online", "pelicula", "temporada")

    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val route = when (intent.action) {
            Intent.ACTION_VIEW -> routeFor(intent.data)
            Intent.ACTION_SEND -> routeFor(textUrl(intent.getStringExtra(Intent.EXTRA_TEXT)))
            Intent.ACTION_SEND_MULTIPLE ->
                routeFor(intent.getStringArrayListExtra(Intent.EXTRA_TEXT)?.firstOrNull()?.let(::textUrl))
            else -> null
        } ?: return
        _pending.value = route
    }

    fun consume() {
        _pending.value = null
    }

    fun routeFor(url: String?): String? {
        val raw = url?.takeIf { it.isNotBlank() } ?: return null
        val uri = runCatching { Uri.parse(raw.trim().trimEnd('.', ',', ')' , '"', '\'')) }.getOrNull()
            ?: return null
        return routeFor(uri)
    }

    fun routeFor(uri: Uri?): String? {
        if (uri == null) return null
        val host = uri.host?.lowercase() ?: return null
        if (siteHosts.none { host == it || host.endsWith(".$it") }) return null
        val segments = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
        if (segments.isEmpty()) return null
        val clean = uri.buildUpon().clearQuery().fragment(null).build().toString()
        val section = segments[0].lowercase()
        return when {
            segments.size >= 2 && section == "ver" -> episodeRoute(clean)
            segments.size >= 2 && section in titlePaths -> titleRoute(clean)
            section in reservedPaths -> null
            else -> titleRoute(clean)
        }
    }

    private fun textUrl(text: String?): String? =
        urlRegex.find(text.orEmpty())?.value
}
