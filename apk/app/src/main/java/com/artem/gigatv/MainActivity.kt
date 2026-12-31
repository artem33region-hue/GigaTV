package com.artem.gigatv

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import com.artem.gigatv.ui.update.AppUpdates
import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import com.artem.gigatv.data.DeepLink
import com.artem.gigatv.data.PlayRequest
import com.artem.gigatv.data.catalog.CatalogMovie
import com.artem.gigatv.data.playlist.PlaylistItem
import com.artem.gigatv.data.tv.liveChannels
import com.artem.gigatv.ui.tv.LIVE_ROUTE
import com.artem.gigatv.ui.tv.railSelection
import com.artem.gigatv.ui.tv.LiveTvScreen
import com.artem.gigatv.ui.tv.TvChannelsScreen
import com.artem.gigatv.ui.tv.TvIcon
import com.artem.gigatv.ui.categories.CategoriesScreen
import com.artem.gigatv.ui.details.CatalogDetailsScreen
import com.artem.gigatv.ui.details.LocalDetailsScreen
import com.artem.gigatv.ui.details.TorrentSearchSpec
import com.artem.gigatv.ui.favorites.FavoritesScreen
import com.artem.gigatv.ui.home.HomeScreen
import com.artem.gigatv.ui.player.PlayerScreen
import com.artem.gigatv.ui.releases.ReleasesScreen
import com.artem.gigatv.ui.search.SearchScreen
import com.artem.gigatv.ui.settings.SettingsScreen
import com.artem.gigatv.ui.sources.SourcesScreen
import com.artem.gigatv.ui.torrents.TorrentsScreen
import com.artem.gigatv.ui.torrents.ResumeTorrentScreen
import com.artem.gigatv.data.torrserve.torrentStreamHash
import com.artem.gigatv.ui.theme.KinoTheme

class MainActivity : ComponentActivity() {

    /** Полезная нагрузка ссылки gigatv://play/… — ждёт, пока навигация будет готова. */
    private val pendingPlay = mutableStateOf<String?>(null)

    /** Запрос из системного поиска телевизора. */
    private val pendingQuery = mutableStateOf<String?>(null)

    private fun readPlayLink(intent: Intent?): String? {
        val uri = intent?.data ?: return null
        if (uri.scheme != "gigatv" || uri.host != "play") return null
        return uri.lastPathSegment?.takeIf { it.isNotBlank() }
    }

    private fun readQuery(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEARCH &&
            intent?.action != "com.google.android.gms.actions.SEARCH_ACTION"
        ) return null
        return intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // launchMode=singleTask: повторный переход приходит сюда, а не в onCreate.
        readPlayLink(intent)?.let { pendingPlay.value = it }
        readQuery(intent)?.let { pendingQuery.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // singleTask хранит исходный intent в задаче: без проверки пересоздание
        // (смерть процесса, смена конфигурации) заново открывало бы плеер/поиск.
        if (savedInstanceState == null) {
            pendingPlay.value = readPlayLink(intent)
            pendingQuery.value = readQuery(intent)
        }
        setContent {
            KinoTheme {
                // tv-material берёт цвет текста из LocalContentColor, а тот по
                // умолчанию чёрный. Компоненты-Surface (Card, Button) задают его
                // сами, но заголовки вне них иначе рисуются чёрным по чёрному.
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onBackground
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        AppNav(pendingPlay, pendingQuery)
                    }
                }
            }
        }
    }
}

private fun NavHostController.openMovie(source: String, id: Int, series: Boolean) {
    navigate("movie/$source/$id?s=${if (series) 1 else 0}")
}

private fun NavHostController.openLocal(item: PlaylistItem) {
    navigate(
        "local/" + DeepLink.encode(
            DeepLink.json.encodeToString(PlaylistItem.serializer(), item)
        )
    )
}

private fun NavHostController.openPlayer(item: PlaylistItem) {
    openPlayer(item.url, item.title, item.poster)
}

private fun NavHostController.openPlayer(url: String, title: String, poster: String? = null) {
    navigate("player/" + DeepLink.encodePlay(PlayRequest(url, title, poster)))
}

private data class MenuEntry(val route: String, val label: String, val icon: ImageVector)

private val MENU = listOf(
    MenuEntry("home", "Главная", Icons.Default.Home),
    MenuEntry("search", "Поиск", Icons.Default.Search),
    MenuEntry("categories", "Категории", Icons.AutoMirrored.Filled.List),
    MenuEntry("tv", "TV каналы", TvIcon),
    MenuEntry("favorites", "Избранное", Icons.Default.Favorite),
    MenuEntry("torrents", "Торренты", Icons.Default.Share),
    MenuEntry("sources", "Источники", Icons.Default.PlayArrow),
    MenuEntry("settings", "Настройки", Icons.Default.Settings)
)

