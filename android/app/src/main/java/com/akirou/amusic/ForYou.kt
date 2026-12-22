package com.akirou.amusic

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

/** How many times each song was started (device and online), kept on the phone. Drives "Most Played". */
object PlayCounts {
    private const val KEY = "play_counts"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)
    private fun keyOf(s: Song) = if (s.vid.isNotEmpty()) "v:${s.vid}" else "d:${s.id}"
    private fun read(ctx: Context): JSONObject =
        runCatching { JSONObject(prefs(ctx).getString(KEY, "{}") ?: "{}") }.getOrDefault(JSONObject())

    fun record(ctx: Context, s: Song) {
        val online = s.uri.scheme?.startsWith("http") == true
        if (online && s.vid.isEmpty()) return // cannot be replayed later
        val o = read(ctx)
        val k = keyOf(s)
        val e = o.optJSONObject(k) ?: JSONObject()
        e.put("c", e.optInt("c") + 1)
            .put("id", s.id).put("title", s.title).put("artist", s.artist).put("album", s.album)
            .put("albumId", s.albumId).put("dur", s.durationMs).put("art", s.art).put("vid", s.vid)
        o.put(k, e)
        if (o.length() > 300) { // keep it small: drop one-off songs first
            val drop = o.keys().asSequence().toList().filter { it != k && o.getJSONObject(it).optInt("c") <= 1 }
            drop.take(o.length() - 300).forEach { o.remove(it) }
        }
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    /** Most played songs (played at least [minCount] times). Device songs come back without a uri: look them up by id. */
    fun top(ctx: Context, n: Int, minCount: Int = 2): List<Song> {
        val o = read(ctx)
        return o.keys().asSequence()
            .mapNotNull { o.optJSONObject(it) }
            .filter { it.optInt("c") >= minCount }
            .sortedByDescending { it.optInt("c") }
            .take(n)
            .mapNotNull { e ->
                runCatching {
                    Song(
                        id = e.getLong("id"),
                        title = e.getString("title"),
                        artist = e.optString("artist"),
                        album = e.optString("album"),
                        albumId = e.optLong("albumId"),
                        durationMs = e.optLong("dur"),
                        uri = Uri.EMPTY,
                        dateAdded = 0L,
                        art = e.optString("art"),
                        vid = e.optString("vid"),
                    )
                }.getOrNull()
            }
            .toList()
    }
}

/**
 * Home rows built from your taste (the artists you play and follow): new releases by them and more of what they sound like.
 * Cached on the phone and rebuilt only when older than 12 hours, so the rows do not change while you use the app.
 */
object ForYou {
    private const val NEW_KEY = "foryou_new3" // v3: followed + popular artists
    private const val TASTE_KEY = "foryou_taste"
    private const val TTL_MS = 12L * 60 * 60 * 1000
    private const val NEW_WINDOW_MS = 120L * 24 * 60 * 60 * 1000 // "new" = published in the last ~4 months

    var newReleases by mutableStateOf<List<PluginResult>>(emptyList())
        private set
    var taste by mutableStateOf<List<PluginResult>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set

    private var cacheRead = false
    private val gate = Mutex()

    fun reset() {
        newReleases = emptyList()
        taste = emptyList()
        loading = true
        cacheRead = false
    }

    private fun readCache(ctx: Context) {
        if (cacheRead) return
        cacheRead = true
        newReleases = ResultCache.read(ctx, NEW_KEY)?.second.orEmpty()
        taste = ResultCache.read(ctx, TASTE_KEY)?.second.orEmpty()
    }

