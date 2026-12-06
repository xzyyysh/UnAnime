package com.unanimetv.android.core.playback.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.ui.PlayerView
import androidx.compose.ui.res.painterResource
import com.unanimetv.android.R
import com.notanime.es.util.UnAnimeLog
import com.unanimetv.android.core.designsystem.tokens.Spacing
import com.unanimetv.android.ui.NotAnimeLoader
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToLong

private val SKIP_MS = 15_000L

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

@Composable
fun PlayerVideo(
    player: Player,
    title: String?,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var playing by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var controlsVisible by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val edgePadding = if (wide) Spacing.xl else Spacing.md

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                val name = when (state) {
                    Player.STATE_IDLE -> "idle"
                    Player.STATE_BUFFERING -> "buffering"
                    Player.STATE_READY -> "ready"
                    Player.STATE_ENDED -> "ended"
                    else -> "unknown"
                }
                UnAnimeLog.d("player", "ui state=$name")
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
                if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) playbackError = null
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Error de conexión"
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> "Video no disponible"
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Formato no soportado"
                    else -> "Error de reproducción"
                }
                controlsVisible = false
                settingsOpen = false
                UnAnimeLog.e("player", "ui playback error ${error.errorCodeName}", error)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                UnAnimeLog.d("player", "ui playing=$isPlaying")
                playing = isPlaying
                if (isPlaying) controlsVisible = true
            }
        }
        player.addListener(listener)
        playing = player.isPlaying
        buffering = player.playbackState == Player.STATE_BUFFERING
        ended = player.playbackState == Player.STATE_ENDED
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            bufferedMs = player.bufferedPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it != Long.MIN_VALUE }?.coerceAtLeast(0L) ?: 0L
            delay(if (playing) 500L else 1000L)
        }
    }

    LaunchedEffect(controlsVisible, playing, dragging, settingsOpen) {
        if (controlsVisible && playing && !dragging && !settingsOpen) {
            delay(4000)
            controlsVisible = false
            settingsOpen = false
        }
    }

    val activeFraction = if (dragging) {
        dragValue
    } else if (durationMs > 0) {
        positionMs.toFloat() / durationMs.toFloat()
    } else {
        0f
    }
    val bufferedFraction = if (durationMs > 0) {
        (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(activeFraction, 1f)
    } else {
        0f
    }

    val showControls = controlsVisible && playbackError == null

    Box(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                android.view.LayoutInflater.from(ctx)
                    .inflate(R.layout.view_player_video, null, false) as PlayerView
            },
            update = { view ->
                if (view.player != player) view.player = player
                view.keepScreenOn = playing
            },
            onRelease = { view ->
                view.player = null
            },
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (playbackError != null) return@clickable
                    controlsVisible = !controlsVisible
                    if (!controlsVisible) settingsOpen = false
                }
        )
        if (buffering && !ended && playbackError == null) {
            NotAnimeLoader(compact = true, modifier = Modifier.fillMaxSize())
        }
        if (playbackError != null && !ended) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            ) {
                Text(
                    text = "No se pudo reproducir",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = playbackError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = Spacing.xs)
                )
                androidx.compose.material3.Button(
                    onClick = {
                        playbackError = null
                        player.prepare()
                    },
                    modifier = Modifier.padding(top = Spacing.sm)
                ) {
                    Text(text = "Reintentar")
                }
            }
        }
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkipButton(seconds = -15) {
                    player.seekTo((player.currentPosition - SKIP_MS).coerceAtLeast(0L))
                }
                Spacer(modifier = Modifier.size(Spacing.md))
                IconButton(
                    onClick = {
                        when {
                            ended -> {
                                player.seekTo(0L)
                                player.play()
                            }
                            player.isPlaying -> player.pause()
                            else -> player.play()
                        }
                    },
                    modifier = Modifier
                        .size(PlayerOverlayStyle.playSize)
                        .background(PlayerOverlayStyle.circleBackgroundStrong, CircleShape)
                ) {
                    Icon(
                        painter = when {
                            ended -> painterResource(R.drawable.ic_tabler_refresh)
                            playing -> painterResource(R.drawable.ic_tabler_player_pause)
                            else -> painterResource(R.drawable.ic_tabler_player_play)
                        },
                        contentDescription = when {
                            ended -> "Reiniciar"
                            playing -> "Pausar"
                            else -> "Reproducir"
                        },
                        tint = Color.White,
                        modifier = Modifier.size(PlayerOverlayStyle.playIconSize)
                    )
                }
                Spacer(modifier = Modifier.size(Spacing.md))
                SkipButton(seconds = 15) {
                    player.seekTo(
                        (player.currentPosition + SKIP_MS).coerceAtMost(
                            player.duration.coerceAtLeast(0L)
                        )
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 4 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(250)) { it / 4 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
            ) {
                CompactSeekbar(
                    activeFraction = activeFraction,
                    bufferedFraction = bufferedFraction,
                    enabled = durationMs > 0,
                    onSeekStart = {
                        dragging = true
                        dragValue = activeFraction
                    },
                    onSeek = { dragValue = it.coerceIn(0f, 1f) },
                    onSeekEnd = {
                        player.seekTo((dragValue * durationMs).roundToLong())
                        dragging = false
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatTime(if (dragging) (dragValue * durationMs).roundToLong() else positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                    Text(
                        text = " / ${formatTime(durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tabler_maximize),
                            contentDescription = "Pantalla completa",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showControls && settingsOpen,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = edgePadding, top = edgePadding + PlayerOverlayStyle.settingsMenuOffset)
        ) {
            Column(
                modifier = Modifier
                    .background(PlayerOverlayStyle.menuBackground, PlayerOverlayStyle.menuShape)
                    .padding(vertical = Spacing.xs)
            ) {
                SPEEDS.forEach { option ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable {
                                speed = option
                                player.setPlaybackSpeed(option)
                                settingsOpen = false
                            }
                            .padding(horizontal = Spacing.lg, vertical = Spacing.xs)
                    ) {
                        Text(
                            text = "${option}x",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (option == speed) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White
                            }
                        )
                    }
                }
            }
        }
        if (fullscreen && showControls && !title.isNullOrBlank()) {
            Text(
                text = title.orEmpty(),
                style = if (wide) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.titleSmall
                },
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = edgePadding, top = edgePadding)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            )
        }
        if (showControls) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = edgePadding, top = edgePadding)
                    .size(PlayerOverlayStyle.settingsSize)
                    .clip(CircleShape)
                    .background(PlayerOverlayStyle.circleBackground)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { settingsOpen = !settingsOpen }
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_tabler_settings),
                    contentDescription = "Configuración",
                    tint = if (settingsOpen) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(PlayerOverlayStyle.settingsIconSize)
                )
            }
        }
    }
}

