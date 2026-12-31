package com.artem.gigatv.data.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.artem.gigatv.appContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@Composable
fun LiveRemoteControls(
    title: String,
    playing: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val server = LocalContext.current.appContainer().remote
    val scope = rememberCoroutineScope()
    val dispatch by rememberUpdatedState<(String) -> Unit> { command ->
        when (command) {
            "play" -> onPlay()
            "pause" -> onPause()
            "toggle" -> if (playing) onPause() else onPlay()
            "previous" -> onPrevious()
            "next" -> onNext()
            else -> Unit
        }
    }
    val session = remember(server, title) {
        LiveRemoteSession(server, title, scope) { dispatch(it) }
    }
    DisposableEffect(session) {
        server.playerSession = session
        onDispose { session.close() }
    }
    LaunchedEffect(session, playing) { session.publish(playing) }
}

internal class LiveRemoteSession(
    private val server: RemoteControlServer,
    private val title: String,
    private val mainScope: CoroutineScope,
    private val dispatch: (String) -> Unit
) : RemoteCommandTarget {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun handle(text: String) {
        val cmd = runCatching { json.decodeFromString(RemoteCommand.serializer(), text).cmd }
            .getOrNull() ?: return
        if (cmd !in LIVE_COMMANDS) return
        // Сообщение приходит из сокета. К моменту обработки на главном потоке
        // уже мог открыться другой канал или экран фильма.
        mainScope.launch {
            if (server.playerSession === this@LiveRemoteSession) dispatch(cmd)
        }
    }

    fun publish(playing: Boolean) {
        if (server.playerSession !== this) return
        val state = RemoteState(active = true, title = title, live = true, playing = playing)
        server.broadcast(json.encodeToString(RemoteState.serializer(), state))
    }

    fun close() {
        if (server.playerSession !== this) return
        server.playerSession = null
        server.broadcast("""{"active":false}""")
    }

    private companion object {
        val LIVE_COMMANDS = setOf("play", "pause", "toggle", "previous", "next")
    }
}
