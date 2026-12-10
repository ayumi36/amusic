package com.akirou.amusic

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One lyric line. [timeMs] is 0 for lyrics without timing. */
data class LyricLine(val timeMs: Long, val text: String)

/** Lyrics of a song; [synced] = every line has a time (LRC), so the line being sung can be highlighted. */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean)

private val CardDark = Color(0xFF16161A)

/** A soft colour taken from the cover, used for the Lyrics gradient and the section pill. */
@Composable
private fun coverTone(song: Song): Color {
    val ctx = LocalContext.current
    val hue by produceState(floatArrayOf(0f, 0f), song.id) { value = coverHue(ctx, song) }
    return Color.hsv(hue[0].coerceIn(0f, 360f), hue[1].coerceIn(0.25f, 0.75f), 0.85f)
}

// ---------------------------------------------------------------- lyrics

/** Lyrics list. The line being sung is bigger and bright, the others smaller and dim; it scrolls along by itself. */
@Composable
fun LyricsView(
    lyrics: Lyrics,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    userScroll: Boolean = false,
) {
    val lines = lyrics.lines
    val active = if (lyrics.synced) lines.indexOfLast { it.timeMs <= positionMs + 250 } else -1
    val state = rememberLazyListState()
    LaunchedEffect(active) { if (active >= 0) state.animateScrollToItem(active) }
    BoxWithConstraints(modifier) {
        LazyColumn(
            state = state,
            userScrollEnabled = userScroll,
            contentPadding = PaddingValues(top = if (lyrics.synced) maxHeight * 0.3f else 0.dp, bottom = maxHeight * 0.5f),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(lines) { i, line ->
                val isActive = i == active
                val size by animateFloatAsState(
                    if (isActive) (if (big) 30f else 24f) else (if (big) 20f else 17f),
                    tween(350),
                    label = "lyricSize",
                )
                val alpha by animateFloatAsState(
                    when {
                        !lyrics.synced -> 0.92f
                        isActive -> 1f
                        i < active -> 0.35f
                        else -> 0.55f
                    },
                    tween(350),
                    label = "lyricAlpha",
                )
                Text(
                    line.text.ifBlank { "\u266A" },
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = lyrics.synced) { onSeek(line.timeMs) }
                        .padding(vertical = 6.dp),
                    color = Color.White.copy(alpha = alpha),
                    fontSize = size.sp,
                    lineHeight = (size * 1.28f).sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun LyricsDialog(vm: AppVm, song: Song, lyrics: Lyrics, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(coverBrush(song))) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(song.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(cleanArtist(song.artist), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
                }
                LyricsView(
                    lyrics,
                    vm.positionMs,
                    { vm.seekTo(it) },
                    Modifier.weight(1f).fillMaxWidth(),
                    big = true,
                    userScroll = true,
                )
            }
        }
    }
}

/** The Lyrics card: gradient from the cover colour, animated lyrics and a "Show more" button for the full-screen view. */
@Composable
fun LyricsCard(vm: AppVm, song: Song) {
    val ctx = LocalContext.current
    val tone = coverTone(song)
    var full by remember { mutableStateOf(false) }
    val state by produceState<Pair<Boolean, Lyrics?>>(false to null, song.id) {
        value = false to null
        value = true to withContext(Dispatchers.IO) { Covers.lyricsFull(ctx, song) }
    }
    val (loaded, lyrics) = state
    Column(
        Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(tone.copy(alpha = 0.6f), tone.copy(alpha = 0.14f))))
            .padding(18.dp),
    ) {
        Text("Lyrics", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        when {
            !loaded -> Text("Loading lyrics...", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            lyrics == null -> Text("No lyrics found for this song", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            else -> {
                LyricsView(lyrics, vm.positionMs, { vm.seekTo(it) }, Modifier.fillMaxWidth().height(230.dp))
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .clickable { full = true }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                ) { Text("Show more", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    if (full && lyrics != null) LyricsDialog(vm, song, lyrics) { full = false }
}

// ---------------------------------------------------------------- artist

/** The artist's picture fading into the card, name, listeners and a Follow button. */
@Composable
fun PlayerArtistCard(song: Song) {
    val ctx = LocalContext.current
    val name = cleanArtist(song.artist)
    if (name.isBlank() || name == "Unknown artist") return
    val info by produceState<ArtistInfo?>(ArtistRepo.cached(name), name) {
        value = ArtistRepo.find(ctx, name) ?: value
    }
    val followed = Cloud.isFollowing(name)
    val image = info?.image.orEmpty()
    val subs = info?.subs ?: 0L
    val pill = RoundedCornerShape(50)
    Box(
        Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .height(240.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(CardDark),
    ) {
        if (image.isNotBlank()) {
            AsyncImage(model = image, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Artwork(song, Modifier.fillMaxSize(), 0.dp, 512)
        }
        // the picture fades into the dark card at the bottom
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.2f to Color.Transparent, 0.72f to Color(0xE616161A), 1f to CardDark),
            ),
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subs > 0L) {
                    Text("${fmtCount(subs)} monthly listeners", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .height(38.dp)
                    .clip(pill)
                    .then(
                        if (followed) Modifier.border(1.5.dp, Color.White, pill)
                        else Modifier.background(Color.White)
                    )
                    .clickable { Cloud.toggleFollow(info ?: ArtistInfo(name)) }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (followed) "Following" else "Follow",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (followed) Color.White else Charcoal,
                )
            }
        }
    }
}

/** "More from [artist]": other songs by the same artist as a row of covers. */
@Composable
fun MoreFromArtist(vm: AppVm, song: Song) {
    val name = cleanArtist(song.artist)
    if (name.isBlank() || name == "Unknown artist") return
    val items by produceState<List<PluginResult>?>(null, name, song.vid) {
        value = null
        value = runCatching { ArtistRepo.songs(name) }.getOrDefault(emptyList())
            .filter { it.key != song.vid }
            .take(12)
    }
    val list = items
    if (list != null && list.isEmpty()) return
    Column(Modifier.padding(top = 24.dp)) {
        Text(
            "More from $name",
            Modifier.padding(horizontal = 24.dp),
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        if (list == null) {
            CardRowSkeleton(120.dp)
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(list, key = { _, r -> r.key }) { i, r ->
                    Column(Modifier.width(120.dp).clickable { vm.playOnlineQueue(list, i) }) {
                        Artwork(r.toDisplaySong(name), Modifier.size(120.dp), 16.dp, 384)
                        Spacer(Modifier.height(6.dp))
                        Text(r.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- similar songs

/** "Songs you might like": songs related to the one that is playing, as rows with a heart and a 3-dots menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimilarSongs(vm: AppVm, song: Song) {
    val tone = coverTone(song)
    var sheet by remember { mutableStateOf<PluginResult?>(null) }
    val items by produceState<List<PluginResult>?>(null, song.id) {
        value = null
        value = runCatching {
            val seed = song.vid.ifEmpty {
                NewPipeResolver.searchSongs(Covers.cleanQuery(song)).firstOrNull()?.key.orEmpty()
            }
            if (seed.isEmpty()) emptyList() else NewPipeResolver.related(seed).filter { it.key != seed }.take(10)
        }.getOrDefault(emptyList())
    }
    val list = items
    if (list != null && list.isEmpty()) return
    Column(Modifier.padding(top = 24.dp)) {
        Box(
            Modifier
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tone.copy(alpha = 0.45f))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) { Text("Songs you might like", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(8.dp))
        if (list == null) {
            TrackRowsSkeleton(4, 76.dp)
        } else {
            list.forEachIndexed { i, r ->
                OnlineTrackRow(vm, r, onPlay = { vm.playOnlineQueue(list, i) }, onMore = { sheet = r })
            }
        }
    }
    val current = sheet
    if (current != null && list != null) {
        OnlineTrackSheet(
            vm,
            current,
            onDismiss = { sheet = null },
            onPlay = { vm.playOnlineQueue(list, list.indexOf(current).coerceAtLeast(0)) },
        )
    }
}
