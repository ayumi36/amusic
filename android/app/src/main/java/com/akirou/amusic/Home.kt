package com.akirou.amusic

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Calendar

// Fixed LazyColumn positions so the quick chips can scroll to a section.
// 0 header, 1 shortcuts, 2 new releases (hero), 3 recently played, 4 taste,
// 5 most played, 6 feed, 7 trending artists, 8 favorite artists, 9 moods, 10 albums
private const val IDX_MIXES = 4

@Composable
fun HomeScreen(
    vm: AppVm,
    goFavs: () -> Unit,
    goLibrary: () -> Unit,
    goPlaylist: (String) -> Unit,
    goSearch: () -> Unit,
    goProfile: () -> Unit,
    goArtist: (String) -> Unit,
    goMood: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var status by remember { mutableStateOf("") }

    // Trending Artists: the most played / followed artists from Firestore, topped up with popular ones
    var trendingLoaded by remember { mutableStateOf(false) }
    val trending by produceState<List<ArtistInfo>>(emptyList(), AccountPref.name) {
        value = runCatching { ArtistRepo.trending(ctx) }.getOrDefault(emptyList())
        trendingLoaded = true
    }
    // after login / logout: sync the followed artists with Firestore
    LaunchedEffect(AccountPref.name) { Cloud.pull() }

    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }

    // Recently Played keeps device songs and online songs (by video id)
    val saved = remember(vm.current?.id, vm.songs) { Recent.list(ctx) }
    val played = remember(saved, vm.songs) {
        saved.mapNotNull { r ->
            if (r.id >= 0) vm.songs.firstOrNull { it.id == r.id } else r.takeIf { it.vid.isNotEmpty() }
        }.take(12)
    }
    val added = remember(vm.songs) { vm.songs.sortedByDescending { it.dateAdded }.take(12) }
    val recent = if (played.isNotEmpty()) played else added
    val recentTitle = if (played.isNotEmpty()) "Recently Played" else "Recently Added"

    // Your Favorite Artists = the artists you follow. Artists that only come from songs on the phone are not "favorites".
    val following = Cloud.following
    val artists = remember(vm.songs, following) {
        val device = vm.songs.filter { it.artist != "Unknown artist" }.groupBy { it.artist }
        following.values.reversed().map { a ->
            a.name to (device.entries.firstOrNull { it.key.equals(a.name, ignoreCase = true) }?.value ?: emptyList())
        }.take(12)
    }
    // real albums only: folder names ("Download", "Music") and one-off files are not albums
    val albums = remember(vm.songs) {
        val folderNames = setOf(
            "download", "downloads", "music", "audio", "sounds", "sound", "documents", "recordings", "voice",
            "ringtones", "notifications", "alarms", "podcasts", "whatsapp audio", "telegram", "youtube",
            "youtube music", "unknown", "unknown album", "0",
        )
        vm.songs
            .filter { s ->
                val a = s.album.trim().lowercase()
                a.isNotEmpty() && a !in folderNames && !a.startsWith("<unknown")
            }
            .groupBy { it.albumId }
            .values
            .filter { it.size >= 2 }
            .sortedByDescending { it.size }
            .take(10)
    }

    val isNewUser = played.isEmpty() && vm.songs.isEmpty()
    val greeting = when {
        isNewUser -> "Welcome to Amusic,"
        hour in 5..11 -> "Good morning,"
        hour in 12..16 -> "Good afternoon,"
        hour in 17..23 -> "Good evening,"
        else -> "Night owl,"
    }
    val displayName = AccountPref.name?.takeIf { it.isNotBlank() } ?: "Music lover"

    fun playRecent(i: Int) {
        val s = recent[i]
        if (s.id >= 0) {
            val dev = recent.filter { it.id >= 0 }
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

    val page = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize()) {
    // colour fade from the top: fades away as the header scrolls off (state is read only while drawing)
    Box(
        Modifier
            .fillMaxWidth()
            .height(340.dp)
            .graphicsLayer {
                val header = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1
                alpha = if (listState.firstVisibleItemIndex == 0) {
                    (1f - listState.firstVisibleItemScrollOffset.toFloat() / header.coerceAtLeast(1)).coerceIn(0f, 1f)
                } else 0f
            }
            .aurora(page),
    )
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 96.dp + LocalNavInset.current)) {
        // 0 header: profile, bell, greeting and name on the plain page background
        item { HomeHeader(greeting, displayName, goProfile, goSearch) }
        // 1 compact shortcuts, two in a row
        item {
          Column {
            QuickAccess(
                goFavs = { goFavs() },
                goPlaylist = { goPlaylist(it) },
                goForYou = { scope.launch { listState.animateScrollToItem(IDX_MIXES) } },
                goDevice = { goLibrary() },
            )
            DiscoverCard(vm)
          }
        }
        // 2 the big featured carousel
        item { NewReleasesRow(vm) }
        // 3 recently played / added
        item {
            Column(Modifier.padding(top = 28.dp).reveal()) {
                if (vm.loaded && recent.isEmpty()) {
                    SectionHeader("Recently Added", goLibrary)
                    EmptyState(
                        EmptyArt.Music,
                        "No songs on this device",
                        "Songs you download or copy to your phone will show up here.",
                        compact = true,
                    )
                } else if (recent.isNotEmpty()) {
                    SectionHeader(recentTitle, goLibrary)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(recent, key = { _, s -> "${s.vid}#${s.id}" }) { i, s ->
                            Column(Modifier.width(120.dp).clickable { playRecent(i) }) {
                                Box {
                                    Artwork(s, Modifier.size(120.dp), 16.dp, 384)
                                    PlayBadge(Modifier.align(Alignment.BottomEnd).padding(8.dp), loading = vm.isLoadingSong(s))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = AmType.cardTitle)
                                Text(cleanArtist(s.artist), maxLines = 1, overflow = TextOverflow.Ellipsis, style = AmType.cardSub, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        // 4-6 personal rows: taste, most played, feed
        item { TasteRow(vm) }
        item { MostPlayedRow(vm) }
        item { SongOfTheDay(vm) }
        item { FeedSection(vm, goArtist) }
        item { NumberedPicks(vm) }
        item { VinylRow(vm) }
        // 7 trending artists
        item {
            Column(Modifier.padding(top = 28.dp).reveal()) {
                if (trending.isNotEmpty()) {
                    SectionHeader("Trending Artists")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(trending, key = { _, a -> a.id }) { _, a ->
                            TrendingCard(a) { goArtist(a.name) }
                        }
                    }
                } else if (!trendingLoaded) {
                    SectionHeader("Trending Artists")
                    CardRowSkeleton(112.dp)
                }
            }
        }
        // 8 favourite artists
        item {
            Column(Modifier.padding(top = 28.dp).reveal()) {
                if (artists.isNotEmpty()) {
                    SectionHeader("Your Favorite Artists", goLibrary)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(artists, key = { _, e -> e.first }) { _, e ->
                            ArtistCard(e.first, e.second) { goArtist(e.first) }
                        }
                    }
                } else {
                    SectionHeader("Your Favorite Artists")
                    EmptyState(
                        EmptyArt.Artist,
                        "No favorite artists yet",
                        "Follow artists and they will show up here.",
                        compact = true,
                        actionLabel = "Find artists",
                        onAction = goSearch,
                    )
                }
            }
        }
        // 9 mood
        item {
            Column(Modifier.padding(top = 28.dp).reveal()) {
                SectionHeader("For Your Mood")
                MoodGrid { goMood(it.id) }
                if (status.isNotEmpty()) {
                    Text(
                        status,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
        }
        // 10 albums
        item {
            Column(Modifier.padding(top = 28.dp).reveal()) {
                if (albums.isNotEmpty()) {
                    SectionHeader("Your Albums", goLibrary)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(albums, key = { _, a -> a.first().albumId }) { _, a ->
                            val first = a.first()
                            Column(Modifier.width(112.dp).clickable { vm.play(a, 0) }) {
                                Artwork(first, Modifier.size(112.dp), 18.dp, 384)
                                Spacer(Modifier.height(6.dp))
                                Text(first.album, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(first.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    HomeStatusScrim(listState, Modifier.align(Alignment.TopStart))
    }
}

// ---------------------------------------------------------------- hero

/** Profile picture on the left, bell on the right, then the greeting. */
@Composable
private fun HomeHeader(greeting: String, name: String, goProfile: () -> Unit, goSearch: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().staggerIn(0), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).glass(CircleShape).clip(CircleShape).plainClickable(onClick = goProfile),
                contentAlignment = Alignment.Center,
            ) {
                val photo = AccountPref.photo
                if (AccountPref.name != null && photo != null) {
                    AsyncImage(
                        model = Auth.dpUrl(photo, 160),
                        contentDescription = "Profile",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.Person, "Profile", tint = colors.onSurface, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(greeting.removeSuffix(","), style = AmType.listSub, color = colors.onSurfaceVariant, maxLines = 1)
                Text(name, style = AmType.greetingName, color = colors.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(46.dp).glass(CircleShape).popClickable { comingSoon(ctx, "Notifications") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Notifications, "Notifications", tint = colors.onSurface, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(50))
                .background(colors.onSurface.copy(alpha = 0.08f))
                .rippleClickable(onClick = goSearch).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text("Search songs, artists…", style = AmType.listSub, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** No entry animation on scroll: it cost frames on mid-range phones. */
internal fun Modifier.reveal(): Modifier = this

@Composable
internal fun SectionHeader(title: String, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = AmType.section.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp))
        if (onMore != null) {
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp).clip(CircleShape).rippleClickable(onClick = onMore),
            )
        }
    }
    Spacer(Modifier.height(14.dp))
}

/** Square artist card: the artist's own picture, name below. */
@Composable
private fun ArtistCard(name: String, songs: List<Song>, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val info by produceState<ArtistInfo?>(ArtistRepo.cached(name), name) {
        value = ArtistRepo.find(ctx, name) ?: value
    }
    val image = info?.image.orEmpty()
    Column(Modifier.width(112.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(112.dp).clip(CircleShape).background(colors.primaryContainer)) {
            when {
                image.isNotBlank() -> AsyncImage(
                    model = image,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                songs.isNotEmpty() -> Artwork(songs.first(), Modifier.fillMaxSize(), 0.dp, 384)
                else -> Icon(
                    Icons.Rounded.Person, null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).size(56.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(name, style = AmType.cardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        val sub = if (songs.size >= 2) "${songs.size} songs" else "Artist"
        Text(sub, style = AmType.cardSub, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

/** Trending artist: picture, heart, name, follower count and a Follow button. */
@Composable
internal fun TrendingCard(a: ArtistInfo, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val followed = a.id in Cloud.following
    val shape = RoundedCornerShape(30.dp)
    val dark = isDarkUi()
    val melt = if (dark) Color(0xFF131316) else colors.primaryContainer
    Column(
        Modifier
            .width(172.dp)
            .then(
                if (dark) Modifier.glass(shape)
                else Modifier.clip(shape).background(colors.primaryContainer).border(0.5.dp, colors.outlineVariant, shape),
            )
            .clickable(onClick = onOpen)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(18.dp))) {
            if (a.image.isNotBlank()) {
                AsyncImage(
                    model = a.image,
                    contentDescription = a.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Person, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(44.dp))
                }
            }
            // the picture melts into the card
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.6f to Color.Transparent, 1f to melt),
                ),
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                    .popClickable { Cloud.toggleFollow(a) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (followed) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (followed) "Unfollow" else "Follow",
                    tint = if (followed) Color(0xFFF06AA8) else Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            a.name,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            "Artist",
            fontSize = 12.sp,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.height(10.dp))
        val pill = RoundedCornerShape(50)
        Box(
            Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(pill)
                .then(
                    if (followed) Modifier.border(1.5.dp, colors.onBackground, pill)
                    else Modifier.background(colors.onBackground)
                )
                .clickable { Cloud.toggleFollow(a) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (followed) "Following" else "Follow",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (followed) colors.onBackground else colors.background,
            )
        }
    }
}

@Composable
private fun PlayBadge(modifier: Modifier = Modifier, loading: Boolean = false) =
    CoverPlayBadge(modifier, loading, adaptive = true)

/**
 * Top fade without banding: an eased ramp drawn into a small dithered bitmap, because a plain gradient
 * over near-black has so few colour steps that they show up as lines.
 */
private fun Modifier.smoothWash(tint: Color, page: Color): Modifier = drawWithCache {
    val w = 128
    val h = size.height.toInt().coerceAtLeast(2)
    val random = java.util.Random(3)
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        val t = y / (h - 1f)
        val a = 0.34f * (1f - t * t * (3f - 2f * t))
        val noise = (a * 20f).coerceAtMost(1f)
        fun channel(from: Float, to: Float): Int =
            ((from + (to - from) * a) * 255f + (random.nextFloat() - random.nextFloat()) * noise + 0.5f).toInt().coerceIn(0, 255)
        for (x in 0 until w) {
            pixels[y * w + x] = android.graphics.Color.rgb(
                channel(page.red, tint.red), channel(page.green, tint.green), channel(page.blue, tint.blue),
            )
        }
    }
    val bitmap = android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val brush = ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Clamp))
    onDrawBehind { drawRect(brush) }
}

/**
 * Top glow: blue from the left and violet from the right (the logo's colours), melting into the page.
 * Drawn into a dithered bitmap so it has no colour-step lines.
 */
private fun Modifier.aurora(page: Color): Modifier = drawWithCache {
    val w = (size.width / 2).toInt().coerceAtLeast(2)
    val h = (size.height / 2).toInt().coerceAtLeast(2)
    val strength = if (page.red + page.green + page.blue < 1.5f) 0.42f else 0.22f
    val blue = Color(0xFF1F5BFF)
    val violet = Color(0xFF8B2FF0)
    val random = java.util.Random(3)
    fun ease(t: Float): Float = t.coerceIn(0f, 1f).let { 1f - it * it * (3f - 2f * it) }
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        val fade = ease(y / (h - 1f))
        for (x in 0 until w) {
            val a = strength * fade * ease(kotlin.math.hypot(x - 0.05f * w, y.toFloat()) / (0.85f * w))
            val b = strength * fade * ease(kotlin.math.hypot(x - 0.95f * w, y - 0.12f * h) / (0.85f * w))
            val noise = ((a + b) * 20f).coerceAtMost(1f)
            fun channel(base: Float, one: Float, two: Float): Int {
                val first = base + (one - base) * a
                val mixed = first + (two - first) * b
                return (mixed * 255f + (random.nextFloat() - random.nextFloat()) * noise + 0.5f).toInt().coerceIn(0, 255)
            }
            pixels[y * w + x] = android.graphics.Color.rgb(
                channel(page.red, blue.red, violet.red),
                channel(page.green, blue.green, violet.green),
                channel(page.blue, blue.blue, violet.blue),
            )
        }
    }
    val image = android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    val full = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())
    onDrawBehind { drawImage(image, dstSize = full) }
}

/** Compact hero: Liked, For You, On device and your playlists as small tiles. */
@Composable
private fun QuickAccess(
    goFavs: () -> Unit,
    goPlaylist: (String) -> Unit,
    goForYou: () -> Unit,
    goDevice: () -> Unit,
) {
    val ctx = LocalContext.current
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Playlists.load(ctx) }
    val lists = Playlists.all.take(5)
    // null = Liked, "you" / "device" = shortcuts, a Playlist = its tile, Unit = the "New playlist" tile
    val tiles: List<Any?> = listOf<Any?>(null, "you", "device") + lists + if (lists.size < 5) listOf<Any?>(Unit) else emptyList()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { item ->
                    val m = Modifier.weight(1f)
                    when (item) {
                        null -> ShortcutTile("Liked Songs", Icons.Rounded.Favorite, null, m, goFavs)
                        "you" -> ShortcutTile("For You", Icons.Rounded.AutoAwesome, null, m, goForYou)
                        "device" -> ShortcutTile("On device", Icons.Rounded.PhoneAndroid, null, m, goDevice)
                        is Playlist -> ShortcutTile(item.name, Icons.Rounded.QueueMusic, item.tracks.firstOrNull(), m) { goPlaylist(item.id) }
                        else -> ShortcutTile("New playlist", Icons.Rounded.Add, null, m) { naming = true }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    if (naming) {
        NamePlaylistDialog("New playlist", "", { naming = false }) {
            naming = false
            goPlaylist(Playlists.create(ctx, it).id)
        }
    }
}

@Composable
private fun ShortcutTile(label: String, icon: ImageVector, cover: PluginResult?, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val liked = icon == Icons.Rounded.Favorite
    val create = icon == Icons.Rounded.Add
    // three looks: Liked is solid colour, the rest are soft flat fills, "New" is the faintest
    val surface = when {
        liked -> Modifier.background(Brush.linearGradient(listOf(Color(0xFF2F8CFF), Color(0xFF8B45F5))))
        create -> Modifier.drawBehind {
            drawRoundRect(
                color = colors.onSurface.copy(alpha = 0.28f),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                cornerRadius = CornerRadius(14.dp.toPx()),
            )
        }
        else -> Modifier.background(colors.onSurface.copy(alpha = 0.10f))
    }
    val content = if (liked) Color.White else colors.onSurface
    Row(
        modifier.height(60.dp).clip(shape).then(surface).rippleClickable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cover != null) {
            Artwork(onlineSong(cover.key, cover.title, cover.subtitle, "", art = cover.art), Modifier.size(44.dp), 22.dp, 160)
        } else {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = content, modifier = Modifier.size(24.dp))
            }
        }
        Text(label, Modifier.padding(start = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = AmType.cardTitle, color = content)
    }
}

