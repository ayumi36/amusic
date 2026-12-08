package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

/** Layout measured from the reference mockup (a 621 x 1390 frame). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(vm: AppVm) {
    val song = vm.current ?: return
    val ctx = LocalContext.current
    var panel by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val white = Color.White
    val dim = white.copy(alpha = 0.7f)

    BoxWithConstraints(Modifier.fillMaxSize().background(coverBrush(song)).navigationBarsPadding()) {
        val u: Dp = maxWidth / 621f
        val v: Dp = minOf(u, maxHeight / 1390f)
        val density = LocalDensity.current
        fun font(ref: Float) = with(density) { (u * ref).toSp() }

        @Composable
        fun At(center: Float, width: Float, content: @Composable () -> Unit) {
            Box(
                Modifier.offset(x = u * (center - width / 2)).width(u * width).fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) { content() }
        }

        @Composable
        fun Tap(icon: ImageVector, size: Float, tint: Color = white, onClick: () -> Unit) {
            Box(Modifier.size(u * 80f).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(u * size), tint = tint)
            }
        }

        @Composable
        fun Action(center: Float, icon: ImageVector, label: String, onClick: () -> Unit) {
            At(center, 140f) {
                Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, label, Modifier.size(u * 46f), tint = dim)
                    Spacer(Modifier.height(v * 14f))
                    Text(label, color = dim, fontSize = font(20f), maxLines = 1)
                }
            }
        }

        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(v * 67f))
            Box(Modifier.fillMaxWidth().height(v * 64f)) {
                At(62f, 80f) { Tap(Icons.Rounded.ArrowBackIosNew, 30f) { vm.showPlayer = false } }
                Text("Now Playing", Modifier.align(Alignment.Center), color = white, fontSize = font(31f), fontWeight = FontWeight.SemiBold)
                At(559f, 80f) {
                    Tap(Icons.Rounded.MoreVert, 42f) { menu = true }
                    PlayerMenu(vm, song, menu) { menu = false }
                }
            }
            Spacer(Modifier.height(v * 45f))
            Box(Modifier.fillMaxWidth().height(v * 497f), contentAlignment = Alignment.Center) {
                val box = Modifier.width(u * 521f).fillMaxHeight()
                when (panel) {
                    "queue" -> Box(box) { QueueList(vm) }
                    "lyrics" -> Box(box) { LyricsPanel(song) }
                    else -> Artwork(song, box, u * 24f, 800)
                }
            }
            Spacer(Modifier.height(v * 53f))
            Row(
                Modifier.fillMaxWidth().height(v * 94f).padding(start = u * 50f, end = u * 33f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = white, fontSize = font(38f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist.removeSuffix(" - Topic"), color = dim, fontSize = font(25f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val fav = song.id in vm.favs
                Tap(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, 46f) { vm.toggleFav(song.id) }
            }
            Spacer(Modifier.height(v * 28f))
            val dur = song.durationMs.coerceAtLeast(1L)
            var drag by remember { mutableStateOf<Float?>(null) }
            val progress = drag ?: (vm.positionMs.toFloat() / dur).coerceIn(0f, 1f)
            Slider(
                value = progress,
                onValueChange = { drag = it },
                onValueChangeFinished = {
                    drag?.let { vm.seekTo((it * dur).toLong()) }
                    drag = null
                },
                modifier = Modifier.fillMaxWidth().height(v * 40f).padding(horizontal = u * 43f),
                thumb = { Box(Modifier.size(u * 14f).clip(CircleShape).background(white)) },
                track = {
                    Box(Modifier.fillMaxWidth().padding(horizontal = u * 7f).height(u * 5f).background(white.copy(alpha = 0.22f))) {
                        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(white))
                    }
                },
            )
            Row(
                Modifier.fillMaxWidth().height(v * 28f).padding(horizontal = u * 50f),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(fmt((progress * dur).toLong()), color = dim, fontSize = font(19f))
                Text(fmt(song.durationMs), color = dim, fontSize = font(19f))
            }
            Spacer(Modifier.height(v * 26f))
            Box(Modifier.fillMaxWidth().height(v * 100f)) {
                At(76f, 80f) { Tap(Icons.Rounded.Shuffle, 52f, if (vm.shuffle) white else dim) { vm.toggleShuffle() } }
                At(181f, 80f) { Tap(Icons.Rounded.SkipPrevious, 68f) { vm.prev() } }
                At(311f, 100f) {
                    Box(
                        Modifier.size(u * 98f).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable { vm.toggle() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(u * 62f), tint = white)
                    }
                }
                At(441f, 80f) { Tap(Icons.Rounded.SkipNext, 68f) { vm.next() } }
                At(545f, 80f) {
                    val icon = if (vm.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
                    Tap(icon, 52f, if (vm.repeat != Player.REPEAT_MODE_OFF) white else dim) { vm.cycleRepeat() }
                }
            }
            Spacer(Modifier.height(v * 103f))
            Box(Modifier.fillMaxWidth().height(v * 100f)) {
                Action(85f, Icons.Outlined.Article, "Lyrics") { panel = if (panel == "lyrics") "" else "lyrics" }
                Action(233f, Icons.Rounded.QueueMusic, "Queue") { panel = if (panel == "queue") "" else "queue" }
                Action(385f, Icons.Outlined.DownloadForOffline, "Download") { downloadSong(ctx, song) }
                Action(536f, Icons.Rounded.MoreHoriz, "More") { menu = true }
            }
        }
    }
}