    private fun mix(lists: List<List<PluginResult>>): List<PluginResult> {
        val out = ArrayList<PluginResult>()
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) lists.forEach { l -> l.getOrNull(i)?.let { out.add(it) } }
        return out.distinctBy { it.key }
    }

    /**
     * Keeps only songs YouTube says were published recently; songs without a date are dropped.
     * Each date needs a whole video page, so dates are remembered on the phone, and [found] gets the
     * list after every batch so the row can fill up while the rest is still being checked.
     */
    private suspend fun onlyRecent(ctx: Context, list: List<PluginResult>, found: (List<PluginResult>) -> Unit): List<PluginResult> = coroutineScope {
        val dates = ctx.getSharedPreferences("amusic_dates", Context.MODE_PRIVATE)
        val cutoff = System.currentTimeMillis() - NEW_WINDOW_MS
        val out = ArrayList<PluginResult>()
        for (batch in list.chunked(6)) {
            out += batch.map { r ->
                async {
                    val saved = dates.getLong(r.key, 0L)
                    val at = if (saved > 0L) saved else NewPipeResolver.publishedAt(r.key)
                        ?.also { dates.edit().putLong(r.key, it).apply() }
                    if (at != null && at >= cutoff) r else null
                }
            }.awaitAll().filterNotNull()
            if (out.isNotEmpty()) found(out.take(16))
            if (out.size >= 16) break
        }
        out.take(16)
    }

    suspend fun refresh(ctx: Context) = gate.withLock {
        build(ctx)
    }

    private suspend fun build(ctx: Context) {
        readCache(ctx)
        val prefs = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)
        val signature = AccountData.signature(ctx)
        val changed = prefs.getString("foryou_sig", null) != signature
        val savedAt = ResultCache.read(ctx, NEW_KEY)?.first ?: 0L
        val fresh = !changed && System.currentTimeMillis() - savedAt < TTL_MS
        if (taste.isNotEmpty() && fresh) {
            loading = false
            return
        }
        // newest follows first, taking turns with the artists played most
        val followed = Cloud.following.values.map { it.name }.reversed()
        val played = Cloud.tasteTop(5)
        val artists = (0 until maxOf(followed.size, played.size))
            .flatMap { listOfNotNull(followed.getOrNull(it), played.getOrNull(it)) }
            .map { cleanArtist(it) }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(6)
            .ifEmpty { OnboardingPref.genreTerms(ctx) } // nobody followed yet: build the feed from the chosen genres
        loading = true
        try {
            // New Releases looks at followed artists plus the popular ones, 15 at most
            val popular = runCatching { ArtistRepo.trending(ctx).map { it.name } }.getOrDefault(emptyList())
            val releaseArtists = (followed.take(10) + popular)
                .map { cleanArtist(it) }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
                .take(15)
            val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
            val searches = Semaphore(5)
            suspend fun newSongs(term: String, count: Int) = searches.withPermit {
                runCatching { NewPipeResolver.searchSongs("$term new song $year").take(count) }.getOrDefault(emptyList())
            }
            val (news, tastes) = coroutineScope {
                val n = releaseArtists.map { a -> async { newSongs(a, 4) } }
                val t = artists.map { a ->
                    async { runCatching { NewPipeResolver.searchSongs("$a best songs").take(5) }.getOrDefault(emptyList()) }
                }
                n.awaitAll() to t.awaitAll()
            }
            val gotAnything = news.any { it.isNotEmpty() } || tastes.any { it.isNotEmpty() }
            // the taste row needs no date checks, so show it right away
            val early = mix(tastes).take(16)
            if (early.isNotEmpty()) taste = early
            val hadNews = newReleases.isNotEmpty()
            var newList = onlyRecent(ctx, mix(news).take(60)) { if (!hadNews) newReleases = it }
            if (newList.isEmpty()) { // nothing new from those artists: try the chosen genres
                val byGenre = coroutineScope {
                    OnboardingPref.genreTerms(ctx).ifEmpty { listOf("popular") }.map { g -> async { newSongs(g, 10) } }.awaitAll()
                }
                newList = onlyRecent(ctx, mix(byGenre).take(30)) { if (!hadNews) newReleases = it }
            }
            val tasteList = mix(tastes).filter { r -> newList.none { it.key == r.key } }.take(16)
            if (gotAnything && newList.isNotEmpty()) { // an empty result is never saved, so it is retried next time
                newReleases = newList
                ResultCache.write(ctx, NEW_KEY, newList)
            }
            if (tasteList.isNotEmpty()) {
                taste = tasteList
                ResultCache.write(ctx, TASTE_KEY, tasteList)
                prefs.edit().putString("foryou_sig", signature).apply()
            }
        } finally {
            loading = false
        }
    }
}

