package com.artem.gigatv.ui.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.artem.gigatv.data.tv.TvChannel
import com.artem.gigatv.data.tv.externalChannels
import com.artem.gigatv.data.tv.liveChannels
import com.artem.gigatv.ui.theme.CardDark
import com.artem.gigatv.ui.theme.TextMuted

internal val TvIcon = ImageVector.Builder("TV", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(2f, 3f); horizontalLineTo(22f); verticalLineTo(18f)
        horizontalLineTo(2f); close()
        moveTo(4f, 5f); verticalLineTo(16f); horizontalLineTo(20f); verticalLineTo(5f); close()
        moveTo(7f, 19f); horizontalLineTo(17f); verticalLineTo(21f); horizontalLineTo(7f); close()
    }
}.build()

private fun Context.tryOpen(url: String, target: String? = null): Boolean {
    return try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(target))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

internal fun Context.openTvPage(channel: TvChannel) {
    val id = channel.rutubeId
    if (id != null && (channel.sources.isEmpty() || channel.website == null)) {
        val link = "rutube://rutube.ru/live/video/$id/"
        if (tryOpen(link, "ru.rutube.app.tv") || tryOpen(link, "ru.rutube.app")) return
    }
    if (!tryOpen(channel.pageUrl)) {
        Toast.makeText(this, "Для этого эфира нужно приложение канала или браузер", Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun TvChannelsScreen(lastChannel: String?, onPlay: (String) -> Unit) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var lastWebsite by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = externalChannels.firstOrNull { it.pageUrl == lastWebsite }
        ?: liveChannels.firstOrNull { it.rutubeId == lastChannel } ?: liveChannels.first()
    LaunchedEffect(lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) {
            withFrameNanos { }
            focus.requestFocus()
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("TV каналы", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(7.dp).background(Color(0xFFFF5260), CircleShape))
            Spacer(Modifier.width(7.dp))
            Text("Прямой эфир", style = MaterialTheme.typography.labelLarge)
        }
        ChannelGrid(liveChannels, selected, focus) { channel ->
            lastWebsite = null
            onPlay(requireNotNull(channel.rutubeId))
        }
        Text("В приложениях и на сайтах телеканалов", style = MaterialTheme.typography.titleMedium,
            color = TextMuted, modifier = Modifier.padding(top = 6.dp))
        ChannelGrid(externalChannels, selected, focus) {
            lastWebsite = it.pageUrl
            context.openTvPage(it)
        }
    }
}

@Composable
private fun ChannelGrid(
    channels: List<TvChannel>,
    selected: TvChannel,
    focus: FocusRequester,
    onClick: (TvChannel) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / 122.dp).toInt().coerceIn(2, 6)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            channels.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { channel ->
                        ChannelTile(channel, Modifier.weight(1f).then(
                            if (channel == selected) Modifier.focusRequester(focus) else Modifier
                        )) { onClick(channel) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ChannelTile(channel: TvChannel, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var loaded by remember(channel.logoUrl) { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.height(88.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color(0xFFE8EFFF) else CardDark)
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF303F61)), contentAlignment = Alignment.Center) {
            if (!loaded) {
                Text(channel.name.take(2).uppercase(), color = Color.White,
                    fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            AsyncImage(model = channel.logoUrl, contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                onSuccess = { loaded = true }, onError = { loaded = false })
        }
        Text(channel.name, color = if (focused) CardDark else Color.White, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 4.dp))
    }
}
