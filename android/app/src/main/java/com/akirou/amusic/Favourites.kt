package com.akirou.amusic

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Spotify-style list row: square art, two text lines, trailing actions. */
@Composable
internal fun TrackRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    vid: String = "",
    leading: @Composable () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().rippleClickable(onClick = onClick).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            NowTitle(title, vid = vid, artist = subtitle, style = LocalTextStyle.current.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), accent = true)
            Text(subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
internal fun UrlArt(url: String) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(colors.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val bmp by produceState<Bitmap?>(null, url) {
            value = if (url.isBlank()) null else Covers.fromUrl(ctx, url, 160)
        }
        bmp?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } ?: Icon(Icons.Rounded.MusicNote, null, tint = colors.onPrimaryContainer)
    }
}

/** The page behind the Home "Favourites" card. */
@Composable
fun FavouritesScreen(vm: AppVm, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val local = vm.songs.filter { it.id in vm.favs }
    val online = vm.favOnline
    var loadingKey by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val shownLocal = local.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    val shownOnline = online.filter { it.result.title.contains(query, true) || it.result.subtitle.contains(query, true) }

    fun playOnlineFav(f: FavOnline) {
        if (loadingKey != null) return
        val plugin = Plugins.all.firstOrNull { it.id == f.pluginId } ?: return
        scope.launch {
            loadingKey = f.pluginId + f.result.key
            val list = runCatching { plugin.tracks(f.result) }.getOrDefault(emptyList())
            loadingKey = null
            message = if (list.isEmpty()) "Nothing playable here" else ""
            if (list.isNotEmpty()) vm.playOnline(list)
        }
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader("Favourites", onBack, query, { query = it })
        if (local.isNotEmpty() && query.isEmpty()) {
            Button(
                onClick = { vm.play(local, 0) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text("Play")
            }
        }
        if (message.isNotEmpty()) {
            Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = colors.onSurfaceVariant)
        }
        if (local.isEmpty() && online.isEmpty()) {
            EmptyState(
                EmptyArt.Heart,
                "No favourites yet",
                "Tap the heart on a song in Search or Now Playing and it will show up here.",
            )
        } else if (shownLocal.isEmpty() && shownOnline.isEmpty()) {
            EmptyState(EmptyArt.Search, "No matches", "Nothing in Favourites matches \"$query\".")
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(shownLocal, key = { _, s -> s.id }) { _, s ->
                val i = local.indexOf(s)
                TrackRow(
                    title = s.title,
                    subtitle = "Song \u2022 ${s.artist}",
                    onClick = { vm.play(local, i) },
                    leading = { Artwork(s, Modifier.size(56.dp), 6.dp, 160) },
                ) {
                    IconButton(onClick = { vm.toggleFav(s.id) }) {
                        Icon(Icons.Rounded.Favorite, "Remove from Favourites", tint = colors.primary)
                    }
                    LocalSongActions(vm, s, onPlay = { vm.play(local, i) }, heart = false)
                }
            }
            items(shownOnline, key = { it.pluginId + it.result.key }) { f ->
                TrackRow(
                    title = f.result.title,
                    subtitle = listOf("Song", f.result.subtitle).filter { it.isNotBlank() }.joinToString(" \u2022 "),
                    onClick = { playOnlineFav(f) },
                    leading = { UrlArt(f.result.art) },
                    vid = if (f.pluginId == YT_PLUGIN) f.result.key else "",
                ) {
                    if (loadingKey == f.pluginId + f.result.key) {
                        DotsLoader(Modifier.padding(end = 12.dp))
                    }
                    IconButton(onClick = { vm.toggleFavOnline(f.pluginId, f.result) }) {
                        Icon(Icons.Rounded.Favorite, "Remove from Favourites", tint = colors.primary)
                    }
                    OnlineSongActions(vm, f.result, onPlay = { playOnlineFav(f) }, pluginId = f.pluginId, heart = false)
                }
            }
        }
    }
}
