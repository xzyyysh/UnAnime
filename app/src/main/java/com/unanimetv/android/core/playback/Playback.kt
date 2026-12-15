package com.unanimetv.android.core.playback

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.notanime.es.util.UnAnimeLog
import com.unanimetv.android.core.cache.CacheStore
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
object CurrentStream {

    private const val PLAYER_UA =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"

    @Volatile
    var referer: String? = null

    @Volatile
    var mega: com.notanime.es.extractor.MegaStream? = null

    @Volatile
    var currentUrl: String? = null

    private const val CACHE_MAX_BYTES = 2L * 1024 * 1024 * 1024

    private val client: OkHttpClient by lazy {
        val (tls, manager) = MediaTls.sslContext()
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .sslSocketFactory(tls.socketFactory, manager)
            .build()
    }

    private val cacheLock = Any()

    private var cache: SimpleCache? = null

    private const val PRUNE_INTERVAL_MS = 60L * 60L * 1000L

    @Volatile private var lastPruneMs = 0L

    private fun streamCache(context: Context): SimpleCache {
        MediaTls.register(context)
        synchronized(cacheLock) {
            cache?.let { return it }
            val dir = File(context.cacheDir, "stream_cache")
            val instance = SimpleCache(
                dir,
                LeastRecentlyUsedCacheEvictor(CACHE_MAX_BYTES),
                StandaloneDatabaseProvider(context)
            )
            UnAnimeLog.d("player", "stream cache ready dir=${dir.path} max=2GB")
            cache = instance
            pruneLocked(instance, false)
            return instance
        }
    }

    private val cacheKeyFactory = CacheKeyFactory { dataSpec ->
        dataSpec.uri.buildUpon().clearQuery().build().toString()
    }

    fun pruneExpired(context: Context, force: Boolean = true): Boolean {
        val instance = streamCache(context)
        var removed = false
        synchronized(cacheLock) {
            removed = pruneLocked(instance, force)
        }
        if (removed) CacheStore.invalidate()
        return removed
    }

    private fun pruneLocked(instance: SimpleCache, force: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!force && now - lastPruneMs < PRUNE_INTERVAL_MS) return false
        lastPruneMs = now
        val ttlHours = StreamCacheSettings.ttl.value.hours
        if (ttlHours <= 0) return false
        val cutoff = now - ttlHours * 60L * 60L * 1000L
        var removed = false
        instance.keys.toList().forEach { key ->
            val lastTouch = runCatching {
                instance.getCachedSpans(key).maxOfOrNull { it.lastTouchTimestamp } ?: 0L
            }.getOrDefault(0L)
            if (lastTouch in 1 until cutoff) {
                runCatching { instance.removeResource(key) }
                removed = true
            }
        }
        if (removed) UnAnimeLog.d("player", "stream cache expired entries removed")
        return removed
    }

    fun clearCache(context: Context) {
        synchronized(cacheLock) {
            val instance = cache
            if (instance != null) {
                instance.keys.forEach { instance.removeResource(it) }
            } else {
                SimpleCache.delete(File(context.cacheDir, "stream_cache"), StandaloneDatabaseProvider(context))
            }
        }
        CacheStore.invalidate()
        UnAnimeLog.d("player", "stream cache cleared")
    }

    fun dataSourceFactory(context: Context): DataSource.Factory = DataSource.Factory {
        MediaTls.register(context)
        val headers = buildMap {
            referer?.let { put("Referer", it) }
            put("sec-fetch-dest", "video")
            put("sec-fetch-mode", "cors")
            put("sec-fetch-site", "same-origin")
        }
        UnAnimeLog.d("player", "data source open url=${currentUrl ?: "-"} referer=${referer ?: "-"}")
        val upstreamFactory = OkHttpDataSource.Factory(client)
            .setUserAgent(PLAYER_UA)
            .setDefaultRequestProperties(headers)
        val megaSource = MegaDataSource(upstreamFactory.createDataSource()) { mega }
        CacheDataSource(
            streamCache(context),
            megaSource,
            androidx.media3.datasource.FileDataSource(),
            androidx.media3.datasource.cache.CacheDataSink.Factory()
                .setCache(streamCache(context))
                .createDataSink(),
            CacheDataSource.FLAG_BLOCK_ON_CACHE or CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR,
            null,
            cacheKeyFactory
        )
    }
}
