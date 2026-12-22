package com.akirou.amusic

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Calendar

private const val PREVIEW_MS = 30_000L

private fun PluginResult.asSong(): Song = onlineSong(key, title, subtitle, "", art = art)

private fun AppVm.playPick(list: List<PluginResult>, r: PluginResult) {
    val ctx = getApplication<android.app.Application>()
    playOnlineQueue(list, list.indexOf(r).coerceAtLeast(0)) { toast(ctx, it) }
}

// ---------------------------------------------------------------- swipe feed

/**
 * Songs for Swipe & Discover: related to what you play, but by artists you don't already follow or play a lot,
 * and never one you have heard or already swiped past. Rebuilt after 12 hours or when few unseen songs are left.
 */
object Discover {
    private const val KEY = "discover_cache"
    private const val SEEN = "discover_seen"
    private const val TTL_MS = 12L * 60 * 60 * 1000

    var items by mutableStateOf<List<PluginResult>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set

    fun reset() {
        items = emptyList()
        loading = true
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    private fun seen(ctx: Context): List<String> = prefs(ctx).getString(SEEN, "").orEmpty().split(',').filter { it.isNotEmpty() }

    fun markSeen(ctx: Context, key: String) {
        val old = seen(ctx)
        if (key !in old) prefs(ctx).edit().putString(SEEN, (old + key).takeLast(500).joinToString(",")).apply()
    }

    suspend fun refresh(ctx: Context, isFav: (String) -> Boolean) {
        val swiped = seen(ctx).toHashSet()
        val cached = ResultCache.read(ctx, KEY)
        val unseen = cached?.second.orEmpty().filter { it.key !in swiped }
        if (unseen.size >= 6 && System.currentTimeMillis() - cached!!.first < TTL_MS) {
            items = unseen
            loading = false
            return
        }
        loading = items.isEmpty()
        try {
            val heard = Feed.history(ctx)
            val mine = (Cloud.following.values.map { it.name } + Cloud.tasteTop(20))
                .map { cleanArtist(it).lowercase() }.toHashSet()
            val seeds = heard.shuffled().take(4)
                .ifEmpty { mine.shuffled().take(3) }
                .ifEmpty { OnboardingPref.genreTerms(ctx).shuffled().take(3) }
            val lists = coroutineScope {
                seeds.map { seed ->
                    async { runCatching { NewPipeResolver.related(NewPipeResolver.searchSongs(seed).first().key) }.getOrDefault(emptyList()) }
                }.awaitAll()
            }
            val next = lists.flatten().shuffled().distinctBy { it.key }
                .filter { r ->
                    r.key !in swiped && !isFav(r.key) &&
                        cleanArtist(r.subtitle).lowercase() !in mine &&
                        heard.none { it.startsWith(r.title, ignoreCase = true) }
                }
                .distinctBy { cleanArtist(it.subtitle).lowercase() } // one song per artist
                .take(20)
            if (next.isNotEmpty()) {
                items = next
                ResultCache.write(ctx, KEY, next)
            } else {
                items = unseen // offline: keep what we have
            }
        } finally {
            loading = false
        }
    }
}

/** Three tall preview tiles on Home; tapping one opens the swipe feed on that song. */
@Composable
fun DiscoverCard(vm: AppVm) {
    val ctx = LocalContext.current
    var start by remember { mutableStateOf<Int?>(null) }
    val signature = AccountData.signature(ctx)
    LaunchedEffect(signature) { Discover.refresh(ctx) { vm.isFavOnline(YT_PLUGIN, it) } }
    val items = Discover.items
    if (items.isEmpty()) {
        if (Discover.loading) Column(Modifier.padding(top = 28.dp)) {
            SectionHeader("Swipe & Discover")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { SkeletonBox(Modifier.weight(1f).aspectRatio(0.62f), 18.dp) }
            }
        }
        return
    }
    Column(Modifier.padding(top = 28.dp)) {
        SectionHeader("Swipe & Discover") { start = 0 }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0 until 3) {
                val r = items.getOrNull(i)
                if (r == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    Box(
                        Modifier.weight(1f).aspectRatio(0.62f).clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF1A1928)).softClickable { start = i },
                    ) {
                        AsyncImage(r.art, r.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                            Text(r.title, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(cleanArtist(r.subtitle), color = Color.White.copy(alpha = 0.7f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    start?.let { page -> SwipeFeed(vm, items, page) { start = null } }
}

/** Full-screen vertical pager: each page plays a short preview of one song. */
@Composable
private fun SwipeFeed(vm: AppVm, items: List<PluginResult>, startPage: Int, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val ctx = LocalContext.current
        val pager = rememberPagerState(initialPage = startPage, pageCount = { items.size })
        val cache = remember { HashMap<String, Song>() }
        var progress by remember { mutableStateOf(0f) }
        var note by remember { mutableStateOf("") }
        var paused by remember { mutableStateOf(false) }
        var adding by remember { mutableStateOf<PluginResult?>(null) }
        // its own player, so previews never touch the queue or the listening history
        val player = remember {
            ExoPlayer.Builder(ctx).build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                    true,
                )
            }
        }
        val owner = LocalLifecycleOwner.current
        DisposableEffect(Unit) {
            if (vm.isPlaying) vm.toggle()
            val observer = LifecycleEventObserver { _, e ->
                if (e == Lifecycle.Event.ON_STOP) {
                    paused = true
                    player.pause()
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                player.release()
            }
        }

        suspend fun resolve(r: PluginResult): Song? =
            cache[r.key] ?: runCatching { NewPipeResolver.resolveAudio(r.key, r.subtitle) }.getOrNull()
                ?.also { cache[r.key] = it }

        LaunchedEffect(pager.settledPage) {
            val page = pager.settledPage
            player.stop()
            progress = 0f
            paused = false
            Discover.markSeen(ctx, items[page].key)
            note = "Loading…"
            val song = resolve(items[page])
            if (song == null) {
                note = "Preview not available"
                return@LaunchedEffect
            }
            note = ""
            // start around 40% in, where the hook usually is
            val start = if (song.durationMs > PREVIEW_MS * 2) song.durationMs * 2 / 5 else 0L
            player.setMediaItem(MediaItem.fromUri(song.uri), start)
            player.prepare()
            if (!paused) player.play()
            // get the next two ready so swiping does not lag
            for (i in page + 1..page + 2) items.getOrNull(i)?.let { resolve(it) }
            while (true) {
                val played = (player.currentPosition - start).coerceAtLeast(0L)
                progress = (played.toFloat() / PREVIEW_MS).coerceIn(0f, 1f)
                if (played >= PREVIEW_MS) player.seekTo(start)
                delay(100)
            }
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            VerticalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                val r = items[page]
                val fav = vm.isFavOnline(YT_PLUGIN, r.key)
                Box(
                    Modifier.fillMaxSize().plainClickable {
                        paused = !paused
                        if (paused) player.pause() else player.play()
                    },
                ) {
                    AsyncImage(r.art, null, Modifier.fillMaxSize(), alpha = 0.35f, contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent, Color.Black))))
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.Bottom,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Artwork(r.asSong(), Modifier.fillMaxWidth().aspectRatio(1f), 28.dp, 720)
                        Spacer(Modifier.height(28.dp))
                        Text(r.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        Text(cleanArtist(r.subtitle), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1)
                        Spacer(Modifier.height(10.dp))
                        val state = if (page != pager.settledPage) "" else if (paused) "Paused, tap to play" else note
                        Text(state, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { if (page == pager.settledPage) progress else 0f },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                            color = Accent,
                            trackColor = Color.White.copy(alpha = 0.15f),
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            RoundAction(Color.White.copy(alpha = 0.14f), { vm.toggleFavOnline(YT_PLUGIN, r) }) {
                                Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like", tint = if (fav) Accent else Color.White)
                            }
                            Row(
                                Modifier.height(54.dp).clip(CircleShape).background(Color.White)
                                    .popClickable {
                                        player.stop()
                                        vm.playPick(items, r)
                                        onClose()
                                    }
                                    .padding(horizontal = 24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black)
                                Spacer(Modifier.width(6.dp))
                                Text("Full song", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                            RoundAction(Color.White.copy(alpha = 0.14f), { adding = r }) {
                                Icon(Icons.Rounded.PlaylistAdd, "Add to playlist", tint = Color.White)
                            }
                        }
                    }
                }
            }
            Box(Modifier.padding(16.dp)) {
                RoundAction(Color.Black.copy(alpha = 0.4f), onClose) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
            }
        }
        adding?.let { r -> AddToPlaylistSheet(r) { adding = null } }
    }
}

@Composable
private fun RoundAction(color: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(50.dp).clip(CircleShape).background(color).popClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

// ---------------------------------------------------------------- Home sections

/** One wide picture card that changes every day. */
@Composable
fun SongOfTheDay(vm: AppVm) {
    val items = Feed.items
    if (items.isEmpty()) return
    val r = items[Calendar.getInstance().get(Calendar.DAY_OF_YEAR) % items.size]
    Column(Modifier.padding(top = 28.dp)) {
        SectionHeader("Song of the Day")
        Box(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(200.dp)
                .clip(RoundedCornerShape(26.dp)).softClickable { vm.playPick(items, r) },
        ) {
            AsyncImage(r.art, r.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
            Row(Modifier.align(Alignment.BottomStart).padding(18.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    NowTitle(r.title, artist = r.subtitle, color = Color.White, style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold))
                    Text(cleanArtist(r.subtitle), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1)
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(48.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.White)
                }
            }
        }
    }
}

/** Poster row with oversized rank numbers. */
@Composable
fun NumberedPicks(vm: AppVm) {
    val items = Feed.items
    if (items.size < 3) return
    Column(Modifier.padding(top = 28.dp)) {
        SectionHeader("Top Picks For You")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(items.take(8), key = { _, r -> r.key }) { i, r ->
                Box(Modifier.width(168.dp).height(150.dp).softClickable { vm.playPick(items, r) }) {
                    Artwork(r.asSong(), Modifier.align(Alignment.TopEnd).size(132.dp), 18.dp, 384)
                    Text(
                        "${i + 1}",
                        Modifier.align(Alignment.BottomStart),
                        fontSize = 96.sp,
                        lineHeight = 96.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        // the digit overlaps the cover: a soft shadow keeps it readable on light art
                        style = androidx.compose.material3.LocalTextStyle.current.copy(
                            shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 18f),
                        ),
                    )
                }
            }
        }
    }
}

/** Covers as vinyl records. */
@Composable
fun VinylRow(vm: AppVm) {
    val items = Feed.items
    val picks = items.drop(8).ifEmpty { items.reversed() }.take(10)
    if (picks.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 28.dp)) {
        SectionHeader("Spin Something New")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(picks, key = { _, r -> r.key }) { _, r ->
                Column(Modifier.width(128.dp).softClickable { vm.playPick(items, r) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(128.dp).clip(CircleShape).background(Color(0xFF141418))
                            .border(10.dp, Color(0xFF1F1F26), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Artwork(r.asSong(), Modifier.size(84.dp), 42.dp, 256)
                        Box(Modifier.size(14.dp).clip(CircleShape).background(colors.background))
                    }
                    Spacer(Modifier.height(8.dp))
                    NowTitle(r.title, artist = r.subtitle, style = AmType.cardTitle)
                    Text(cleanArtist(r.subtitle), style = AmType.cardSub, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
