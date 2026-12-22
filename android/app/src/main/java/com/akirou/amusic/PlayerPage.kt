package com.akirou.amusic

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One lyric line. [timeMs] is 0 for lyrics without timing. */
data class LyricLine(val timeMs: Long, val text: String)

/** Lyrics of a song; [synced] = every line has a time (LRC), so the line being sung can be highlighted. */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean)

private val CardDark = Color(0xFF16161A)

/** The colour at the very top of the player page (it fades into Charcoal further down). */
@Composable
fun coverTopColor(song: Song): Color {
    val ctx = LocalContext.current
    val hue by produceState(floatArrayOf(0f, 0f), song.id) { value = coverHue(ctx, song) }
    val c by animateColorAsState(Color.hsv(hue[0].coerceIn(0f, 360f), hue[1], 0.48f), tween(600), label = "coverTop")
    return c
}

// ---------------------------------------------------------------- artist

/** The artist's picture fading into the card, name, monthly listeners, short description and a Follow button. */
@Composable
fun PlayerArtistCard(song: Song) {
    val ctx = LocalContext.current
    val name = cleanArtist(song.artist)
    if (name.isBlank() || name == "Unknown artist") return
    val info by produceState<ArtistInfo?>(ArtistRepo.cached(name), name) {
        value = ArtistRepo.find(ctx, name) ?: value
    }
    val bio by produceState(ArtistBio.cached(name).orEmpty(), name) {
        value = withContext(Dispatchers.IO) { ArtistBio.get(ctx, name) }.ifBlank { value }
    }
    val followed = Cloud.isFollowing(name)
    val image = info?.image.orEmpty()
    val listeners = info?.subs ?: 0L
    val pill = RoundedCornerShape(50)
    Box(
        Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .height(300.dp)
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
                Brush.verticalGradient(0.1f to Color.Transparent, 0.55f to Color(0xE616161A), 0.75f to CardDark, 1f to CardDark),
            ),
        )
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (listeners > 0L) {
                        Text("${fmtCount(listeners)} monthly listeners", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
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
            if (bio.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    bio,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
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
                        NowTitle(r.title, artist = r.subtitle, color = Color.White, style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- similar songs

/** "Songs you might like": related songs, 4 rows per page, swipe sideways for the next 4. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimilarSongs(vm: AppVm, song: Song) {
    var sheet by remember { mutableStateOf<PluginResult?>(null) }
    val items by produceState<List<PluginResult>?>(null, song.id) {
        value = null
        value = runCatching {
            val seed = song.vid.ifEmpty {
                NewPipeResolver.searchSongs(Covers.cleanQuery(song)).firstOrNull()?.key.orEmpty()
            }
            if (seed.isEmpty()) emptyList() else NewPipeResolver.related(seed).filter { it.key != seed }.take(12)
        }.getOrDefault(emptyList())
    }
    val list = items
    if (list != null && list.isEmpty()) return
    Column(Modifier.padding(top = 24.dp)) {
        Text(
            "Songs you might like",
            Modifier.padding(horizontal = 24.dp),
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        if (list == null) {
            TrackRowsSkeleton(4, 76.dp)
        } else {
            val pages = list.chunked(4)
            val pager = rememberPagerState { pages.size }
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxWidth().height(76.dp * 4),
                verticalAlignment = Alignment.Top,
            ) { p ->
                Column(Modifier.fillMaxWidth()) {
                    pages[p].forEachIndexed { i, r ->
                        OnlineTrackRow(vm, r, onPlay = { vm.playOnlineQueue(list, p * 4 + i) }, onMore = { sheet = r })
                    }
                }
            }
            if (pages.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    repeat(pages.size) { d ->
                        Box(
                            Modifier
                                .padding(horizontal = 3.dp)
                                .size(if (d == pager.currentPage) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = if (d == pager.currentPage) 0.95f else 0.35f)),
                        )
                    }
                }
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
