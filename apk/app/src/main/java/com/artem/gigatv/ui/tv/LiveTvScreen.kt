package com.artem.gigatv.ui.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.artem.gigatv.appContainer
import com.artem.gigatv.data.remote.LiveRemoteControls
import com.artem.gigatv.data.tv.LiveSource
import com.artem.gigatv.data.tv.TvChannel
import com.artem.gigatv.data.tv.adjacentChannel
import com.artem.gigatv.data.tv.liveChannels
import com.artem.gigatv.ui.components.AppButton
import com.artem.gigatv.ui.theme.SurfaceDark
import kotlinx.coroutines.delay

@Composable
internal fun LiveTvScreen(
    initial: TvChannel,
    fullscreen: Boolean,
    toggleFullscreen: () -> Unit,
    onChannelChange: (TvChannel) -> Unit,
    onBack: () -> Unit
) {
    var selectedId by rememberSaveable(initial.id) { mutableStateOf(initial.id) }
    val channel = liveChannels.firstOrNull { it.id == selectedId } ?: initial
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateAsState()
    var paused by rememberSaveable(selectedId) { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) session++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    BackHandler(onBack = onBack)
    if (lifecycle != Lifecycle.State.RESUMED) return
    key(channel, session) {
        ChannelPlayback(
            channel, paused, onPauseChanged = { paused = it },
            fullscreen = fullscreen,
            toggleFullscreen = toggleFullscreen,
            switch = { step ->
                val next = adjacentChannel(channel, step)
                selectedId = next.id
                onChannelChange(next)
            },
            back = { if (selectedId == channel.id) onBack() }
        )
    }
}

@Composable
private fun ChannelPlayback(
    channel: TvChannel,
    paused: Boolean,
    onPauseChanged: (Boolean) -> Unit,
    fullscreen: Boolean,
    toggleFullscreen: () -> Unit,
    switch: (Int) -> Unit,
    back: () -> Unit
) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    var options by remember { mutableStateOf(false) }
    var showHeader by remember { mutableStateOf(true) }
    var phase by remember { mutableStateOf(LivePhase.Connecting) }
    var attempt by remember { mutableStateOf(LiveAttempt(channel.sources.first())) }
    val web = attempt.source == LiveSource.CTC
    var failure by remember { mutableStateOf<LiveFailure?>(null) }
    var started by remember { mutableStateOf(!paused) }
    var resumeId by remember { mutableIntStateOf(0) }
    val failed = failure != null
    val controls = failed || options
    val playing = (phase == LivePhase.Playing || phase == LivePhase.WebPlayer) && !paused && !failed
    fun playback(play: Boolean) {
        if (failed) {
            if (!play) return
            options = false
            showHeader = true
            attempt = LiveAttempt(channel.sources.first())
            phase = LivePhase.Connecting
            failure = null
        }
        if (play && paused) {
            // При возврате к прямому эфиру URL и окно HLS могли устареть.
            // Снова ждём первый кадр, даже если до паузы видео работало.
            started = true
            phase = LivePhase.Connecting
            resumeId++
        }
        onPauseChanged(!play)
    }
    BackHandler(enabled = options && !failed) { options = false }
    LaunchedEffect(controls, failed) {
        withFrameNanos { }
        focus.requestFocus()
    }
    LaunchedEffect(playing) {
        if (playing) {
            delay(3_500)
            showHeader = false
        }
    }
    LiveRemoteControls(
        title = channel.name,
        playing = playing,
        onPlay = { playback(true) }, onPause = { playback(false) },
        onPrevious = { switch(-1) }, onNext = { switch(1) }
    )
    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        val code = native.keyCode
        val action: () -> Unit = when (code) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> { -> switch(1) }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { -> switch(-1) }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { -> options = !options }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { -> playback(true) }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { -> playback(false) }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { -> playback(paused || failed) }
            else -> {
                if (controls) return@onPreviewKeyEvent false
                when (code) {
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP -> { -> switch(1) }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { -> switch(-1) }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { -> options = true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> { -> playback(paused || failed) }
                    else -> return@onPreviewKeyEvent false
                }
            }
        }
        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) action()
        true
    }) {
        if (web) {
            if (!paused) {
                key(resumeId) {
                    CtcPlayer(
                        onReady = { phase = LivePhase.WebPlayer },
                        onUnavailable = back
                    )
                }
            }
        } else if (!failed && started) {
            key(attempt, resumeId) {
                val active = attempt
                val sessionId = resumeId
                LiveHlsPlayer(
                    channel = channel,
                    attempt = active,
                    paused = paused,
                    onPaused = onPauseChanged,
                    onPhase = { if (attempt == active && sessionId == resumeId) phase = it },
                    onFailure = { problem ->
                        if (attempt == active && sessionId == resumeId && failure == null) {
                            context.appContainer().diag.note("Эфир ${channel.name} ${active.source} $problem")
                            val next = active.next(channel.sources, problem)
                            if (next == null) failure = problem
                            else {
                                phase = LivePhase.Connecting
                                attempt = next
                            }
                        }
                    }
                )
            }
        }
        if (!controls) {
            Box(Modifier.fillMaxSize().focusRequester(focus).focusable())
            if (paused || (!web && (showHeader || !playing))) {
                Column(Modifier.align(Alignment.TopStart).padding(24.dp)
                    .background(SurfaceDark.copy(alpha = .9f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text(channel.name, style = MaterialTheme.typography.titleLarge)
                    Text(when {
                        paused -> "Пауза   ·   OK — продолжить"
                        phase == LivePhase.Suppressed -> "Эфир приостановлен системой"
                        playing -> "← → Каналы     OK Пауза     ↓ Меню"
                        attempt.lowQuality -> "Пробуем меньшее разрешение…"
                        attempt.source != channel.sources.first() -> "Подключение к резервному эфиру…"
                        else -> "Подключение к эфиру…"
                    }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(SurfaceDark.copy(alpha = .96f)).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(channel.name, style = MaterialTheme.typography.titleLarge)
                failure?.let { Text(it.message) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppButton(modifier = Modifier.focusRequester(focus), onClick = {
                        if (failed) playback(true) else options = false
                    }) { Text(if (failed) "Повторить" else "К эфиру") }
                    if (failed) {
                        AppButton(onClick = { context.openTvPage(channel) }) {
                            Text(if (channel.website == null) "Открыть RUTUBE" else "Открыть сайт")
                        }
                    } else {
                        AppButton(onClick = {
                            options = false
                            toggleFullscreen()
                        }) {
                            Text(if (fullscreen) "Показать панель" else "На весь экран")
                        }
                    }
                    AppButton(onClick = { switch(1) }) { Text("Следующий канал") }
                    AppButton(onClick = back) { Text("Все каналы") }
                }
            }
        }
    }
}
