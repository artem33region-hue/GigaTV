package com.artem.gigatv.ui.releases

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.serialization.json.Json
import com.artem.gigatv.ui.torrents.VideoFileBrowser
import com.artem.gigatv.ui.torrents.playbackTitle
import com.artem.gigatv.ui.torrents.saveTorrentSearch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.artem.gigatv.appContainer
import com.artem.gigatv.data.jacred.JacredRepository
import com.artem.gigatv.data.jacred.JacredTorrent
import com.artem.gigatv.data.playlist.PlaylistItem
import com.artem.gigatv.data.torrserve.TorrFile
import com.artem.gigatv.data.torrserve.TorrServeRepository
import com.artem.gigatv.data.torrserve.TorrTorrent
import com.artem.gigatv.data.torrserve.VIDEO_EXTENSIONS
import com.artem.gigatv.ui.components.AppButton
import com.artem.gigatv.ui.details.TorrentSearchSpec
import com.artem.gigatv.ui.theme.TextMuted
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class Sort(val label: String) {
    SEEDS("По сидам"), SIZE("По размеру"), DATE("По дате")
}

// Живёт вместе с записью NavHost, в том числе пока открыт плеер.
// Список с длинными magnet-ссылками не попадает в Bundle.
internal class ReleasesViewModel : ViewModel() {
    var results by mutableStateOf<JacredRepository.Results?>(null)
        private set
    var lastOpened: String? = null

    suspend fun load(repository: JacredRepository, spec: TorrentSearchSpec, returning: Boolean) {
        if (returning && results != null) return
        val response = repository.search(spec.title, spec.year, spec.series, preferSaved = returning)
        val previous = results
        results = if (response.releases.isEmpty() && previous != null && previous.releases.isNotEmpty()) {
            previous.copy(saved = true, error = response.error)
        } else response
    }
}

@Composable
internal fun rememberSelectedTorrent() = rememberSaveable(stateSaver = Saver<TorrTorrent?, String>(
    save = { t -> t?.let { Json.encodeToString(TorrTorrent.serializer(), it) } },
    restore = { Json.decodeFromString(TorrTorrent.serializer(), it) }
)) { mutableStateOf<TorrTorrent?>(null) }

private fun TorrTorrent.videos() = file_stats.orEmpty()
    .filter { it.ext in VIDEO_EXTENSIONS }
    .sortedByDescending { it.length }

/**
 * Отдельный экран раздач: поиск в JacRed, фильтры по качеству и озвучке,
 * сортировка. Выбор раздачи добавляет её в TorrServe и открывает список файлов.
 */
