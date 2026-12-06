package com.unanimetv.dc

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class DiscordSessionException(message: String) : IllegalStateException(message)

object DiscordPresence {

    const val CLIENT_ID = 1573903571152539668L
    const val APP_NAME = "UnAnime"
    const val BROWSING_DETAILS = "Navegando en la App."
    const val BROWSING_IMAGE = "1578935845178843249"
    const val KEY_TITLE = "dc_title"
    const val KEY_STATE = "dc_state"
    const val KEY_POSTER = "dc_poster"
    const val KEY_URL = "dc_url"
    const val KEY_URL_LABEL = "dc_url_label"
    const val BUTTON_LABEL = "Get UnAnime"
    const val WATCH_BUTTON_LABEL = "Ver Episodio"
    const val MOVIE_BUTTON_LABEL = "Ver Película"
    const val SOURCE_URL = "https://github.com/xzyyysh/UnAnime/releases/latest"

    private const val PREFS_NAME = "unanime_discord"
    private const val SESSION_ATTEMPTS = 30
    private const val SESSION_POLL_MS = 100L
    private const val KEY_ENABLED = "rpc_enabled"
    private const val KEY_SHOW_SOURCE_BUTTON = "rpc_button_source"
    private const val KEY_SHOW_EPISODE_BUTTON = "rpc_button_episode"

    private enum class Mode { NONE, BROWSING, WATCHING }

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var initialized = false
    @Volatile private var mode = Mode.NONE
    @Volatile private var browsingStartMs = 0L
    @Volatile private var screenLabel: String? = null
    @Volatile private var activityResumed = false
    @Volatile private var lastWatchingName: String? = null
    @Volatile private var lastWatchingDetails: String? = null
    @Volatile private var lastWatchingState: String? = null
    @Volatile private var lastWatchingImage: String? = null
    @Volatile private var lastWatchingText: String? = null
    @Volatile private var lastWatchingStart = 0L
    @Volatile private var lastWatchingEnd = 0L
    @Volatile private var lastWatchingUrl: String? = null
    @Volatile private var lastWatchingLabel: String = WATCH_BUTTON_LABEL

    val isEnabled: Boolean
        get() = prefs?.getBoolean(KEY_ENABLED, false) ?: false

    val connected: Boolean
        get() = initialized

    val sourceButtonEnabled: Boolean
        get() = prefs?.getBoolean(KEY_SHOW_SOURCE_BUTTON, true) ?: true

    val episodeButtonEnabled: Boolean
        get() = prefs?.getBoolean(KEY_SHOW_EPISODE_BUTTON, true) ?: true

    fun setSourceButton(context: Context, enabled: Boolean) {
        ensurePrefs(context)
        prefs?.edit()?.putBoolean(KEY_SHOW_SOURCE_BUTTON, enabled)?.apply()
        DcLog.d("source button enabled=$enabled")
        refresh()
    }

    fun setEpisodeButton(context: Context, enabled: Boolean) {
        ensurePrefs(context)
        prefs?.edit()?.putBoolean(KEY_SHOW_EPISODE_BUTTON, enabled)?.apply()
        DcLog.d("episode button enabled=$enabled")
        refresh()
    }

    private fun refresh() {
        when (mode) {
            Mode.BROWSING -> sendBrowsing()
            Mode.WATCHING -> watching(
                name = lastWatchingName,
                details = lastWatchingDetails,
                state = lastWatchingState,
                largeImage = lastWatchingImage,
                largeText = lastWatchingText,
                startMs = lastWatchingStart,
                endMs = lastWatchingEnd,
                episodeUrl = lastWatchingUrl,
                linkLabel = lastWatchingLabel
            )
            Mode.NONE -> Unit
        }
    }

    fun init(context: Context) {
        ensurePrefs(context)
        if (!isEnabled || initialized) return
        if (!DiscordBridge.available) return
        initialized = DiscordBridge.nativeInit(CLIENT_ID)
        DcLog.d("init clientId=$CLIENT_ID started=$initialized")
    }

