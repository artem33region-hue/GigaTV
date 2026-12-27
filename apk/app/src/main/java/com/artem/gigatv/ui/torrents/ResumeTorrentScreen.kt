package com.artem.gigatv.ui.torrents

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.artem.gigatv.appContainer
import com.artem.gigatv.data.PlayRequest
import com.artem.gigatv.data.playlist.PlaylistItem
import com.artem.gigatv.data.torrserve.torrentStreamHash
import com.artem.gigatv.ui.components.AppButton
import com.artem.gigatv.ui.releases.ReleasesScreen
import com.artem.gigatv.ui.releases.rememberSelectedTorrent

@Composable
fun ResumeTorrentScreen(request: PlayRequest, onBack: () -> Unit, onPlay: (PlaylistItem) -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer()
    val selected = rememberSelectedTorrent()
    var loading by remember { mutableStateOf(true) }
    var retry by remember { mutableStateOf(0) }
    LaunchedEffect(request.url, retry) {
        loading = true
        if (selected.value == null) selected.value = container.torrserve.torrentForStream(request.url)
        loading = false
    }
    val current = selected.value
    if (current != null) {
        val spec = remember(current.hash) { context.torrentSearch(current, request.poster) }
        ReleasesScreen(
            spec = spec, onPlay = onPlay, selected = selected,
            initialFileId = if (current.hash == torrentStreamHash(request.url)) {
                Uri.parse(request.url).getQueryParameter("index")?.toIntOrNull()
            } else null
        )
        return
    }
    Column(Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppButton(onClick = onBack) { Text("← Назад") }
        if (loading) Text("Загружаем файлы раздачи…")
        else {
            Text("Не удалось получить раздачу. Проверьте TorrServe: раздача могла быть удалена с сервера.")
            AppButton(onClick = { retry++ }) { Text("Повторить") }
        }
    }
}