@Composable
fun ReleasesScreen(
    spec: TorrentSearchSpec,
    onPlay: (PlaylistItem) -> Unit,
    selected: MutableState<TorrTorrent?> = rememberSelectedTorrent(),
    initialFileId: Int? = null
) {
    val context = LocalContext.current
    val container = context.appContainer()
    val scope = rememberCoroutineScope()

    val model: ReleasesViewModel = viewModel()
    val results = model.results
    val all = results?.releases.orEmpty()
    var showFiles by rememberSaveable { mutableStateOf(selected.value != null) }
    val chosen = selected.value
    val listState = rememberLazyListState()
    var loading by remember { mutableStateOf(results == null) }
    var status by remember { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(Sort.SEEDS) }
    var quality by rememberSaveable { mutableStateOf<Int?>(null) }
    var voice by rememberSaveable { mutableStateOf<String?>(null) }
    var openJob by remember { mutableStateOf<Job?>(null) }

    fun play(torrent: TorrTorrent, file: TorrFile) {
        scope.launch {
            val url = container.torrserve.streamUrl(torrent.hash, file)
            onPlay(
                PlaylistItem(
                    title = playbackTitle(spec.title, file),
                    url = url,
                    poster = spec.poster
                )
            )
        }
    }

    fun open(release: JacredTorrent) {
        // Клик по другой раздаче отменяет прежнюю: иначе обе добавляются в
        // TorrServe и первая успевшая уводит в плеер не тем фильмом.
        openJob?.cancel()
        openJob = scope.launch {
            status = "Открываем раздачу в TorrServe…"
            val torrent = when (val r = container.torrserve.add(release.magnet)) {
                is TorrServeRepository.AddResult.Ready -> r.torrent
                TorrServeRepository.AddResult.ServerUnavailable -> {
                    status = "TorrServe не ответил. Проверьте сервер на экране «Торренты»."
                    return@launch
                }
                TorrServeRepository.AddResult.NoMetadata -> {
                    status = "За минуту не пришёл список файлов — нет живых пиров " +
                        "либо недоступны трекеры. Возьмите раздачу с бо́льшим числом сидов."
                    return@launch
                }
            }
            status = null
            if (torrent.file_stats.orEmpty().none { it.ext in VIDEO_EXTENSIONS }) {
                status = "В раздаче нет видеофайлов."
            } else {
                context.saveTorrentSearch(torrent.hash, spec)
                model.lastOpened = release.magnet
                selected.value = torrent
                showFiles = true
            }
        }
    }

    // Начинаем поиск только при переходе к списку. Пока открыты файлы, уже начатый
    // запрос может завершиться, чтобы быстрые переходы туда и обратно не дублировали его.
    var request by remember { mutableStateOf(if (showFiles) -1 else 0) }
    fun backToReleases() {
        showFiles = false
        if (request < 0) request = 0
    }
    LaunchedEffect(request) {
        if (request < 0) return@LaunchedEffect
        val returning = request == 0 && chosen != null
        loading = !returning || model.results == null
        model.load(container.jacred, spec, returning)
        val updated = model.results?.releases.orEmpty()
        if (updated.none { it.quality == quality }) quality = null
        if (updated.none { voice in it.voices }) voice = null
        loading = false
    }

    BackHandler(enabled = showFiles) { backToReleases() }
    if (showFiles && chosen != null) {
        val videos = remember(chosen) { chosen.videos() }
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize().padding(48.dp)
        ) {
            Text(chosen.displayName, style = MaterialTheme.typography.headlineSmall)
            AppButton(onClick = { backToReleases() }) { Text("Назад к раздачам") }
            if (videos.isEmpty()) Text("В раздаче нет видеофайлов.")
            else VideoFileBrowser(videos, chosen.hash,
                onPlay = { play(chosen, it) },
                modifier = Modifier.weight(1f), initialFileId = initialFileId)
        }
        return
    }

    // Набор качеств и озвучек для фильтров — из того, что реально нашлось.
    val qualities = remember(all) { all.map { it.quality }.filter { it > 0 }.distinct().sortedDescending() }
    val voices = remember(all) { all.flatMap { it.voices }.distinct().sorted() }

    val shown = remember(all, sort, quality, voice) {
        all.asSequence()
            .filter { quality == null || it.quality == quality }
            .filter { voice == null || it.voices.contains(voice) }
            .sortedWith(
                when (sort) {
                    Sort.SEEDS -> compareByDescending { it.sid }
                    Sort.SIZE -> compareByDescending { it.size }
                    Sort.DATE -> compareByDescending { it.createTime }
                }
            )
            .toList()
    }

    // После выхода из файлов ОК сразу открывает выбранную раздачу.
    val returnFocus = remember { FocusRequester() }
    val target = remember(shown) {
        shown.firstOrNull { it.magnet == model.lastOpened }?.magnet ?: shown.firstOrNull()?.magnet
    }
    var restoreFocus by remember { mutableStateOf(chosen != null) }
    LaunchedEffect(loading, target) {
        if (!restoreFocus || loading) return@LaunchedEffect
        restoreFocus = false
        withFrameNanos { }
        if (listState.layoutInfo.visibleItemsInfo.any { it.key == (target ?: "current") }) {
            returnFocus.requestFocus()
        }
    }

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "title") {
            Text("Раздачи: ${spec.title}", style = MaterialTheme.typography.headlineMedium)
        }

        if (all.isNotEmpty()) item(key = "sort") {
            ChipRow("Сортировка", Sort.entries.map { it.label }, sort.label) { label ->
                sort = Sort.entries.first { it.label == label }
            }
        }

        if (qualities.isNotEmpty()) {
            item(key = "quality") {
                ChipRow(
                    "Качество",
                    listOf("Все") + qualities.map { "${it}p" },
                    quality?.let { "${it}p" } ?: "Все"
                ) { label ->
                    quality = if (label == "Все") null else label.removeSuffix("p").toIntOrNull()
                }
            }
        }

        if (voices.isNotEmpty()) {
            item(key = "voice") {
                ChipRow("Озвучка", listOf("Все") + voices, voice ?: "Все") { label ->
                    voice = if (label == "Все") null else label
                }
            }
        }

        if (chosen != null && all.isEmpty()) {
            item(key = "current") {
                AppButton(onClick = { showFiles = true }, modifier = Modifier.focusRequester(returnFocus)) {
                    Column {
                        Text("Открыть файлы текущей раздачи")
                        Text(chosen.displayName, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        status?.let { item(key = "status") { Text(it, color = TextMuted) } }
        if (!loading && results?.error != null && (chosen == null || request > 0)) {
            item(key = "error") { Text(results.error, color = TextMuted) }
        }
        item(key = "refresh") {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!loading) {
                    AppButton(onClick = {
                        openJob?.cancel()
                        status = null
                        request++
                    }) {
                        Text(if (all.isEmpty()) "Повторить поиск" else "Обновить")
                    }
                }
                val message = when {
                    loading -> "Ищем в JacRed…"
                    all.isNotEmpty() -> (if (results?.saved == true) "Сохранённый список · " else "") +
                        "Показано ${shown.size} из ${all.size}"
                    chosen != null -> "Другие раздачи пока недоступны"
                    results?.error == null -> "Раздачи не найдены"
                    else -> null
                }
                if (message != null) Text(message, color = TextMuted)
            }
        }
        items(shown, key = { it.magnet }) { release ->
            AppButton(onClick = { open(release) }, modifier =
                if (release.magnet == target) Modifier.focusRequester(returnFocus) else Modifier
            ) {
                Column {
                    Text(release.title, maxLines = 2)
                    Text(release.summary, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }
    }
}

/** Горизонтальный ряд чипов-переключателей с подписью слева. */
@Composable
private fun ChipRow(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = TextMuted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options, key = { it }) { option ->
                Chip(text = option, selected = option == selected) { onSelect(option) }
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> MaterialTheme.colorScheme.onSurface
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        focused -> MaterialTheme.colorScheme.surface
        selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Text(
        text = text,
        color = fg,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