/** Ширина свёрнутой полосы меню — на неё сдвигается контент, чтобы не уезжать под неё. */
private val RAIL_WIDTH = 64.dp

/**
 * Ширина пункта в развёрнутом меню.
 *
 * Свои строки вместо `NavigationDrawerItem`: тот жёстко берёт ширину из
 * `ExpandedDrawerItemWidth` (около 268dp), а попытка задать её модификатором
 * ломает разметку — панель остаётся широкой, а подписи пропадают.
 */
private val MENU_ITEM_WIDTH = 190.dp
private val MENU_ROW_HEIGHT = 48.dp

@Composable
private fun MenuRow(
    entry: MenuEntry,
    expanded: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> MaterialTheme.colorScheme.onSurface
        selected -> MaterialTheme.colorScheme.surfaceVariant
        else -> Color.Transparent
    }
    val fg = when {
        focused -> MaterialTheme.colorScheme.surface
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .width(if (expanded) MENU_ITEM_WIDTH else MENU_ROW_HEIGHT)
            .height(MENU_ROW_HEIGHT)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(MENU_ROW_HEIGHT / 2))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(entry.icon, contentDescription = entry.label, tint = fg)
        if (expanded) {
            Text(
                entry.label,
                color = fg,
                maxLines = 1,
                style = MaterialTheme.typography.titleSmall
            )
        }
    }
}

