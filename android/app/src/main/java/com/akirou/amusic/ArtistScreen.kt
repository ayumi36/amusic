package com.akirou.amusic

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Full-page artist view: big picture that fades into the background, accent Play button on the left,
 * Shuffle / Like all / Share on the right, then every song by the artist.
 */
@Composable
fun ArtistScreen(vm: AppVm, name: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val songs = remember(vm.songs, name) {
        vm.songs.filter { it.artist == name }.sortedBy { it.title.lowercase() }
    }
    val allLiked = songs.isNotEmpty() && songs.all { it.id in vm.favs }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        // hero: picture, fade into the page colour, name on top of the fade
        item {
            Box(Modifier.fillMaxWidth().height(380.dp)) {
                if (songs.isNotEmpty()) {
                    Artwork(songs.first(), Modifier.fillMaxSize(), 0.dp, 1024)
                } else {
                    Box(Modifier.fillMaxSize().background(colors.primaryContainer))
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
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
                    Text(name, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${songs.size} songs", fontSize = 14.sp, color = colors.onSurfaceVariant)
                }
            }
        }
        // actions: Play (accent) at the left, the rest at the right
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
                        .clickable(enabled = songs.isNotEmpty()) { vm.play(songs, 0) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Charcoal, modifier = Modifier.size(36.dp)) }
                Spacer(Modifier.weight(1f))
                RoundAction(Icons.Rounded.Shuffle, "Shuffle") {
                    if (songs.isNotEmpty()) vm.play(songs.shuffled(), 0)
                }
                Spacer(Modifier.width(12.dp))
                RoundAction(if (allLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like all") {
                    // like every song, or un-like them all when they are all liked already
                    songs.filter { (it.id in vm.favs) == allLiked }.forEach { vm.toggleFav(it.id) }
                }
                Spacer(Modifier.width(12.dp))
                RoundAction(Icons.Rounded.Share, "Share") {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "$name - ${songs.size} songs on Amusic")
                    ctx.startActivity(Intent.createChooser(send, "Share artist"))
                }
            }
        }
        if (songs.isEmpty()) {
            item {
                Text("No songs found", color = colors.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            }
        }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
            SongRow(s, active = vm.current?.id == s.id) { vm.play(songs, i) }
        }
    }
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp)) }
}
