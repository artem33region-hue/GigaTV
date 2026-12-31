package com.artem.gigatv.ui.tv

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.artem.gigatv.data.remote.LiveRemoteControls
import com.artem.gigatv.data.tv.TvChannel
import com.artem.gigatv.data.tv.adjacentChannel
import com.artem.gigatv.data.tv.liveChannels
import com.artem.gigatv.ui.components.AppButton
import com.artem.gigatv.ui.theme.SurfaceDark
import kotlinx.coroutines.delay

@Composable
internal fun LiveTvScreen(initial: TvChannel, onBack: (TvChannel) -> Unit) {
    var selectedId by rememberSaveable(initial.rutubeId) { mutableStateOf(initial.rutubeId) }
    val channel = liveChannels.firstOrNull { it.rutubeId == selectedId } ?: initial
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
    BackHandler { onBack(channel) }
    // Уход с экрана разбирает WebView, чтобы звук и сеть не оставались в фоне.
    if (lifecycle != Lifecycle.State.RESUMED) return
    key(channel, session) {
        ChannelPlayback(channel, paused, onPauseChanged = { paused = it },
            switch = { selectedId = adjacentChannel(channel, it).rutubeId },
            back = { onBack(channel) })
    }
}

private enum class StreamState { Loading, Ready, Playing, Paused, Failed, MissingWebView }

@Composable
private fun ChannelPlayback(
    channel: TvChannel,
    initiallyPaused: Boolean,
    onPauseChanged: (Boolean) -> Unit,
    switch: (Int) -> Unit,
    back: () -> Unit
) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    var options by remember { mutableStateOf(false) }
    var showHeader by remember { mutableStateOf(true) }
    var waitForPlay by remember { mutableStateOf(initiallyPaused) }
    key(attempt) {
        var state by remember { mutableStateOf(if (waitForPlay) StreamState.Paused else StreamState.Loading) }
        var player by remember { mutableStateOf<WebView?>(null) }
        val failed = state == StreamState.Failed || state == StreamState.MissingWebView
        val controls = failed || options
        fun restart() {
            options = false
            waitForPlay = false
            showHeader = true
            onPauseChanged(false)
            attempt++
        }
        fun playback(play: Boolean) {
            if (failed || waitForPlay) {
                if (play) restart()
            } else {
                player?.evaluateJavascript("if (window.setPlayback) setPlayback($play)", null)
            }
        }
        BackHandler(enabled = options && !failed) { options = false }
        LaunchedEffect(controls) {
            withFrameNanos { }
            focus.requestFocus()
        }
        LaunchedEffect(state) {
            if (state == StreamState.Loading || state == StreamState.Ready) {
                delay(20_000)
                state = StreamState.Failed
            } else if (state == StreamState.Playing) {
                delay(3_500)
                showHeader = false
            }
        }
        LiveRemoteControls(
            title = channel.name,
            playing = state == StreamState.Playing,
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
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { -> playback(state != StreamState.Playing) }
                else -> {
                    if (controls) return@onPreviewKeyEvent false
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP -> { -> switch(1) }
                        KeyEvent.KEYCODE_DPAD_LEFT -> { -> switch(-1) }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { -> options = true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> { -> playback(state != StreamState.Playing) }
                        else -> return@onPreviewKeyEvent false
                    }
                }
            }
            if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) action()
            true
        }) {
            if (!failed && !waitForPlay) {
                EmbeddedPlayer(
                    id = requireNotNull(channel.rutubeId),
                    onCreated = { player = it },
                    onState = {
                        if (it == StreamState.Failed) player = null
                        if (it == StreamState.Playing || it == StreamState.Paused) {
                            onPauseChanged(it == StreamState.Paused)
                        }
                        state = it
                    }
                )
            }
            if (!controls) {
                Box(Modifier.fillMaxSize().focusRequester(focus).focusable())
                if (showHeader || state != StreamState.Playing) {
                    Column(Modifier.align(Alignment.TopStart).padding(24.dp)
                        .background(SurfaceDark.copy(alpha = .9f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Text(channel.name, style = MaterialTheme.typography.titleLarge)
                        Text(when (state) {
                            StreamState.Paused -> "Пауза   ·   OK — продолжить"
                            StreamState.Loading -> "Подключение к эфиру…"
                            StreamState.Ready -> "OK — смотреть эфир"
                            else -> "← → Каналы     OK Пауза     ↓ Меню"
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
                    if (failed) {
                        Text(if (state == StreamState.MissingWebView)
                            "Для просмотра нужен Android System WebView. Обновите его или откройте сайт канала."
                        else "Эфир недоступен. Проверьте подключение или откройте страницу трансляции.")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppButton(modifier = Modifier.focusRequester(focus), onClick = {
                            if (failed) restart() else options = false
                        }) { Text(if (failed) "Повторить" else "К эфиру") }
                        AppButton(onClick = { context.openTvPage(channel) }) { Text("Открыть сайт") }
                        AppButton(onClick = { switch(1) }) { Text("Следующий канал") }
                        AppButton(onClick = back) { Text("Все каналы") }
                    }
                }
            }
        }
    }
}

private const val PLAYER_BASE = "https://appassets.androidplatform.net/live/"

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbeddedPlayer(id: String, onCreated: (WebView) -> Unit, onState: (StreamState) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val player = remember {
        try {
            WebView(context)
        } catch (_: RuntimeException) {
            null
        }
    }
    if (player == null) {
        LaunchedEffect(Unit) { onState(StreamState.MissingWebView) }
        return
    }
    val html = remember { context.assets.open("live_tv.html").bufferedReader().use { it.readText() } }
    var released by remember { mutableStateOf(false) }
    DisposableEffect(owner, player) {
        val observer = LifecycleEventObserver { _, event ->
            // В фоне Compose может не получить следующий кадр. Выгружаем
            // эфир сразу, даже если Android приостановил отрисовку.
            if (event == Lifecycle.Event.ON_PAUSE && !released) {
                released = true
                player.stopLoading()
                player.loadUrl("about:blank")
                player.onPause()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            player.apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                isFocusable = false
                isFocusableInTouchMode = false
                keepScreenOn = true
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                webViewClient = object : WebViewClient() {
                    // Переход на сайт доступен только через отдельную кнопку приложения.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.isForMainFrame || request.url.scheme != "https"

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        if (!released) onState(StreamState.Failed)
                        released = true
                        return true
                    }
                }
                // Изолированная страница передаёт только состояние плеера.
                // Не предоставляем веб-контенту доступ к методам Android.
                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView, title: String?) {
                        if (released) return
                        when (title) {
                            "ready" -> onState(StreamState.Ready)
                            "playing" -> onState(StreamState.Playing)
                            "paused" -> onState(StreamState.Paused)
                            "failed", "stopped" -> onState(StreamState.Failed)
                        }
                    }
                }
                loadDataWithBaseURL(PLAYER_BASE, html.replace("VIDEO_ID", id), "text/html", null, PLAYER_BASE)
                onCreated(this)
            }
        },
        onRelease = { view ->
            released = true
            view.destroy()
        }
    )
}
