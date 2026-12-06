package com.unanimetv.dc

import android.util.Log

internal object DcLog {
    private const val TAG = "UnAnime"

    fun d(message: String) = Log.d(TAG, "[discord] $message")

    fun w(message: String, error: Throwable? = null) =
        if (error == null) Log.w(TAG, "[discord] $message") else Log.w(TAG, "[discord] $message", error)

    fun e(message: String, error: Throwable? = null) =
        if (error == null) Log.e(TAG, "[discord] $message") else Log.e(TAG, "[discord] $message", error)
}