    suspend fun enable(context: Context) {
        ensurePrefs(context)
        if (!DiscordBridge.available) {
            throw DiscordSessionException("Discord no está disponible en este dispositivo")
        }
        if (!isDiscordInstalled(context)) {
            throw DiscordSessionException("Instala la app de Discord e inicia sesión para usar Rich Presence")
        }
        val started = withContext(Dispatchers.IO) { DiscordBridge.nativeInit(CLIENT_ID) }
        DcLog.d("enable started=$started")
        if (!started) throw DiscordSessionException("No se pudo conectar con Discord")
        initialized = true
        val ready = withContext(Dispatchers.IO) {
            repeat(SESSION_ATTEMPTS) {
                if (DiscordBridge.nativeIsAuthenticated()) return@withContext true
                delay(SESSION_POLL_MS)
            }
            false
        }
        if (!ready) {
            shutdown()
            throw DiscordSessionException("No hay una sesión de Discord iniciada")
        }
        prefs?.edit()?.putBoolean(KEY_ENABLED, true)?.apply()
        context.findActivity()?.let { setEngineActivity(it) }
        browsing()
    }

    fun disable(context: Context) {
        ensurePrefs(context)
        prefs?.edit()?.putBoolean(KEY_ENABLED, false)?.apply()
        DcLog.d("disable")
        shutdown()
    }

    fun hasSession(): Boolean {
        val session = initialized && DiscordBridge.available && DiscordBridge.nativeIsAuthenticated()
        DcLog.d("hasSession=$session")
        return session
    }

    fun setScreen(label: String?) {
        if (screenLabel == label) return
        screenLabel = label
        DcLog.d("screen=$label")
        if (initialized && mode == Mode.BROWSING) sendBrowsing()
    }

    fun onActivityResumed(activity: Activity) {
        activityResumed = true
        setEngineActivity(activity)
        if (initialized && mode != Mode.WATCHING) browsing()
    }

    fun onActivityPaused() {
        activityResumed = false
        if (initialized && mode == Mode.BROWSING) clear()
    }

    fun browsing() {
        if (!initialized || mode != Mode.NONE) return
        sendBrowsing()
    }

    private fun sendBrowsing() {
        if (browsingStartMs == 0L) {
            browsingStartMs = System.currentTimeMillis()
        }
        runCatching {
            DiscordBridge.nativeUpdatePresence(
                APP_NAME, BROWSING_DETAILS, screenLabel,
                BROWSING_IMAGE, null, null, null,
                if (sourceButtonEnabled) BUTTON_LABEL else null,
                if (sourceButtonEnabled) SOURCE_URL else null,
                null, null,
                browsingStartMs, 0L
            )
            mode = Mode.BROWSING
            DcLog.d("presence browsing screen=$screenLabel")
        }
    }

    fun watching(
        name: String?,
        details: String?,
        state: String? = null,
        largeImage: String? = null,
        largeText: String? = null,
        startMs: Long = 0L,
        endMs: Long = 0L,
        episodeUrl: String? = null,
        linkLabel: String = WATCH_BUTTON_LABEL
    ) {
        if (!initialized) return
        val episode = episodeUrl?.takeIf { it.startsWith("http") }
        lastWatchingName = name
        lastWatchingDetails = details
        lastWatchingState = state
        lastWatchingImage = largeImage
        lastWatchingText = largeText
        lastWatchingStart = startMs
        lastWatchingEnd = endMs
        lastWatchingUrl = episode
        lastWatchingLabel = linkLabel
        runCatching {
            DiscordBridge.nativeUpdatePresence(
                name?.takeIf { it.isNotBlank() },
                details, state, largeImage, largeText, null, null,
                if (sourceButtonEnabled) BUTTON_LABEL else null,
                if (sourceButtonEnabled) SOURCE_URL else null,
                if (episode != null && episodeButtonEnabled) linkLabel else null,
                if (episodeButtonEnabled) episode else null,
                startMs, endMs
            )
            mode = Mode.WATCHING
            DcLog.d("presence watching details=$details state=$state episode=$episode")
        }
    }

    fun clear() {
        if (!initialized) return
        val wasWatching = mode == Mode.WATCHING
        runCatching {
            DiscordBridge.nativeClearPresence()
            DcLog.d("presence cleared (wasWatching=$wasWatching)")
            mode = Mode.NONE
            if (wasWatching) {
                browsingStartMs = 0L
                if (activityResumed) sendBrowsing()
            }
        }
    }

    fun shutdown() {
        if (!initialized) return
        initialized = false
        mode = Mode.NONE
        browsingStartMs = 0L
        DcLog.d("shutdown")
        runCatching { DiscordBridge.nativeShutdown() }
    }

    private fun isDiscordInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo("com.discord", 0)
        true
    }.getOrDefault(false)

    private fun ensurePrefs(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs == null) {
                prefs = context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
        }
    }

    private fun setEngineActivity(activity: Activity) {
        runCatching {
            Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                .getMethod("setEngineActivity", Activity::class.java)
                .invoke(null, activity)
        }
    }

    private fun Context.findActivity(): Activity? {
        var current = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}
