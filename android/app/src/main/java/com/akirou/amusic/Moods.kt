package com.akirou.amusic

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class Mood(
    val id: String,
    val icon: ImageVector,
    val title: String,
    val blurb: String,
    /** Main search: the "Popular" songs row and the cover pool. */
    val query: String,
    /** Second search: the "New" songs row. */
    val query2: String,
    /** Fallback colours until a cover has been loaded. */
    val top: Color,
    val bottom: Color,
)

val MoodList = listOf(
    Mood("relax", Icons.Rounded.Spa, "Relax", "Calm and unwind", "relaxing chill songs", "new chill relaxing songs 2026", Color(0xFF2F7A63), Color(0xFF123A2E)),
    Mood("study", Icons.Rounded.MenuBook, "Study", "Focus and flow", "study focus lofi", "new lofi study beats", Color(0xFF3F62B5), Color(0xFF16284F)),
    Mood("workout", Icons.Rounded.FitnessCenter, "Workout", "Pump it up", "workout gym songs", "new gym workout songs 2026", Color(0xFFC24E31), Color(0xFF501C11)),
    Mood("travel", Icons.Rounded.Flight, "Travel", "Road trip mix", "road trip songs", "new road trip songs 2026", Color(0xFF2F86B5), Color(0xFF113649)),
    Mood("sad", Icons.Rounded.Cloud, "Sad", "Feel it out", "sad songs", "new sad songs 2026", Color(0xFF5B6896), Color(0xFF1E2439)),
    Mood("romance", Icons.Rounded.Favorite, "Romance", "For the heart", "romantic songs", "new love songs 2026", Color(0xFFB04A78), Color(0xFF481830)),
)

/** Songs of a mood page: saved on the phone for 24 h so the page opens instantly and stays the same. */
object MoodRepo {
    private const val TTL_MS = 24L * 60 * 60 * 1000
    private val mem = HashMap<String, List<PluginResult>>()

    /** "Popular" songs of the mood. */
    suspend fun songs(ctx: Context, m: Mood): List<PluginResult> = load(ctx, "mood_${m.id}", m.query)

    /** "New" songs of the mood (a second search). */
    suspend fun fresh(ctx: Context, m: Mood): List<PluginResult> = load(ctx, "mood2_${m.id}", m.query2)

    private suspend fun load(ctx: Context, key: String, query: String): List<PluginResult> {
        mem[key]?.let { return it }
        val cached = ResultCache.read(ctx, key)
        if (cached != null && cached.second.isNotEmpty() && System.currentTimeMillis() - cached.first < TTL_MS) {
            mem[key] = cached.second
            return cached.second
        }
        val fresh = runCatching { NewPipeResolver.searchSongs(query) }.getOrNull()
        if (!fresh.isNullOrEmpty()) {
            val list = fresh.distinctBy { it.key }.take(30)
            mem[key] = list
            ResultCache.write(ctx, key, list)
            return list
        }
        return cached?.second.orEmpty() // offline: an older saved list is better than nothing
    }
}

/** Cover pictures of each mood's songs: the tiles and the mood page rotate through them. */
object MoodCovers {
    val urls = mutableStateMapOf<String, List<String>>()
    private val lock = Mutex()

    private val slots = Semaphore(4)
    private val perCard = HashMap<String, Mutex>()
    private const val COVER_TTL_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * One cover for a card that is not on Home (the onboarding genres). A few load at once,
     * and the picked address is remembered for a week so the next visit is instant.
     */
    suspend fun ensure(ctx: Context, m: Mood) {
        if (urls[m.id] != null) return
        perCard.getOrPut(m.id) { Mutex() }.withLock {
            if (urls[m.id] != null) return
            val app = ctx.applicationContext
            val saved = app.getSharedPreferences("amusic_covers", Context.MODE_PRIVATE)
            val old = saved.getString(m.id, null)
            if (old != null && System.currentTimeMillis() - saved.getLong("${m.id}_at", 0L) < COVER_TTL_MS) {
                urls[m.id] = listOf(old)
                return
            }
            slots.withPermit {
                val songs = runCatching { MoodRepo.songs(app, m) }.getOrDefault(emptyList())
                val art = songs.firstOrNull { it.art.isNotBlank() }?.art
                if (art != null) {
                    urls[m.id] = listOf(art)
                    saved.edit().putString(m.id, art).putLong("${m.id}_at", System.currentTimeMillis()).apply()
                }
            }
        }
    }

