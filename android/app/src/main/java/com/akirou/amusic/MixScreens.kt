package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Full page behind the Home hero card. kind = "daily" (Your Daily Mix) or "discover" (Discover Music).
 * Both are a glass header with Play / Shuffle, then sections of music.
 */
@Composable
fun MixScreen(
    vm: AppVm,
    kind: String,
    onBack: () -> Unit,
    goArtist: (String) -> Unit,
    goMood: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val daily = kind == "daily"

    // same pick as the Home card: random songs of the day, the same all day
    val dayKey = remember { System.currentTimeMillis() / 86_400_000L }
    val mix = remember(vm.songs, dayKey) { vm.songs.shuffled(kotlin.random.Random(dayKey)).take(30) }

    var trending by remember { mutableStateOf<List<PluginResult>>(emptyList()) }
    var trendingDone by remember { mutableStateOf(false) }
    if (!daily) {
        LaunchedEffect(Unit) {
            trending = runCatching { NewPipeResolver.searchSongs("trending songs") }.getOrDefault(emptyList()).take(10)
            trendingDone = true
        }
    }
    val trendArtists by produceState<List<ArtistInfo>>(emptyList()) {
        value = if (daily) emptyList() else runCatching { ArtistRepo.trending(ctx) }.getOrDefault(emptyList())
    }

    fun play(shuffle: Boolean) {
        if (daily) {
            if (mix.isNotEmpty()) vm.play(if (shuffle) mix.shuffled() else mix, 0)
        } else if (trending.isNotEmpty()) {
            vm.playOnlineQueue(if (shuffle) trending.shuffled() else trending, 0)
        }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp + LocalNavInset.current)) {
        item {
            Box(Modifier.fillMaxWidth()) {
                CoverBackdrop(if (daily) (mix.firstOrNull() ?: vm.current) else vm.current)
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp)) {
                    Box(
                        Modifier.size(42.dp).glassOnMedia(CircleShape).popClickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, "Back", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(48.dp))
                    Text(
                        if (daily) "Your Daily Mix" else "Discover",
                        color = Color.White,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (daily) "${mix.size} songs, fresh every day" else "Trending songs, artists and moods",
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Accent)
                                .popClickable { play(false) }
                                .padding(start = 16.dp, end = 22.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = PlayerAccent, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play", color = PlayerAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            Modifier
                                .glassOnMedia(RoundedCornerShape(50))
                                .popClickable { play(true) }
                                .padding(start = 16.dp, end = 22.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        if (daily) {
            item { MixTitle("Today's mix") }
            itemsIndexed(mix, key = { _, s -> "mix#${s.id}" }) { i, s ->
                SongRow(s, vm.current?.id == s.id, vm) { vm.play(mix, i) }
            }
            item { Spacer(Modifier.height(20.dp)) }
            item { FeedSection(vm, goArtist) }
            item { MostPlayedRow(vm) }
            item { TasteRow(vm) }
        } else {
            item { MixTitle("Trending now") }
            if (!trendingDone) {
                item { TrackRowsSkeleton() }
            } else {
                itemsIndexed(trending, key = { _, r -> "tr#${r.key}" }) { i, r ->
                    TrackRow(
                        title = r.title,
                        subtitle = r.subtitle,
                        onClick = { vm.playOnlineQueue(trending, i) },
                        leading = { UrlArt(r.art) },
                    )
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
            item { NewReleasesRow(vm) }
            if (trendArtists.isNotEmpty()) {
                item {
                    Column(Modifier.padding(bottom = 20.dp)) {
                        MixTitle("Trending artists")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(trendArtists, key = { _, a -> a.id }) { _, a ->
                                TrendingCard(a) { goArtist(a.name) }
                            }
                        }
                    }
                }
            }
            item { FeedSection(vm, goArtist) }
            item { MostPlayedRow(vm) }
        }
        item {
            Column(Modifier.padding(top = 8.dp)) {
                MixTitle("Browse by mood")
                MoodGrid { goMood(it.id) }
            }
        }
    }
}

@Composable
private fun MixTitle(text: String) {
    Text(
        text,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
    )
}