/** Song card. The hero size is used only for New Releases, so it reads as the lead section. */
@Composable
private fun BigCard(song: Song, title: String, subtitle: String, loading: Boolean = false, hero: Boolean = false, onClick: () -> Unit) {
    val side = if (hero) 264.dp else 148.dp
    Column(Modifier.width(side).clickable(onClick = onClick)) {
        Box {
            Artwork(song, Modifier.size(side), if (hero) 24.dp else 18.dp, if (hero) 512 else 320)
            CoverPlayBadge(Modifier.align(Alignment.BottomEnd).padding(if (hero) 14.dp else 8.dp), loading, if (hero) 48.dp else 32.dp, current = NowPlayingState.matches(song.vid, song.title, song.artist))
        }
        Spacer(Modifier.height(if (hero) 12.dp else 8.dp))
        NowTitle(title, vid = song.vid, artist = song.artist, style = if (hero) AmType.section else AmType.cardTitle, bars = false)
        Text(
            subtitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = if (hero) AmType.listSub else AmType.cardSub,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OnlineSongsRow(
    vm: AppVm,
    title: String,
    items: List<PluginResult>,
    loading: Boolean,
    empty: (@Composable () -> Unit)? = null,
    hero: Boolean = false,
) {
    var status by remember { mutableStateOf("") }
    if (items.isEmpty() && !loading && empty == null) return
    Column(Modifier.padding(top = 28.dp).reveal()) {
        if (items.isNotEmpty()) {
            SectionHeader(title)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(items, key = { _, r -> r.key }) { i, r ->
                    BigCard(onlineSong(r.key, r.title, r.subtitle, "", art = r.art), r.title, cleanArtist(r.subtitle), vm.isLoadingKey(r.key), hero) {
                        status = ""
                        vm.playOnlineQueue(items, i) { status = it }
                    }
                }
            }
            if (status.isNotEmpty()) {
                Text(
                    status,
                    Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (loading) {
            SectionHeader(title)
            CardRowSkeleton(if (hero) 264.dp else 148.dp)
        } else if (empty != null) {
            SectionHeader(title)
            empty()
        }
    }
}

@Composable
fun NewReleasesRow(vm: AppVm) {
    val ctx = LocalContext.current
    val signature = AccountData.signature(ctx)
    LaunchedEffect(signature) { ForYou.refresh(ctx) }
    OnlineSongsRow(
        vm, "New Releases For You", ForYou.newReleases, ForYou.loading, hero = true,
        empty = {
            EmptyState(
                EmptyArt.Sparkle,
                "No new releases yet",
                "Play songs or follow artists and their latest releases will show up here.",
                compact = true,
            )
        },
    )
}

@Composable
fun TasteRow(vm: AppVm) {
    val ctx = LocalContext.current
    val signature = AccountData.signature(ctx)
    LaunchedEffect(signature) { ForYou.refresh(ctx) }
    OnlineSongsRow(vm, "Picked For Your Taste", ForYou.taste, ForYou.loading)
}

@Composable
fun MostPlayedRow(vm: AppVm) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    val top = remember(vm.current?.id, vm.songs) {
        PlayCounts.top(ctx, 12).mapNotNull { r ->
            if (r.id >= 0) vm.songs.firstOrNull { it.id == r.id } else r.takeIf { it.vid.isNotEmpty() }
        }
    }
    if (top.isEmpty()) return
    Column(Modifier.padding(top = 28.dp).reveal()) {
        SectionHeader("Most Played")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(top, key = { _, s -> "${s.vid}#${s.id}" }) { _, s ->
                BigCard(s, s.title, cleanArtist(s.artist), vm.isLoadingSong(s)) {
                    if (s.id >= 0) {
                        val dev = top.filter { it.id >= 0 }
                        vm.play(dev, dev.indexOfFirst { it.id == s.id }.coerceAtLeast(0))
                    } else {
                        // online song: the saved stream url has expired, so resolve it again from the video id
                        scope.launch {
                            status = "Loading ${s.title}..."
                            vm.startResolving(s.vid)
                            status = runCatching {
                                val r = NewPipeResolver.resolveAudio(s.vid, s.artist) ?: error("no stream found")
                                vm.playOnline(listOf(r))
                                ""
                            }.getOrElse { "Could not play: ${it.message}" }
                            vm.finishResolving(s.vid)
                        }
                    }
                }
            }
        }
        if (status.isNotEmpty()) {
            Text(
                status,
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
