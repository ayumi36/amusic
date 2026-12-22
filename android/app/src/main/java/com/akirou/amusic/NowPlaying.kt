package com.akirou.amusic

import android.content.Intent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player

/** Seek bar: track and thumb share one canvas so the thumb always sits on the end of the fill.
 *  While touched, the track gets thicker and the thumb grows (animated). */
@Composable
private fun SeekBar(progress: Float, u: Dp, onChange: (Float) -> Unit, onFinish: () -> Unit, modifier: Modifier = Modifier) {
    var pressed by remember { mutableStateOf(false) }
    val trackH by animateDpAsState(if (pressed) u * 11f else u * 5f, tween(160), label = "seekTrack")
    val thumbR by animateDpAsState(if (pressed) u * 16f else u * 8f, tween(160), label = "seekThumb")
    val onChangeNow by rememberUpdatedState(onChange)
    val onFinishNow by rememberUpdatedState(onFinish)
    Canvas(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                pressed = true
                onChangeNow((down.position.x / size.width).coerceIn(0f, 1f))
                drag(down.id) { c ->
                    onChangeNow((c.position.x / size.width).coerceIn(0f, 1f))
                    c.consume()
                }
                pressed = false
                onFinishNow()
            }
        },
    ) {
        val h = trackH.toPx()
        val cy = size.height / 2f
        val r = CornerRadius(h / 2f, h / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(0f, cy - h / 2f), Size(size.width, h), r)
        val x = size.width * progress.coerceIn(0f, 1f)
        drawRoundRect(Color.White, Offset(0f, cy - h / 2f), Size(x, h), r)
        drawCircle(Color.White, thumbR.toPx(), Offset(x, cy))
    }
}

/** Layout measured from the reference mockup (a 621 x 1390 frame). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(vm: AppVm) {
    val song = vm.current ?: return
    val ctx = LocalContext.current
    var queue by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var sleepSheet by remember { mutableStateOf(false) }
    val white = Color.White
    val dim = white.copy(alpha = 0.7f)

    val topColor = coverTopColor(song)
    // Starts with the cover colour at the top and melts into Charcoal by the end of the Lyrics card.
    val topFade = Brush.verticalGradient(
        0f to topColor,
        0.5f to androidx.compose.ui.graphics.lerp(topColor, Charcoal, 0.6f),
        1f to Charcoal,
    )

    // The whole page sits on a dark background, so everything below uses light colours.
    MaterialTheme(colorScheme = darkColorScheme(primary = Color.White), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
    CompositionLocalProvider(LocalContentColor provides Color.White) {
    BoxWithConstraints(Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Charcoal).navigationBarsPadding()) {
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
            Box(Modifier.size(u * 80f).clip(CircleShape).popClickable(onClick = onClick), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(u * size), tint = tint)
            }
        }

        @Composable
        fun Action(center: Float, icon: ImageVector, label: String, onClick: () -> Unit) {
            At(center, 140f) {
                Column(Modifier.dimClickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, label, Modifier.size(u * 46f), tint = dim)
                    Spacer(Modifier.height(v * 14f))
                    Text(label, color = dim, fontSize = font(20f), maxLines = 1)
                }
            }
        }

        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
          Column(Modifier.fillMaxWidth().background(topFade)) {
            Spacer(Modifier.height(v * 67f))
            Box(Modifier.fillMaxWidth().height(v * 64f)) {
                At(62f, 80f) { Tap(Icons.Rounded.KeyboardArrowDown, 54f) { vm.showPlayer = false } }
                Text("Now Playing", Modifier.align(Alignment.Center), color = white, fontSize = font(24f), fontWeight = FontWeight.SemiBold)
                At(559f, 80f) {
                    Tap(Icons.Rounded.MoreVert, 42f) { menu = true }
                    PlayerMenu(vm, song, menu) { menu = false }
                }
            }
            Spacer(Modifier.height(v * 45f))
            Box(Modifier.fillMaxWidth().height(v * 497f), contentAlignment = Alignment.Center) {
                Artwork(song, Modifier.width(u * 521f).fillMaxHeight(), u * 24f, 800)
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
            Spacer(Modifier.height(v * 24f))
            val dur = song.durationMs.coerceAtLeast(1L)
            var drag by remember { mutableStateOf<Float?>(null) }
            val progress = drag ?: (vm.positionMs.toFloat() / dur).coerceIn(0f, 1f)
            SeekBar(
                progress = progress,
                u = u,
                onChange = { drag = it },
                onFinish = {
                    drag?.let { vm.seekTo((it * dur).toLong()) }
                    drag = null
                },
                modifier = Modifier.fillMaxWidth().height(v * 48f).padding(horizontal = u * 50f),
            )
            Row(
                Modifier.fillMaxWidth().height(v * 28f).padding(horizontal = u * 50f),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(fmt((progress * dur).toLong()), color = dim, fontSize = font(19f))
                Text(fmt(song.durationMs), color = dim, fontSize = font(19f))
            }
            Spacer(Modifier.height(v * 22f))
            Box(Modifier.fillMaxWidth().height(v * 100f)) {
                At(76f, 80f) { Tap(Icons.Rounded.Shuffle, 52f, if (vm.shuffle) white else dim) { vm.toggleShuffle() } }
                At(181f, 80f) { Tap(Icons.Rounded.SkipPrevious, 68f) { vm.prev() } }
                At(311f, 100f) {
                    Box(
                        Modifier.size(u * 98f).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).popClickable { vm.toggle() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (vm.isLoading) {
                            DotsLoader(color = white, dot = u * 12f)
                        } else {
                            Icon(if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(u * 62f), tint = white)
                        }
                    }
                }
                At(441f, 80f) { Tap(Icons.Rounded.SkipNext, 68f) { vm.next() } }
                At(545f, 80f) {
                    val icon = if (vm.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
                    Tap(icon, 52f, if (vm.repeat != Player.REPEAT_MODE_OFF) white else dim) { vm.cycleRepeat() }
                }
            }
            Spacer(Modifier.height(v * 40f))
            // Queue (bottom sheet) and the sleep timer (bottom sheet, icon turns on while a timer runs); Share + Download are in the 3-dots menu.
            Box(Modifier.fillMaxWidth().height(v * 90f)) {
                At(76f, 80f) { Tap(Icons.Rounded.QueueMusic, 52f, dim) { queue = true } }
                At(545f, 80f) { Tap(Icons.Rounded.Timer, 50f, if (SleepTimer.active) Accent else dim) { sleepSheet = true } }
            }
            Spacer(Modifier.height(v * 30f))
            LyricsCard(vm, song)
            Spacer(Modifier.height(28.dp))
          }
            Spacer(Modifier.height(20.dp))
            PlayerArtistCard(song)
            MoreFromArtist(vm, song)
            SimilarSongs(vm, song)
            Spacer(Modifier.height(48.dp))
        }
        if (queue) QueueSheet(vm) { queue = false }
        if (sleepSheet) SleepTimerSheet(vm) { sleepSheet = false }
    }
    }
    }
}

internal fun shareSong(ctx: android.content.Context, song: Song) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "${song.title} - ${cleanArtist(song.artist)}")
    ctx.startActivity(Intent.createChooser(send, "Share song"))
}

/** The queue as a bottom sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(vm: AppVm, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Color(0xFF16161A), contentColor = Color.White) {
        Text("Queue", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth().height(480.dp).padding(horizontal = 12.dp)) { QueueList(vm) }
    }
}
