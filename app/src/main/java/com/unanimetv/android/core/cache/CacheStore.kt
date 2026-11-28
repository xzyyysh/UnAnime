package com.unanimetv.android.core.cache

import android.content.Context
import androidx.compose.ui.graphics.Color
import coil3.imageLoader
import com.unanimetv.android.core.playback.CurrentStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class CacheBucket(
    val id: String,
    val label: String,
    val color: Color,
    val size: Long,
    val clear: () -> Unit
)

object CacheStore {

    val streamColor = Color(0xFF6C8CFF)
    val imageColor = Color(0xFF5FD68A)
    val videoColor = Color(0xFFFFB74D)
    val updateColor = Color(0xFFB388FF)
    val captureColor = Color(0xFF4DD0E1)
    val webColor = Color(0xFFF48FB1)
    val dataColor = Color(0xFFFF8A80)

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    fun invalidate() {
        _version.value = System.currentTimeMillis()
    }

    fun buckets(context: Context): List<CacheBucket> {
        val cache = context.cacheDir
        val webView = File(context.applicationInfo.dataDir, "app_webview")
        val images = context.imageLoader.diskCache
        val webDirs = listOf(
            File(webView, "Default/Code Cache"),
            File(webView, "Default/GPUCache"),
            File(webView, "GPUCache"),
            File(webView, "Default/HTTP Cache")
        )
        val dataFiles = listOf(
            File(cache, "history.json"),
            File(cache, "playback_progress.json")
        )
        return listOf(
            CacheBucket("stream", "Videos", streamColor, dirSize(File(cache, "stream_cache"))) {
                CurrentStream.clearCache(context)
            },
            CacheBucket("image", "Imágenes", imageColor, images?.size ?: 0L) {
                context.imageLoader.memoryCache?.clear()
                images?.clear()
            },
            CacheBucket("downloads", "Descargas", videoColor, dirSize(File(cache, "downloads"))) {
                runCatching { File(cache, "downloads").deleteRecursively() }
            },
            CacheBucket("update", "Actualizaciones", updateColor, dirSize(File(cache, "update"))) {
                runCatching { File(cache, "update").deleteRecursively() }
            },
            CacheBucket("captures", "Capturas", captureColor, dirSize(File(cache, "captures"))) {
                runCatching { File(cache, "captures").deleteRecursively() }
            },
            CacheBucket("web", "WebView", webColor, webDirs.sumOf { dirSize(it) }) {
                webDirs.forEach { dir -> runCatching { dir.deleteRecursively() } }
            },
            CacheBucket("data", "Datos locales", dataColor, dataFiles.sumOf { fileSize(it) }) {
                dataFiles.forEach { file -> runCatching { file.delete() } }
            }
        )
    }

    fun total(context: Context): Long = buckets(context).sumOf { it.size }

    fun clearAll(context: Context) {
        buckets(context).forEach { bucket -> runCatching { bucket.clear() } }
        invalidate()
    }

    private fun dirSize(file: File): Long =
        if (file.exists()) file.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L

    private fun fileSize(file: File): Long = if (file.exists()) file.length() else 0L
}
