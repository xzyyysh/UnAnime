package com.unanimetv.android.core.links

import android.content.Intent
import android.net.Uri
import com.unanimetv.android.core.navigation.episodeRoute
import com.unanimetv.android.core.navigation.titleRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ShareLinks {

    private const val SITE_HOST = "animeonline.ninja"

    private val urlRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    private val reservedPaths = setOf(
        "inicio", "online", "episodio", "episodios", "genero", "generos",
        "peliculas", "series", "anime", "buscar", "estrenos", "contacto",
        "dmca", "politicas", "perfil"
    )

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
        if (host != SITE_HOST && !host.endsWith(".$SITE_HOST")) return null
        val segments = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
        if (segments.isEmpty()) return null
        val clean = uri.buildUpon().clearQuery().fragment(null).build().toString()
        return when {
            segments[0].equals("episodio", true) && segments.size >= 2 -> episodeRoute(clean)
            segments[0].equals("online", true) && segments.size >= 2 -> titleRoute(clean)
            segments[0].lowercase() in reservedPaths -> null
            else -> titleRoute(clean)
        }
    }

    private fun textUrl(text: String?): String? =
        urlRegex.find(text.orEmpty())?.value
}
