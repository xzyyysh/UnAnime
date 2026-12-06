package com.unanimetv.dc

internal object DiscordBridge {

    val available: Boolean by lazy {
        runCatching { System.loadLibrary("dcbridge") }
            .onSuccess { DcLog.d("bridge library loaded") }
            .onFailure { DcLog.e("bridge library failed to load", it) }
            .isSuccess
    }

    external fun nativeInit(clientId: Long): Boolean

    external fun nativeUpdatePresence(
        name: String?,
        details: String?,
        state: String?,
        largeImage: String?,
        largeText: String?,
        smallImage: String?,
        smallText: String?,
        buttonLabel: String?,
        buttonUrl: String?,
        button2Label: String?,
        button2Url: String?,
        startMs: Long,
        endMs: Long
    )

    external fun nativeClearPresence()

    external fun nativeShutdown()

    external fun nativeIsAuthenticated(): Boolean
}
