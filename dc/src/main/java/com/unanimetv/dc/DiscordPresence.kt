package com.unanimetv.dc

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences

object DiscordPresence {

    const val CLIENT_ID = 1573903571152539668L
    const val APP_NAME = "UnAnime"
    const val BROWSING_DETAILS = "Navegando en la App."
    const val BROWSING_IMAGE = "1576227662962106419"
    const val KEY_TITLE = "dc_title"
    const val KEY_STATE = "dc_state"
    const val KEY_POSTER = "dc_poster"

    private const val PREFS_NAME = "unanime_discord"
    private const val KEY_ENABLED = "rpc_enabled"

    private enum class Mode { NONE, BROWSING, WATCHING }

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var initialized = false
    @Volatile private var mode = Mode.NONE
    @Volatile private var browsingStartMs = 0L
    @Volatile private var screenLabel: String? = null
    @Volatile private var activityResumed = false

    val isEnabled: Boolean
        get() = prefs?.getBoolean(KEY_ENABLED, false) ?: false

    val connected: Boolean
        get() = initialized

    fun init(context: Context) {
        ensurePrefs(context)
        if (!isEnabled || initialized) return
        if (!DiscordBridge.available) return
        initialized = DiscordBridge.nativeInit(CLIENT_ID)
    }

    fun setEnabled(context: Context, value: Boolean) {
        ensurePrefs(context)
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
        if (value) {
            init(context)
            if (initialized) {
                context.findActivity()?.let { setEngineActivity(it) }
                browsing()
            }
        } else {
            shutdown()
        }
    }

    fun setScreen(label: String?) {
        if (screenLabel == label) return
        screenLabel = label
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
                browsingStartMs, 0L
            )
            mode = Mode.BROWSING
        }
    }

    fun watching(
        name: String?,
        details: String?,
        state: String? = null,
        largeImage: String? = null,
        largeText: String? = null,
        startMs: Long = 0L,
        endMs: Long = 0L
    ) {
        if (!initialized) return
        runCatching {
            DiscordBridge.nativeUpdatePresence(
                name?.takeIf { it.isNotBlank() },
                details, state, largeImage, largeText, null, null,
                startMs, endMs
            )
            mode = Mode.WATCHING
        }
    }

    fun clear() {
        if (!initialized) return
        val wasWatching = mode == Mode.WATCHING
        runCatching {
            DiscordBridge.nativeClearPresence()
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
        runCatching { DiscordBridge.nativeShutdown() }
    }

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
