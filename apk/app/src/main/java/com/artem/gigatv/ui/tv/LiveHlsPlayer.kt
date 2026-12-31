package com.artem.gigatv.ui.tv

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView
import com.artem.gigatv.APP_USER_AGENT
import com.artem.gigatv.appContainer
import com.artem.gigatv.data.tv.LiveAccessDenied
import com.artem.gigatv.data.tv.LiveStreamResolver
import com.artem.gigatv.data.tv.TvChannel
import com.artem.gigatv.data.tv.acceptsUrl
import com.artem.gigatv.ui.player.isDecoderFailure
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

// Иначе редирект с разрешённого адреса мог бы миновать проверку плейлиста.
private val liveHttp = OkHttpClient.Builder()
    .followRedirects(false)
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .build()

internal fun TrackSelectionParameters.forLiveTv(lowQuality: Boolean): TrackSelectionParameters {
    // «Россия 1» помечает русские субтитры как DEFAULT=YES в HLS.
    val builder = buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
    if (lowQuality) builder.setMaxVideoSize(1024, 576).setForceLowestBitrate(true)
    return builder.build()
}

@OptIn(UnstableApi::class)
private fun createLivePlayer(context: Context, attempt: LiveAttempt): ExoPlayer {
    val http = OkHttpDataSource.Factory(liveHttp).setUserAgent(APP_USER_AGENT)
    val data = ResolvingDataSource.Factory(http) { spec ->
        if (!attempt.source.acceptsUrl(spec.uri.toString())) throw IOException("Недопустимый адрес эфира")
        spec
    }
    return ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setMediaSourceFactory(HlsMediaSource.Factory(data))
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .build()
}

/** Один экземпляр на попытку. Уход из композиции отменяет запрос и освобождает декодер. */
@OptIn(UnstableApi::class)
@Composable
internal fun LiveHlsPlayer(
    channel: TvChannel,
    attempt: LiveAttempt,
    paused: Boolean,
    onPhase: (LivePhase) -> Unit,
    onPaused: (Boolean) -> Unit,
    onFailure: (LiveFailure) -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val diag = context.appContainer().diag
    val label = "Эфир ${channel.name} ${attempt.source} ${if (attempt.lowQuality) "SD" else "auto"}"
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var firstFrame by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var suppressed by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf<String?>(null) }
    val phase = if (url == null && !paused) LivePhase.Connecting
        else livePhase(paused, running, firstFrame, suppressed)

    LaunchedEffect(Unit) {
        try {
            url = LiveStreamResolver.resolve(channel, attempt.source)
        } catch (_: LiveAccessDenied) {
            onFailure(LiveFailure.ACCESS)
        } catch (_: IOException) {
            onFailure(LiveFailure.CONNECTION)
        }
    }
    LaunchedEffect(phase) {
        onPhase(phase)
        when (phase) {
            LivePhase.AwaitingVideo -> {
                delay(5_000)
                if (!firstFrame && running && !suppressed) onFailure(LiveFailure.VIDEO)
            }
            LivePhase.Buffering -> {
                delay(18_000)
                if (!running && !suppressed) onFailure(LiveFailure.TIMEOUT)
            }
            else -> Unit
        }
    }

    val stream = url ?: return
    DisposableEffect(lifecycle, stream) {
        val exo = try {
            createLivePlayer(context, attempt)
        } catch (_: RuntimeException) {
            onFailure(LiveFailure.VIDEO)
            return@DisposableEffect onDispose { }
        }
        var closed = false
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (closed || firstFrame) return
                firstFrame = true
                exo.volume = 1f
                diag.note("$label кадр ${exo.videoSize.width}x${exo.videoSize.height}")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!closed) running = isPlaying
            }

            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                if (!closed) suppressed = playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!closed && !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                    onPaused(true)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (closed) return
                when (playbackState) {
                    Player.STATE_READY -> if (!exo.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                        onFailure(LiveFailure.VIDEO)
                    }
                    Player.STATE_ENDED -> onFailure(LiveFailure.CONNECTION)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (closed) return
                val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                diag.note("$label ${error.errorCodeName} HTTP ${http ?: "-"}")
                onFailure(when {
                    http in listOf(401, 403, 451) -> LiveFailure.ACCESS
                    isDecoderFailure(error.errorCode) || error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                        LiveFailure.VIDEO
                    else -> LiveFailure.CONNECTION
                })
            }
        }
        fun close() {
            if (closed) return
            closed = true
            exo.removeListener(listener)
            exo.release()
            player = null
        }
        val observer = LifecycleEventObserver { _, event ->
            // Не ждём перерисовки Compose после сворачивания приложения.
            if (event == Lifecycle.Event.ON_PAUSE) close()
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState == Lifecycle.State.RESUMED) {
            try {
                exo.addListener(listener)
                // Не оставляем пользователя со звуком на чёрном экране.
                exo.volume = 0f
                exo.trackSelectionParameters = exo.trackSelectionParameters.forLiveTv(attempt.lowQuality)
                exo.setMediaItem(MediaItem.fromUri(stream))
                player = exo
            } catch (_: RuntimeException) {
                close()
                onFailure(LiveFailure.VIDEO)
            }
        }
        onDispose {
            lifecycle.removeObserver(observer)
            close()
        }
    }

    val current = player ?: return
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                isFocusable = false
                keepScreenOn = true
                this.player = current
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            }
        },
        onRelease = { it.player = null }
    )
    LaunchedEffect(current, paused) {
        if (player !== current || lifecycle.currentState != Lifecycle.State.RESUMED) return@LaunchedEffect
        if (paused) {
            current.pause()
        } else {
            if (current.playbackState == Player.STATE_IDLE) current.prepare()
            current.play()
        }
    }
}
