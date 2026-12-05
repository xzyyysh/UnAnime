package com.unanimetv.dc

internal object DiscordBridge {

    val available: Boolean by lazy {
        runCatching { System.loadLibrary("dcbridge") }.isSuccess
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
        startMs: Long,
        endMs: Long
    )

    external fun nativeClearPresence()

    external fun nativeShutdown()

    external fun nativeIsAuthenticated(): Boolean
}