@Composable
fun AppNav(
    pendingPlay: MutableState<String?> = remember { mutableStateOf(null) },
    pendingQuery: MutableState<String?> = remember { mutableStateOf(null) }
) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val access = context.appContainer().remote.access
    val pairing by access.pending.collectAsState()
    pairing?.let { request ->
        LaunchedEffect(request) {
            kotlinx.coroutines.delay(60_000)
            access.resolve(request, false)
        }
        DisposableEffect(request) {
            val dialog = android.app.AlertDialog.Builder(context)
                .setTitle("Подключить телефонный пульт?")
                .setMessage("Устройство ${request.host} запрашивает управление телевизором. Разрешите, если вы сейчас подключаете свой телефон.")
                .setPositiveButton("Разрешить") { _, _ -> access.resolve(request, true) }
                .setNegativeButton("Отклонить") { _, _ -> access.resolve(request, false) }
                .setOnCancelListener { access.resolve(request, false) }
                .create()
            dialog.show()
            onDispose { dialog.dismiss() }
        }
    }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route?.substringBefore('?') ?: "home"
    val topLevel = MENU.any { it.route == route }
    var liveFullscreen by remember(backStack) { mutableStateOf(false) }
    val selectedSection = railSelection(route, topLevel, liveFullscreen)
    val showRail = selectedSection != null
    val updateScope = rememberCoroutineScope()
    val repository = context.appContainer().updates
    val updates = remember(repository) {
        AppUpdates(updateScope, repository::check, repository::download)
    }
    // У Activity с singleTask композиция переживает возврат из лаунчера.
    // Следим за Activity вне NavHost, чтобы смена разделов не запускала проверку.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { updates.requestCheck(manually = false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val canPrompt = lifecycle == Lifecycle.State.RESUMED && topLevel && pairing == null &&
        pendingPlay.value == null && pendingQuery.value == null && backStack != null
    LaunchedEffect(updates.report) {
        val message = updates.report ?: return@LaunchedEffect
        if (route != "home" && route != "settings" && !updates.downloading) {
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    if (canPrompt) updates.available?.let { info ->
        DisposableEffect(info) {
            val dialog = android.app.AlertDialog.Builder(context)
                .setTitle("Доступно обновление GigaTV ${info.versionName.ifBlank { info.versionCode.toString() }}")
                .setMessage(info.notes.ifBlank { "Скачать и установить новую версию?" })
                .setNegativeButton("Позже") { _, _ -> updates.dismiss() }
                .setPositiveButton("Обновить") { _, _ -> updates.install() }
                .setOnCancelListener { updates.dismiss() }
                .create()
            dialog.show()
            onDispose { dialog.dismiss() }
        }
    }

    // Пришли из карточки на домашнем экране — сразу открываем плеер.
    LaunchedEffect(pendingPlay.value) {
        pendingPlay.value?.let { payload ->
            pendingPlay.value = null
            if (DeepLink.decodePlay(payload) != null) nav.navigate("player/$payload")
        }
    }

    // Пришли из системного поиска — открываем экран поиска с готовым запросом.
    LaunchedEffect(pendingQuery.value) {
        pendingQuery.value?.let { q ->
            pendingQuery.value = null
            nav.navigate("search?q=" + Uri.encode(q))
        }
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)

    val currentEntryFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    var contentHasFocus by remember { mutableStateOf(false) }
    var focusTransfer by remember { mutableStateOf(false) }
    var menuSelection by remember { mutableStateOf(0) }
    var lastChannel by rememberSaveable { mutableStateOf<String?>(null) }

    // Во время анимации в NavHost есть и старый экран. Его фокус исчезает
    // при удалении экрана, и тогда Android TV снова раскрывает меню.
    LaunchedEffect(backStack, menuSelection) {
        val entry = backStack
        if (!showRail || entry == null) {
            focusTransfer = false
            return@LaunchedEffect
        }
        focusTransfer = true
        drawerState.setValue(DrawerValue.Closed)
        entry.lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
        // При возврате из фильма NavHost удаляет старый экран в следующей
        // композиции. До её применения contentHasFocus ещё относится к фильму.
        repeat(2) { withFrameNanos { } }
        if (!contentHasFocus) contentFocus.requestFocus()
        focusTransfer = false
    }

    fun goTo(dest: String) {
        focusTransfer = true
        menuSelection++
        drawerState.setValue(DrawerValue.Closed)
        if (route == dest) return
        // При выборе раздела из эфира сохраняем в стеке список каналов.
        // Иначе повторное открытие раздела восстановит и запустит плеер.
        if (route == LIVE_ROUTE) {
            nav.popBackStack()
            if (dest == "tv") return
        }
        nav.navigate(dest) {
            // Внутри поиска «Назад» из карточки возвращает запрос. При смене
            // раздела через меню старую строку и позицию списка не восстанавливаем.
            popUpTo("home") { saveState = route != "search" }
            launchSingleTop = true
            restoreState = dest != "search"
        }
    }

    // Меню раскрывается фокусом: стрелка влево на крайнем левом элементе экрана
    // уводит фокус в полосу меню, и она разворачивается. Отдельная кнопка не нужна.
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { drawerValue ->
            if (showRail) {
                // Состояние меню читаем здесь, а не в теле AppNav: иначе открытие
                // перекомпонует весь NavHost вместе с рядами постеров, и анимация
                // проседает до ~117 мс на кадр вместо 8 мс.
                LaunchedEffect(drawerValue, route) {
                    if (drawerValue == DrawerValue.Open && !focusTransfer && !contentHasFocus) {
                        runCatching { currentEntryFocus.requestFocus() }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxHeight().background(MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = maxHeight)
                            .padding(vertical = 24.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
                    ) {
                        MENU.forEach { entry ->
                            val isCurrent = selectedSection == entry.route
                            MenuRow(
                                entry = entry,
                                expanded = drawerValue == DrawerValue.Open,
                                selected = isCurrent,
                                modifier = if (isCurrent) {
                                    Modifier.focusRequester(currentEntryFocus)
                                } else {
                                    Modifier
                                },
                                onClick = { goTo(entry.route) }
                            )
                        }
                    }
                }
            }
        }
    ) {
        NavHost(
            navController = nav,
            startDestination = "home",
            modifier = Modifier
                .fillMaxSize()
                // У списка и эфира один отступ даже во время перехода NavHost.
                .padding(start = if (showRail) RAIL_WIDTH else 0.dp)
                // focusGroup: requestFocus на контейнере передаёт фокус первому
                // элементу контента.
                .focusRequester(contentFocus)
                .onFocusChanged { contentHasFocus = it.hasFocus }
                .focusGroup()
        ) {
            composable("home") {
                HomeScreen(
                    updates = updates,
                    onOpenMovie = { m: CatalogMovie -> nav.openMovie(m.source, m.id, m.isSeries) },
                    onOpenLocal = { item -> nav.openLocal(item) },
                    onResume = { url, title, poster -> nav.openPlayer(url, title, poster) },
                    onOpenFavorites = { goTo("favorites") }
                )
            }
            composable("search?q={q}") { entry ->
                SearchScreen(
                    onOpenMenu = { currentEntryFocus.requestFocus() },
                    onOpenMovie = { m: CatalogMovie -> nav.openMovie(m.source, m.id, m.isSeries) },
                    onOpenLocal = { item -> nav.openLocal(item) },
                    initialQuery = entry.arguments?.getString("q").orEmpty()
                )
            }
            composable("categories") {
                CategoriesScreen(
                    onOpenMovie = { m: CatalogMovie -> nav.openMovie(m.source, m.id, m.isSeries) }
                )
            }
            // Плеер получает RESUMED только после окончания перехода. При открытии
            // эфира сразу отдаём ему экран, без ожидания исчезновения сетки.
            composable(
                "tv",
                exitTransition = { if (targetState.destination.route == LIVE_ROUTE) ExitTransition.None else null },
                popEnterTransition = { if (initialState.destination.route == LIVE_ROUTE) EnterTransition.None else null }
            ) { entry ->
                TvChannelsScreen(lastChannel, onPlay = { id ->
                    if (nav.currentBackStackEntry == entry && entry.lifecycle.currentState == Lifecycle.State.RESUMED) {
                        lastChannel = id
                        nav.navigate("live/$id") { launchSingleTop = true }
                    }
                })
            }
            composable(
                LIVE_ROUTE,
                enterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None }
            ) { entry ->
                val id = entry.arguments?.getString("id")
                val channel = liveChannels.firstOrNull { it.rutubeId == id }
                if (channel == null) {
                    LaunchedEffect(entry) { nav.popBackStack() }
                } else {
                    LiveTvScreen(
                        initial = channel,
                        fullscreen = liveFullscreen,
                        toggleFullscreen = { liveFullscreen = !liveFullscreen },
                        onChannelChange = { lastChannel = it.rutubeId },
                        onBack = {
                            if (nav.currentBackStackEntry == entry) nav.popBackStack()
                        }
                    )
                }
            }
            composable("favorites") {
                FavoritesScreen(
                    onOpenMovie = { source, id, series -> nav.openMovie(source, id, series) },
                    onOpenLocal = { item -> nav.openLocal(item) }
                )
            }
            composable("torrents") {
                TorrentsScreen(onPlay = { url, title -> nav.openPlayer(url, title) })
            }
            composable("sources") { SourcesScreen() }
            composable("settings") { SettingsScreen(updates) }

            composable("movie/{source}/{id}?s={s}") { entry ->
                val source = entry.arguments?.getString("source") ?: return@composable
                val id = entry.arguments?.getString("id")?.toIntOrNull() ?: return@composable
                val series = entry.arguments?.getString("s") == "1"
                CatalogDetailsScreen(
                    source = source,
                    movieId = id,
                    series = series,
                    onPlay = { item -> nav.openPlayer(item) },
                    onOpenReleases = { spec ->
                        nav.navigate(
                            "releases/" + DeepLink.encode(
                                DeepLink.json.encodeToString(TorrentSearchSpec.serializer(), spec)
                            )
                        )
                    }
                )
            }
            composable("releases/{data}") { entry ->
                val data = entry.arguments?.getString("data") ?: return@composable
                val spec = runCatching {
                    DeepLink.json.decodeFromString(TorrentSearchSpec.serializer(), DeepLink.decode(data))
                }.getOrNull() ?: return@composable
                ReleasesScreen(spec = spec, onPlay = { nav.openPlayer(it) })
            }
            composable("local/{data}") { entry ->
                val data = entry.arguments?.getString("data") ?: return@composable
                val item = runCatching {
                    DeepLink.json.decodeFromString(PlaylistItem.serializer(), DeepLink.decode(data))
                }.getOrNull() ?: return@composable
                LocalDetailsScreen(item = item, onPlay = { nav.openPlayer(it) })
            }
            composable("torrent-files/{data}") { entry ->
                val data = entry.arguments?.getString("data") ?: return@composable
                val request = DeepLink.decodePlay(data) ?: return@composable
                ResumeTorrentScreen(request, onBack = { nav.popBackStack() },
                    onPlay = { nav.openPlayer(it) })
            }
            composable("player/{data}") { entry ->
                val data = entry.arguments?.getString("data") ?: return@composable
                val request = DeepLink.decodePlay(data) ?: return@composable
                PlayerScreen(url = request.url, title = request.title, poster = request.poster,
                    onBack = {
                        if (nav.currentBackStackEntry == entry) {
                            val previous = nav.previousBackStackEntry?.destination?.route
                            val hasFiles = previous == "releases/{data}" || previous == "torrents" ||
                                previous == "torrent-files/{data}"
                            if (!hasFiles && torrentStreamHash(request.url) != null) {
                                nav.navigate("torrent-files/$data") {
                                    popUpTo(entry.destination.id) { inclusive = true }
                                }
                            } else if (!nav.popBackStack()) nav.navigate("home")
                        }
                    })
            }
        }

        // Back при открытом меню закрывает меню, а не всё приложение.
        // Строго после NavHost: OnBackPressedDispatcher отдаёт приоритет
        // последнему зарегистрированному колбэку, иначе на любом экране,
        // кроме главного, Back уводил бы на «Главную» вместо закрытия меню.
        BackHandler(enabled = showRail && drawerState.currentValue == DrawerValue.Open) {
            drawerState.setValue(DrawerValue.Closed)
            runCatching { contentFocus.requestFocus() }
        }
    }
}
