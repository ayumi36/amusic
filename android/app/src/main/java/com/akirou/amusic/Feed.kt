package com.akirou.amusic

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/** Plugin id YouTube Music results are saved under in Favourites. */
const val YT_PLUGIN = "youtube-music"

/** Small on-phone cache for lists of online songs (feed, mood pages), so they open instantly and do not change by themselves. */
object ResultCache {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    /** (saved at, songs) or null. */
    fun read(ctx: Context, key: String): Pair<Long, List<PluginResult>>? {
        val raw = prefs(ctx).getString(key, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val arr = o.getJSONArray("items")
            val list = (0 until arr.length()).map {
                val r = arr.getJSONObject(it)
                PluginResult(
                    r.getString("title"),
                    r.optString("subtitle"),
                    r.getString("key"),
                    r.optString("album"),
                    r.optString("art"),
                    r.optLong("dur"),
                )
            }
            o.getLong("t") to list
        }.getOrNull()
    }

    fun write(ctx: Context, key: String, items: List<PluginResult>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("title", it.title).put("subtitle", it.subtitle).put("key", it.key)
                    .put("album", it.album).put("art", it.art).put("dur", it.durationSec),
            )
        }
        prefs(ctx).edit()
            .putString(key, JSONObject().put("t", System.currentTimeMillis()).put("items", arr).toString())
            .apply()
    }
}

/**
 * Listening history (kept on device) and the "Based on your listening" feed built from it and from your taste
 * (the artists you play most). The feed is cached on the phone and only rebuilt when it is older than 12 hours,
 * so it does not change while you use the app.
 */
object Feed {
    private const val KEY = "feed_cache"
    private const val TTL_MS = 12L * 60 * 60 * 1000

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun history(ctx: Context): List<String> {
        val a = JSONArray(prefs(ctx).getString("history", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }

    fun record(ctx: Context, song: Song) {
        val entry = "${song.title} ${song.artist}"
        val old = history(ctx)
        if (old.firstOrNull() == entry) return
        val next = (listOf(entry) + (old - entry)).take(30)
        prefs(ctx).edit().putString("history", JSONArray(next).toString()).apply()
    }

    var items by mutableStateOf<List<PluginResult>>(emptyList())
        private set

    private var cacheRead = false

    /** Shows the saved feed right away. */
    fun readCache(ctx: Context) {
        if (cacheRead) return
        cacheRead = true
        items = ResultCache.read(ctx, KEY)?.second.orEmpty()
    }

    /** Rebuilds the feed only when there is none yet or the saved one is older than 12 hours. */
    suspend fun refresh(ctx: Context) {
        readCache(ctx)
        val cached = ResultCache.read(ctx, KEY)
        val fresh = cached != null && System.currentTimeMillis() - cached.first < TTL_MS
        if (items.isNotEmpty() && fresh) return

        val heard = history(ctx)
        val artists = Cloud.tasteTop(4)
        if (heard.isEmpty() && artists.isEmpty()) return

        val lists = coroutineScope {
            val related = heard.take(2).map { seed ->
                async {
                    runCatching {
                        NewPipeResolver.related(NewPipeResolver.searchSongs(seed).first().key).take(10)
                    }.getOrDefault(emptyList())
                }
            }
            val byArtist = artists.map { a ->
                async { runCatching { NewPipeResolver.searchSongs(a).take(8) }.getOrDefault(emptyList()) }
            }
            (related + byArtist).awaitAll()
        }

        // round-robin so every seed and artist shows up near the top
        val mixed = ArrayList<PluginResult>()
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) lists.forEach { l -> l.getOrNull(i)?.let { mixed.add(it) } }

        val next = mixed.distinctBy { it.key }
            .filter { r -> heard.none { it.startsWith(r.title, ignoreCase = true) } }
            .take(20)
        if (next.isEmpty()) return // offline: keep what we have
        items = next
        ResultCache.write(ctx, KEY, next)
    }
}

/** One online song row: artwork, title, artist, heart and a 3-dots menu on the right. */
@Composable
fun OnlineTrackRow(vm: AppVm, r: PluginResult, onPlay: () -> Unit, onMore: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fav = vm.isFavOnline(YT_PLUGIN, r.key)
    Row(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .rippleClickable(onClick = onPlay)
            .padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(onlineSong(r.key, r.title, r.subtitle, "", art = r.art), Modifier.size(52.dp), 12.dp, 160)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                r.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                cleanArtist(r.subtitle),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
            )
        }
        IconButton(onClick = { vm.toggleFavOnline(YT_PLUGIN, r) }) {
            Icon(
                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (fav) "Remove from Favourites" else "Add to Favourites",
                tint = if (fav) colors.primary else colors.onSurfaceVariant,
            )
        }
        IconButton(onClick = onMore) {
            Icon(Icons.Rounded.MoreVert, "More", tint = colors.onSurfaceVariant)
        }
    }
}