    /** One mood at a time, so the first start does not fire six searches together. */
    suspend fun ensureAll(ctx: Context) {
        lock.withLock {
            for (m in MoodList) {
                if (urls[m.id] != null) continue
                val songs = runCatching { MoodRepo.songs(ctx.applicationContext, m) }.getOrDefault(emptyList())
                val arts = songs.map { it.art }.filter { it.isNotBlank() }.distinct().take(15)
                if (arts.isNotEmpty()) urls[m.id] = arts
            }
        }
    }
}

private const val ROTATE_MS = 12_000L

/** Each mood card flips this much after the previous one (card 1 at 12.0s, card 2 at 12.2s, card 3 at 12.4s ...). */
private const val STAGGER_MS = 200L
private fun rotationSlot(offset: Long = 0L): Int = ((System.currentTimeMillis() - offset) / ROTATE_MS).toInt()

/** The cover shown for [m] right now. It moves to the next picture every few seconds (each mood on its own beat). */
@Composable
private fun rotatingMoodCover(m: Mood, rotate: Boolean = true): String {
    val ctx = LocalContext.current
    LaunchedEffect(m.id) { if (m in MoodList) MoodCovers.ensureAll(ctx) else MoodCovers.ensure(ctx, m) }
    val stagger = MoodList.indexOf(m).coerceAtLeast(0) * STAGGER_MS
    val slot by produceState(rotationSlot(stagger)) {
        while (rotate) {
            delay(ROTATE_MS - (System.currentTimeMillis() - stagger) % ROTATE_MS)
            value = rotationSlot(stagger)
        }
    }
    val list = MoodCovers.urls[m.id].orEmpty()
    if (list.isEmpty()) return ""
    if (!rotate) return list.first()
    val beat = MoodList.indexOf(m).coerceAtLeast(0) * 5
    return list[(slot + beat) % list.size]
}

private val moodColorCache = java.util.concurrent.ConcurrentHashMap<String, Color>()

/** Strongest colour of a cover (12 hue buckets, like the player background), kept in memory per picture. */
private suspend fun moodCoverColor(ctx: Context, url: String): Color? {
    if (url.isBlank()) return null
    moodColorCache[url]?.let { return it }
    val color = withContext(Dispatchers.Default) {
        try {
            val src = Covers.fromUrl(ctx, url, 160) ?: return@withContext null
            val small = Bitmap.createScaledBitmap(src.copy(Bitmap.Config.ARGB_8888, false), 24, 24, true)
            val weight = FloatArray(12)
            val hues = FloatArray(12)
            val sats = FloatArray(12)
            val hsv = FloatArray(3)
            for (x in 0 until 24) for (y in 0 until 24) {
                android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
                val w = hsv[1] * hsv[2]
                val i = (hsv[0] / 30f).toInt().coerceIn(0, 11)
                weight[i] += w
                hues[i] += hsv[0] * w
                sats[i] += hsv[1] * w
            }
            val best = weight.indices.maxBy { weight[it] }
            if (weight[best] < 1f) Color(0xFF3B4252)
            else Color.hsv(
                (hues[best] / weight[best]).coerceIn(0f, 360f),
                (sats[best] / weight[best]).coerceIn(0.35f, 0.8f),
                0.62f,
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
    if (color != null) moodColorCache[url] = color
    return color
}

@Composable
private fun MoodCoverImg(url: String, px: Int, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, url) {
        value = if (url.isBlank()) null else Covers.fromUrl(ctx, url, px)
    }
    bmp?.let { Image(it.asImageBitmap(), null, modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

/** "For Your Mood": two cards per row. */
@Composable
fun MoodGrid(onOpen: (Mood) -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MoodList.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { m -> MoodTile(m, Modifier.weight(1f)) { onOpen(m) } }
            }
        }
    }
}

/**
 * Mood card used on Home and Search: gradient made from the cover, title top-left,
 * a tilted cover tucked in the bottom-right corner that changes from time to time.
 */
@Composable
internal fun MoodTile(m: Mood, modifier: Modifier = Modifier, height: Dp = 100.dp, rotate: Boolean = true, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val cover = rotatingMoodCover(m, rotate)
    val tint by produceState<Color?>(null, cover) { value = moodCoverColor(ctx, cover) }
    val top by animateColorAsState(tint ?: m.top, tween(900), label = "moodTop")
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(top, lerp(top, Color.Black, 0.55f))))
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 12.dp)) {
            Text(m.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(m.blurb, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, maxLines = 1)
        }
        Icon(
            m.icon, null, tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 12.dp).size(22.dp),
        )
        Box(
            Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 12.dp).size(76.dp).rotate(24f)
                .shadow(10.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.12f)),
        ) {
            Crossfade(cover, animationSpec = tween(900), label = "moodCover") { u -> MoodCoverImg(u, 240) }
        }
    }
}

@Composable
private fun MoodSectionTitle(text: String) {
    Text(
        text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
    )
}

