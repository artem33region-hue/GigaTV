package com.artem.gigatv.ui.tv

import android.annotation.SuppressLint
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.artem.gigatv.appContainer
import com.artem.gigatv.data.tv.CTC_LIVE_URL
import com.artem.gigatv.data.tv.LiveSource
import com.artem.gigatv.data.tv.acceptsUrl
import kotlinx.coroutines.delay

// Оставляем плеер на странице канала со всеми её параметрами воспроизведения.
// Меняем только размеры области просмотра, без копирования адреса потока.
private const val FIT_PLAYER = """
(() => {
    const frame = document.querySelector('iframe[src^="https://player.mediavitrina.ru/ctc/"]');
    if (!frame) return false;
    // Android TV WebView может вычислять 100vh как 0 внутри AndroidView.
    frame.style.cssText = "position:fixed!important;inset:0!important;width:100%!important;" +
        "height:100%!important;max-width:none!important;max-height:none!important;" +
        "border:0!important;z-index:2147483647!important;background:black";
    for (let parent = frame.parentElement; parent; parent = parent.parentElement) {
        parent.style.setProperty("transform", "none", "important");
        parent.style.setProperty("contain", "none", "important");
        parent.style.setProperty("overflow", "visible", "important");
        parent.style.setProperty("z-index", "2147483647", "important");
    }
    document.documentElement.style.setProperty("overflow", "hidden", "important");
    const box = frame.getBoundingClientRect();
    if (box.width < innerWidth - 1 || box.height < innerHeight - 1 ||
        Math.abs(box.x) > 1 || Math.abs(box.y) > 1) return false;
    return window.gigaPlayingFrame === frame ? "playing" : "fitted";
})()
"""

// От плеера принимаем только признак начала видео, без моста к Android.
private const val WATCH_PLAYER = """
window.addEventListener("message", event => {
    if (event.origin !== "https://player.mediavitrina.ru" || event.data !== "giga:playing") return;
    const frame = document.querySelector('iframe[src^="https://player.mediavitrina.ru/ctc/"]');
    if (frame && event.source === frame.contentWindow) window.gigaPlayingFrame = frame;
});
"""

private const val START_VIDEO = """
(() => {
    if (!location.pathname.startsWith("/ctc/")) return;
    const started = new WeakSet();
    document.addEventListener("playing", event => {
        const video = event.target;
        if (!(video instanceof HTMLVideoElement)) return;
        if (!started.has(video)) {
            started.add(video);
            video.muted = false;
            if (video.volume === 0) video.volume = 1;
        }
        window.parent.postMessage("giga:playing", "https://ctc.ru");
    }, true);
})()
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CtcPlayer(onReady: () -> Unit, onUnavailable: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val ready by rememberUpdatedState(onReady)
    val unavailable by rememberUpdatedState(onUnavailable)
    val page = remember {
        try {
            WebView(context)
        } catch (_: RuntimeException) {
            null
        }
    }
    if (page == null) {
        LaunchedEffect(Unit) {
            context.appContainer().diag.note("СТС WebView недоступен")
            unavailable()
        }
        return
    }
    var closed by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    val watchVideo = remember { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }
    fun fail(reason: String) {
        if (closed || lifecycle.currentState != Lifecycle.State.RESUMED) return
        closed = true
        context.appContainer().diag.note("СТС $reason")
        unavailable()
    }

    DisposableEffect(lifecycle, page) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && !closed) {
                closed = true
                page.stopLoading()
                page.loadUrl("about:blank")
                page.onPause()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            page.apply {
                isFocusable = false
                isFocusableInTouchMode = false
                keepScreenOn = true
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame) return request.url.scheme != "https"
                        return !LiveSource.CTC.acceptsUrl(request.url.toString())
                    }

                    override fun onReceivedHttpError(
                        view: WebView, request: WebResourceRequest, response: WebResourceResponse
                    ) {
                        if (ctcDocument(request.isForMainFrame, request.url.toString())) {
                            fail("HTTP ${response.statusCode}")
                        }
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (ctcDocument(request.isForMainFrame, request.url.toString())) {
                            fail("WebView ${error.errorCode}")
                        }
                    }

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        fail("Процесс WebView остановлен")
                        return true
                    }
                }
                if (watchVideo) {
                    WebViewCompat.addDocumentStartJavaScript(this, WATCH_PLAYER, setOf("https://ctc.ru"))
                    WebViewCompat.addDocumentStartJavaScript(this, START_VIDEO, setOf("https://player.mediavitrina.ru"))
                }
                loadUrl(CTC_LIVE_URL)
            }
        },
        onRelease = {
            closed = true
            it.destroy()
        }
    )
    // Пока сайт загружается, скрываем его меню и возможную страницу ошибки.
    if (!visible) Box(Modifier.fillMaxSize().background(Color.Black))
    // Плеер появляется асинхронно, иногда уже после onPageFinished.
    LaunchedEffect(page) {
        repeat(60) {
            delay(350)
            if (closed || visible) return@LaunchedEffect
            if (LiveSource.CTC.acceptsUrl(page.url.orEmpty())) {
                page.evaluateJavascript(FIT_PLAYER) { result ->
                    if (!closed && !visible && ctcCanShow(result, watchVideo)) {
                        visible = true
                        context.appContainer().diag.note(if (watchVideo) "СТС видео запущено" else "СТС плеер открыт")
                        ready()
                    }
                }
            }
        }
        delay(350)
        if (!visible) fail("Тайм-аут загрузки плеера")
    }
}