/** The 3-dots menu of an online song: play, favourite, go to artist. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineTrackSheet(
    vm: AppVm,
    r: PluginResult,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    goArtist: ((String) -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val fav = vm.isFavOnline(YT_PLUGIN, r.key)
    val artist = cleanArtist(r.subtitle)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        ListItem(
            headlineContent = { Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(artist, maxLines = 1) },
            leadingContent = {
                Artwork(onlineSong(r.key, r.title, r.subtitle, "", art = r.art), Modifier.size(52.dp), 12.dp, 160)
            },
        )
        Spacer(Modifier.height(8.dp))
        ListItem(
            headlineContent = { Text("Play") },
            leadingContent = { Icon(Icons.Rounded.PlayArrow, null) },
            modifier = Modifier.rippleClickable { onDismiss(); onPlay() },
        )
        ListItem(
            headlineContent = { Text(if (fav) "Remove from Favourites" else "Add to Favourites") },
            leadingContent = {
                Icon(
                    if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    null,
                    tint = if (fav) colors.primary else LocalContentColor.current,
                )
            },
            modifier = Modifier.rippleClickable { vm.toggleFavOnline(YT_PLUGIN, r); onDismiss() },
        )
        if (goArtist != null && artist.isNotBlank()) {
            ListItem(
                headlineContent = { Text("Go to $artist") },
                leadingContent = { Icon(Icons.Rounded.Person, null) },
                modifier = Modifier.rippleClickable { onDismiss(); goArtist(artist) },
            )
        }
        if (onRemove != null) {
            ListItem(
                headlineContent = { Text("Remove from playlist") },
                leadingContent = { Icon(Icons.Rounded.Delete, null) },
                modifier = Modifier.rippleClickable { onDismiss(); onRemove() },
            )
        }
        Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
}

/** Heart + 3-dots for an online song row (leave the heart out when the row already has its own). */
@Composable
fun OnlineSongActions(
    vm: AppVm,
    r: PluginResult,
    onPlay: () -> Unit,
    goArtist: ((String) -> Unit)? = null,
    pluginId: String = YT_PLUGIN,
    heart: Boolean = true,
    onRemove: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    var sheet by remember { mutableStateOf(false) }
    val fav = vm.isFavOnline(pluginId, r.key)
    if (heart) {
        IconButton(onClick = { vm.toggleFavOnline(pluginId, r) }) {
            Icon(
                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (fav) "Remove from Favourites" else "Add to Favourites",
                tint = if (fav) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
    IconButton(onClick = { sheet = true }) {
        Icon(Icons.Rounded.MoreVert, "More", tint = colors.onSurfaceVariant)
    }
    if (sheet) OnlineTrackSheet(vm, r, { sheet = false }, onPlay, goArtist, onRemove)
}

/** Heart + 3-dots for a song that is on the phone. */
@Composable
fun LocalSongActions(
    vm: AppVm,
    song: Song,
    onPlay: () -> Unit,
    goArtist: ((String) -> Unit)? = null,
    heart: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    var sheet by remember { mutableStateOf(false) }
    val fav = song.id in vm.favs
    if (heart) {
        IconButton(onClick = { vm.toggleFav(song.id) }) {
            Icon(
                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (fav) "Remove from Favourites" else "Add to Favourites",
                tint = if (fav) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
    IconButton(onClick = { sheet = true }) {
        Icon(Icons.Rounded.MoreVert, "More", tint = colors.onSurfaceVariant)
    }
    if (sheet) LocalSongSheet(vm, song, { sheet = false }, onPlay, goArtist)
}

/** The 3-dots menu of a song on the phone: play, favourite, share, go to artist. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalSongSheet(
    vm: AppVm,
    song: Song,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    goArtist: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val fav = song.id in vm.favs
    val artist = cleanArtist(song.artist)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        ListItem(
            headlineContent = { Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(artist, maxLines = 1) },
            leadingContent = { Artwork(song, Modifier.size(52.dp), 12.dp, 160) },
        )
        Spacer(Modifier.height(8.dp))
        ListItem(
            headlineContent = { Text("Play") },
            leadingContent = { Icon(Icons.Rounded.PlayArrow, null) },
            modifier = Modifier.rippleClickable { onDismiss(); onPlay() },
        )
        ListItem(
            headlineContent = { Text(if (fav) "Remove from Favourites" else "Add to Favourites") },
            leadingContent = {
                Icon(
                    if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    null,
                    tint = if (fav) colors.primary else LocalContentColor.current,
                )
            },
            modifier = Modifier.rippleClickable { vm.toggleFav(song.id); onDismiss() },
        )
        ListItem(
            headlineContent = { Text("Share") },
            leadingContent = { Icon(Icons.Rounded.Share, null) },
            modifier = Modifier.rippleClickable {
                onDismiss()
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, "${song.title} - ${song.artist}")
                ctx.startActivity(android.content.Intent.createChooser(send, "Share song"))
            },
        )
        if (goArtist != null && artist.isNotBlank()) {
            ListItem(
                headlineContent = { Text("Go to $artist") },
                leadingContent = { Icon(Icons.Rounded.Person, null) },
                modifier = Modifier.rippleClickable { onDismiss(); goArtist(artist) },
            )
        }
        Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
}

@Composable
fun FeedSection(vm: AppVm, goArtist: ((String) -> Unit)? = null) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<PluginResult?>(null) }

    LaunchedEffect(Unit) { Feed.readCache(ctx) }
    // Rebuilt only when stale (12 h) or while still empty; it never reshuffles while you listen.
    val empty = Feed.items.isEmpty()
    LaunchedEffect(empty, if (empty) vm.current?.id else null) {
        loading = true
        Feed.refresh(ctx)
        loading = false
    }

    val items = Feed.items
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(
            "Based on your listening",
            Modifier.padding(horizontal = 20.dp),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        when {
            items.isNotEmpty() -> {
                val pages = items.chunked(4)
                val pager = rememberPagerState(pageCount = { pages.size })
                HorizontalPager(
                    state = pager,
                    contentPadding = PaddingValues(0.dp),
                    pageSpacing = 0.dp,
                    modifier = Modifier.fillMaxWidth().height(304.dp), // 4 rows of 76 dp
                ) { p ->
                    Column(Modifier.fillMaxWidth()) {
                        pages[p].forEach { r ->
                            OnlineTrackRow(
                                vm,
                                r,
                                onPlay = {
                                    status = ""
                                    vm.playOnlineQueue(items, items.indexOf(r).coerceAtLeast(0)) { status = it }
                                },
                                onMore = { sheet = r },
                            )
                        }
                    }
                }
            }
            loading -> TrackRowsSkeleton(4, 76.dp)
            else -> EmptyState(
                EmptyArt.Sparkle,
                "Your feed is empty",
                "Play a few songs and we will build a feed from what you like.",
                compact = true,
            )
        }
        if (status.isNotEmpty()) {
            Text(status, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
    }

    sheet?.let { r ->
        OnlineTrackSheet(
            vm,
            r,
            onDismiss = { sheet = null },
            onPlay = {
                status = ""
                vm.playOnlineQueue(items, items.indexOf(r).coerceAtLeast(0)) { status = it }
            },
            goArtist = goArtist,
        )
    }
}