@Composable
private fun MoodSongCard(r: PluginResult, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(150.dp).clickable(onClick = onClick)) {
        Box(Modifier.size(150.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceVariant)) {
            MoodCoverImg(r.art, 400)
        }
        Spacer(Modifier.height(8.dp))
        NowTitle(r.title, artist = r.subtitle, style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
        Text(
            r.subtitle.removeSuffix(" - Topic"),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontSize = 12.sp,
            color = colors.onSurfaceVariant,
        )
    }
}

/** A mood's page (like a Spotify category): big cover on top, then rows of popular and new songs. */
@Composable
fun MoodScreen(vm: AppVm, moodId: String, onBack: () -> Unit, goArtist: (String) -> Unit) {
    val mood = MoodList.firstOrNull { it.id == moodId } ?: MoodList.first()
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var songs by remember { mutableStateOf<List<PluginResult>>(emptyList()) }
    var fresh by remember { mutableStateOf<List<PluginResult>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<PluginResult?>(null) }

    LaunchedEffect(mood.id) {
        loading = true
        songs = MoodRepo.songs(ctx, mood)
        loading = false
        val keys = songs.map { it.key }.toSet()
        fresh = MoodRepo.fresh(ctx, mood).filter { it.key !in keys }.take(12)
    }

    val cover = rotatingMoodCover(mood).ifBlank { songs.firstOrNull { it.art.isNotBlank() }?.art.orEmpty() }
    val tintRaw by produceState<Color?>(null, cover) { value = moodCoverColor(ctx, cover) }
    val tint by animateColorAsState(tintRaw ?: mood.top, tween(900), label = "moodPage")

    fun playFrom(list: List<PluginResult>, i: Int) {
        status = ""
        vm.playOnlineQueue(list, i) { status = it }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(lerp(Color.Black, tint, 0.75f), colors.background), startY = 0f, endY = 1500f)),
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp + LocalNavInset.current)) {
            item {
                Box(Modifier.fillMaxWidth().height(340.dp)) {
                    // the picture fades out into the page colour at the bottom
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    Brush.verticalGradient(0.5f to Color.Black, 1f to Color.Transparent),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                    ) {
                        Crossfade(cover, animationSpec = tween(900), label = "moodHero") { u -> MoodCoverImg(u, 720) }
                        Box(
                            Modifier.fillMaxWidth().height(110.dp).background(
                                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)),
                            ),
                        )
                    }
                    Box(
                        Modifier
                            .statusBarsPadding()
                            .padding(10.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f))
                            .popClickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, "Back", tint = Color.White)
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 14.dp)) {
                        Text(mood.title, fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(mood.blurb, fontSize = 14.sp, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(onClick = { playFrom(songs, 0) }, enabled = songs.isNotEmpty()) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play all")
                    }
                    OutlinedButton(onClick = { playFrom(songs.shuffled(), 0) }, enabled = songs.isNotEmpty()) {
                        Icon(Icons.Rounded.Shuffle, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                }
            }
            if (status.isNotEmpty()) {
                item { Text(status, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), fontSize = 12.sp, color = colors.onSurfaceVariant) }
            }
            if (loading && songs.isEmpty()) {
                item { TrackRowsSkeleton(7, 72.dp) }
            } else if (songs.isEmpty()) {
                item {
                    EmptyState(
                        EmptyArt.Music,
                        "Could not load songs",
                        "Check your connection and try again.",
                        modifier = Modifier.fillParentMaxHeight(0.6f),
                    )
                }
            } else {
                val popular = songs.take(10)
                item { MoodSectionTitle("Popular ${mood.title} Songs") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(popular, key = { _, r -> r.key }) { i, r -> MoodSongCard(r) { playFrom(popular, i) } }
                    }
                }
                if (fresh.isNotEmpty()) {
                    item { MoodSectionTitle("New ${mood.title} Songs") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            itemsIndexed(fresh, key = { _, r -> r.key }) { i, r -> MoodSongCard(r) { playFrom(fresh, i) } }
                        }
                    }
                }
                val more = songs.drop(10)
                if (more.isNotEmpty()) {
                    item { MoodSectionTitle("More ${mood.title} Songs") }
                    itemsIndexed(more) { i, r ->
                        OnlineTrackRow(vm, r, onPlay = { playFrom(songs, 10 + i) }, onMore = { sheet = r })
                    }
                }
            }
        }
    }

    sheet?.let { r ->
        OnlineTrackSheet(
            vm,
            r,
            onDismiss = { sheet = null },
            onPlay = { playFrom(songs, songs.indexOf(r).coerceAtLeast(0)) },
            goArtist = goArtist,
        )
    }
}