@Composable
private fun CompactSeekbar(
    activeFraction: Float,
    bufferedFraction: Float,
    enabled: Boolean,
    onSeekStart: () -> Unit,
    onSeek: (Float) -> Unit,
    onSeekEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeek(offset.x / size.width.toFloat())
                    onSeekEnd()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { onSeekStart() },
                    onDragEnd = { onSeekEnd() },
                    onDragCancel = { onSeekEnd() }
                ) { change, _ ->
                    onSeek(change.position.x / size.width.toFloat())
                    change.consume()
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val trackHeight = 3.dp
        val thumbSize = 11.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .background(Color.White.copy(alpha = 0.25f))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(bufferedFraction)
                .height(trackHeight)
                .background(Color.White.copy(alpha = 0.4f))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(activeFraction)
                .height(trackHeight)
                .background(MaterialTheme.colorScheme.primary)
        )
        Box(
            modifier = Modifier
                .offset(x = (activeFraction * maxWidth.value - (thumbSize.value / 2)).dp)
                .size(thumbSize)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
        )
    }
}

@Composable
private fun SkipButton(
    seconds: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(44.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(PlayerOverlayStyle.skipSize)
                .background(PlayerOverlayStyle.circleBackgroundStrong, CircleShape)
        ) {
            Text(
                text = (if (seconds > 0) "+" else "") + seconds.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
