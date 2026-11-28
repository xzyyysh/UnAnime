package com.unanimetv.android.core.playback

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class StreamCacheTtl(val label: String, val hours: Long) {
    HOUR("1 hora", 1),
    DAY("24 horas", 24),
    WEEK("7 días", 168),
    NEVER("Nunca", 0)
}

object StreamCacheSettings {

    private const val PREFS_NAME = "unanime_cache"
    private const val KEY_TTL = "stream_ttl"

    @Volatile private var prefs: SharedPreferences? = null

    private val _ttl = MutableStateFlow(StreamCacheTtl.DAY)
    val ttl: StateFlow<StreamCacheTtl> = _ttl.asStateFlow()

    private val _invalidated = MutableStateFlow(0L)
    val invalidated: StateFlow<Long> = _invalidated.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val store = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = store
            _ttl.value = store.getString(KEY_TTL, null)
                ?.let { name -> runCatching { StreamCacheTtl.valueOf(name) }.getOrNull() }
                ?: StreamCacheTtl.DAY
        }
    }

    fun setTtl(context: Context, value: StreamCacheTtl) {
        init(context)
        prefs?.edit()?.putString(KEY_TTL, value.name)?.apply()
        _ttl.value = value
    }

    fun notifyInvalidated() {
        _invalidated.value = System.currentTimeMillis()
    }
}
