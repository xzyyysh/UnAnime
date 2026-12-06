package com.unanimetv.android.playback

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.notanime.es.util.UnAnimeLog
import com.unanimetv.android.R
import com.unanimetv.android.core.playback.CurrentStream
import com.unanimetv.dc.DiscordPresence

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        UnAnimeLog.d("service", "created")
        val notificationProvider = DefaultMediaNotificationProvider.Builder(this).build()
        notificationProvider.setSmallIcon(R.drawable.ic_brand_mark)
        setMediaNotificationProvider(notificationProvider)
        val player = ExoPlayer.Builder(this, NextRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(15_000L)
            .setSeekForwardIncrementMs(15_000L)
            .setMediaSourceFactory(DefaultMediaSourceFactory(CurrentStream.dataSourceFactory(this)))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult {
                    return if (controller.packageName == packageName) {
                        UnAnimeLog.d("service", "controller connected: ${controller.packageName}")
                        MediaSession.ConnectionResult.AcceptedResultBuilder(session).build()
                    } else {
                        UnAnimeLog.w("service", "rejected foreign controller: ${controller.packageName}")
                        MediaSession.ConnectionResult.reject()
                    }
                }
            })
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncPresence()
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                syncPresence()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncPresence()
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        UnAnimeLog.d("service", "task removed, stopping")
        mediaSession?.player?.let { player ->
            player.stop()
            player.clearMediaItems()
        }
        DiscordPresence.clear()
        stopSelf()
    }

    private fun syncPresence() {
        val session = mediaSession ?: return
        val player = session.player
        val meta = player.currentMediaItem?.mediaMetadata
        val title = meta?.title?.toString()
        if (meta == null || title.isNullOrBlank()) {
            DiscordPresence.clear()
            return
        }
        val extras = meta.extras
        val details = extras?.getString(DiscordPresence.KEY_TITLE)
            ?.takeIf { it.isNotBlank() } ?: title
        val state = if (player.isPlaying) {
            extras?.getString(DiscordPresence.KEY_STATE)?.takeIf { it.isNotBlank() }
        } else {
            "Pausado"
        }
        val duration = player.duration
        val startMs = if (player.isPlaying) {
            System.currentTimeMillis() - player.currentPosition.coerceAtLeast(0L)
        } else {
            0L
        }
        val endMs = if (player.isPlaying && duration > 0) startMs + duration else 0L
        val artwork = extras?.getString(DiscordPresence.KEY_POSTER)
            ?.takeIf { it.isNotBlank() } ?: meta.artworkUri?.toString()
        val episodeUrl = extras?.getString(DiscordPresence.KEY_URL)?.takeIf { it.isNotBlank() }
        val linkLabel = extras?.getString(DiscordPresence.KEY_URL_LABEL)
            ?.takeIf { it.isNotBlank() } ?: DiscordPresence.WATCH_BUTTON_LABEL
        DiscordPresence.watching(
            name = DiscordPresence.APP_NAME,
            details = details,
            state = state,
            largeImage = artwork,
            largeText = details,
            startMs = startMs,
            endMs = endMs,
            episodeUrl = episodeUrl,
            linkLabel = linkLabel
        )
    }

    override fun onDestroy() {
        UnAnimeLog.d("service", "destroyed")
        DiscordPresence.clear()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
