package com.akirou.amusic

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")

/**
 * Full-page artist view: the artist's picture fading into the background, accent Play button, Follow,
 * Shuffle / Like all / Share, then every song by the artist: the ones on this phone first,
 * then the rest of their songs from YouTube Music.
 */
@Composable
fun ArtistScreen(vm: AppVm, name: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val deviceSongs = remember(vm.songs, name) {
        vm.songs.filter { it.artist == name }.sortedBy { it.title.lowercase() }
    }
    val info by produceState<ArtistInfo?>(ArtistRepo.cached(name), name) {
        value = ArtistRepo.find(ctx, name) ?: value
    }
    var found by remember(name) { mutableStateOf<List<PluginResult>>(emptyList()) }
    var loading by remember(name) { mutableStateOf(true) }
    var status by remember(name) { mutableStateOf("") }
    LaunchedEffect(name) {
        loading = true
        found = runCatching { ArtistRepo.songs(name) }.getOrDefault(emptyList())
        loading = false
        Cloud.event("artist_open", mapOf("artist" to name))
    }
    // online songs that are not already on the phone
    val onlineSongs = remember(found, deviceSongs) {
        val have = deviceSongs.map { norm(it.title) }.toSet()
        found.filter { norm(it.title) !in have }
    }
    val total = deviceSongs.size + onlineSongs.size
    val allLiked = deviceSongs.isNotEmpty() && deviceSongs.all { it.id in vm.favs }
    val followed = Cloud.isFollowing(name)
    val image = info?.image.orEmpty()
    val subs = info?.subs ?: 0L
    val subtitle = when {
        subs > 0L -> "${fmtCount(subs)} monthly listeners"
        loading && total == 0 -> "Loading..."
        else -> "$total ${if (total == 1) "song" else "songs"}"
    }

    fun playAll(shuffled: Boolean) {
        if (deviceSongs.isNotEmpty()) {
            vm.play(if (shuffled) deviceSongs.shuffled() else deviceSongs, 0)
        } else if (onlineSongs.isNotEmpty()) {
            vm.playOnlineQueue(if (shuffled) onlineSongs.shuffled() else onlineSongs, 0) { status = it }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp + LocalNavInset.current)) {
        // hero: picture, fade into the page colour, name on top of the fade
        item {
            Box(Modifier.fillMaxWidth().height(380.dp)) {
                when {
                    image.isNotBlank() -> AsyncImage(
                        model = image,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    deviceSongs.isNotEmpty() -> Artwork(deviceSongs.first(), Modifier.fillMaxSize(), 0.dp, 1024)
                    else -> Box(Modifier.fillMaxSize().background(colors.primaryContainer))
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.4f to Color.Transparent, 1f to colors.background)
                    ),
                )
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 12.dp, top = 8.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.4f))
                        .popClickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.ChevronLeft, "Back", tint = Color.White) }
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
                    Text(name, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, fontSize = 14.sp, color = colors.onSurfaceVariant)
                }
            }
        }
        // actions: Play (accent) + Follow at the left, the rest at the right
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(Accent)
                        .popClickable(enabled = total > 0) { playAll(false) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Charcoal, modifier = Modifier.size(36.dp)) }
                Spacer(Modifier.width(10.dp))
                val pill = RoundedCornerShape(50)
                Box(
                    Modifier
                        .height(40.dp)
                        .clip(pill)
                        .then(
                            if (followed) Modifier.border(1.5.dp, colors.onBackground, pill)
                            else Modifier.background(colors.onBackground)
                        )
                        .clickable { Cloud.toggleFollow(info ?: ArtistInfo(name)) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (followed) "Following" else "Follow",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (followed) colors.onBackground else colors.background,
                    )
                }
                Spacer(Modifier.weight(1f))
                RoundAction(Icons.Rounded.Shuffle, "Shuffle") { playAll(true) }
                Spacer(Modifier.width(10.dp))
                RoundAction(if (allLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like all") {
                    // like every song on the phone, or un-like them all when they are all liked already
                    deviceSongs.filter { (it.id in vm.favs) == allLiked }.forEach { vm.toggleFav(it.id) }
                }
                Spacer(Modifier.width(10.dp))
                RoundAction(Icons.Rounded.Share, "Share") {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "$name - $total songs on Amusic")
                    ctx.startActivity(Intent.createChooser(send, "Share artist"))
                }
            }
        }
        if (loading) {
            item { TrackRowsSkeleton(5, 72.dp) }
        }
        if (status.isNotEmpty()) {
            item { Text(status, fontSize = 12.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
        }
        if (!loading && total == 0) {
            item {
                EmptyState(
                    EmptyArt.Artist,
                    "No songs found",
                    "We could not find any songs for this artist. Check your connection and try again.",
                    modifier = Modifier.fillParentMaxHeight(0.6f),
                )
            }
        }
        // on this phone
        itemsIndexed(deviceSongs, key = { _, s -> "d${s.id}" }) { i, s ->
            SongRow(s, active = vm.current?.id == s.id, vm = vm) { vm.play(deviceSongs, i) }
        }
        // the rest of their songs, from YouTube Music
        if (onlineSongs.isNotEmpty()) {
            if (deviceSongs.isNotEmpty()) {
                item {
                    Text(
                        "More from ${name}",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
            }
            itemsIndexed(onlineSongs, key = { _, r -> "o${r.key}" }) { i, r ->
                SongRow(r.toDisplaySong(name), active = vm.current?.vid == r.key, vm = vm, online = r) {
                    status = ""
                    vm.playOnlineQueue(onlineSongs, i) { status = it }
                }
            }
        }
    }
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .popClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp)) }
}
