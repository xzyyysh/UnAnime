package com.unanimetv.android.core.age

import android.content.Context
import android.net.Uri
import com.notanime.es.NotAnimeConfig
import com.notanime.es.util.UnAnimeLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object AdultGate {

    private const val PREFS = "adult_gate"
    private const val KEY = "confirmed"

    private val _pending = MutableStateFlow<(() -> Unit)?>(null)
    val pending = _pending.asStateFlow()

    @Volatile
    private var confirmedCache: Boolean? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isConfirmed(context: Context): Boolean {
        confirmedCache?.let { return it }
        val stored = prefs(context).getBoolean(KEY, false)
        confirmedCache = stored
        return stored
    }

    private fun urlOf(route: String): String? =
        runCatching { Uri.parse(route).getQueryParameter("url") }.getOrNull()

    fun needs(context: Context, route: String): Boolean {
        if (isConfirmed(context)) return false
        val url = urlOf(route) ?: return false
        return NotAnimeConfig.isAdultHost(url)
    }

    fun gate(context: Context, route: String, action: () -> Unit) {
        if (!needs(context, route)) {
            action()
            return
        }
        _pending.value = action
    }

    fun confirm(context: Context) {
        prefs(context).edit().putBoolean(KEY, true).commit()
        confirmedCache = true
        UnAnimeLog.d("adult", "age gate confirmed, will not ask again")
        val action = _pending.value
        _pending.value = null
        action?.invoke()
    }

    fun dismiss() {
        _pending.value = null
    }
}
