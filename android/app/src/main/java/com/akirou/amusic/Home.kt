package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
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

private val HeroBrush = Brush.linearGradient(listOf(Color(0xFF1E1A2B), Color(0xFF4B3A7C), Color(0xFFA67DF3)))
private val MixBrushes = listOf(
    Brush.linearGradient(listOf(Color(0xFF2E2E36), Color(0xFF17171B))),
    Brush.linearGradient(listOf(Color(0xFF3A2D5C), Color(0xFF17171B))),
    Brush.linearGradient(listOf(Color(0xFF26262C), Color(0xFF121214))),
)

private val Moods = listOf(
    "\uD83C\uDF3F Relax" to "relaxing chill songs",
    "\uD83D\uDCDA Study" to "study focus lofi",
    "\uD83C\uDFCB\uFE0F Workout" to "workout gym songs",
    "\u2708\uFE0F Travel" to "road trip songs",
    "\uD83C\uDF27\uFE0F Sad" to "sad songs",
    "\uD83C\uDF38 Romance" to "romantic songs",
)
private val Genres = listOf("Pop", "Rock", "Lo-Fi", "Hip-Hop", "EDM", "Jazz", "Indie")

// Fixed LazyColumn positions so the quick chips can scroll to a section.
private const val IDX_MIXES = 6
private const val IDX_ARTISTS = 8

@Composable
fun HomeScreen(
    vm: AppVm,
    goFavs: () -> Unit,
    goLibrary: () -> Unit,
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
    val greeting = when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }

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

    // followed artists first, then the artists you listen to most on this phone
    val following = Cloud.following
    val artists = remember(vm.songs, vm.favs, following) {
        val device = vm.songs.filter { it.artist != "Unknown artist" }.groupBy { it.artist }
        val followed = following.values.reversed().map { a ->
            a.name to (device.entries.firstOrNull { it.key.equals(a.name, ignoreCase = true) }?.value ?: emptyList())
        }
        val rest = device.entries
            .sortedByDescending { e -> e.value.count { it.id in vm.favs } * 100 + e.value.size }
            .filter { e -> followed.none { it.first.equals(e.key, ignoreCase = true) } }
            .map { it.key to it.value }
        (followed + rest).take(12)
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

    fun playSearch(q: String) {
        scope.launch {
            status = "Finding $q..."
            Cloud.event("quick_search", mapOf("query" to q))
            status = runCatching {
                val hit = NewPipeResolver.searchSongs(q).first()
                vm.playOnline(listOf(NewPipeResolver.resolveAudio(hit.key, hit.subtitle)!!))
                ""
            }.getOrElse { "Could not play: ${it.message}" }
        }
    }

    fun playRecent(i: Int) {
        val s = recent[i]
        if (s.id >= 0) {
            val dev = recent.filter { it.id >= 0 }
            vm.play(dev, dev.indexOfFirst { it.id == s.id }.coerceAtLeast(0))
        } else {
            // online song: the saved stream url has expired, so resolve it again from the video id
            scope.launch {
                status = "Loading ${s.title}..."
                status = runCatching {
                    val r = NewPipeResolver.resolveAudio(s.vid, s.artist) ?: error("no stream found")
                    vm.playOnline(listOf(r))
                    ""
                }.getOrElse { "Could not play: ${it.message}" }
            }
        }
    }

    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
        // 0 header
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable(onClick = goProfile),
                    contentAlignment = Alignment.Center,
                ) {
                    val photo = AccountPref.photo
                    if (AccountPref.name != null && photo != null) {
                        AsyncImage(
                            model = Auth.dpUrl(photo, 160),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Rounded.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "Amusic",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp,
                )
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable { comingSoon(ctx, "Notifications") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Notifications, "Notifications", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(26.dp))
                }
            }
        }
        // 1 search bar
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = goSearch)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Search songs, artists, albums...", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // 2 Daily Mix hero: random songs of the day (same all day, new tomorrow), slanted cover strips on the right
        item {
            val shape = RoundedCornerShape(28.dp)
            val dayKey = remember { System.currentTimeMillis() / 86_400_000L }
            val dailyMix = remember(vm.songs, recent, dayKey) {
                val pool = if (vm.songs.isNotEmpty()) vm.songs else recent
                pool.shuffled(kotlin.random.Random(dayKey)).take(30)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(190.dp)
                    .clip(shape)
                    .background(Color(0xFF332A4A)),
            ) {
                // cover strips on the right, edge to edge
                Box(Modifier.align(Alignment.CenterEnd).width(200.dp).fillMaxHeight()) {
                    dailyMix.take(3).forEachIndexed { i, s ->
                        Artwork(
                            s,
                            Modifier.offset(x = (i * 40).dp).width(120.dp).fillMaxHeight().clip(SlantShape(22.dp)),
                            0.dp,
                            384,
                        )
                    }
                }
                // blends the strips into the card colour: solid under the text, clear on the right
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0f to Color(0xFF332A4A),
                            0.5f to Color(0xFF332A4A),
                            0.8f to Color(0x00332A4A),
                        ),
                    ),
                )
                // a little depth along the bottom edge
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0x33000000)),
                    ),
                )
                Column(Modifier.align(Alignment.CenterStart).padding(start = 22.dp)) {
                    Text("Your\nDaily Mix", color = Color(0xFFEDE6FF), fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("A mix of your favorite songs\nand new discoveries.", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.95f))
                            .clickable { if (dailyMix.isEmpty()) playSearch("trending songs") else vm.play(dailyMix, 0) }
                            .padding(start = 12.dp, end = 18.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Accent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play Mix", color = PlayerAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        // 3 quick row
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickChip(Icons.Rounded.Favorite, "Liked", Modifier.weight(1f)) { goFavs() }
                QuickChip(Icons.Rounded.QueueMusic, "Playlists", Modifier.weight(1f)) {
                    scope.launch { listState.animateScrollToItem(IDX_MIXES) }
                }
                QuickChip(Icons.Rounded.Person, "Artists", Modifier.weight(1f)) {
                    scope.launch { listState.animateScrollToItem(IDX_ARTISTS) }
                }
                QuickChip(Icons.Rounded.PhoneAndroid, "Device", Modifier.weight(1f)) { goLibrary() }
            }
        }
        // 4 recently played / added
        item {
            Column {
                if (vm.loaded && recent.isEmpty()) {
                    SectionHeader("Recently Added", goLibrary)
                    Text(
                        "No songs found on this device",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp),
                    )
                } else if (recent.isNotEmpty()) {
                    SectionHeader(recentTitle, goLibrary)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(bottom = 20.dp),
                    ) {
                        itemsIndexed(recent, key = { _, s -> "${s.vid}#${s.id}" }) { i, s ->
                            Column(Modifier.width(112.dp).clickable { playRecent(i) }) {
                                Box {
                                    Artwork(s, Modifier.size(112.dp), 18.dp, 384)
                                    PlayBadge(Modifier.align(Alignment.BottomStart).padding(8.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        // 4b trending artists (below Recently Played)
        item {
            Column(Modifier.padding(bottom = 20.dp)) {
                if (trending.isNotEmpty()) {
                    SectionHeader("Trending Artists")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(trending, key = { _, a -> a.id }) { _, a ->
                            TrendingCard(a) { goArtist(a.name) }
                        }
                    }
                } else if (!trendingLoaded) {
                    SectionHeader("Trending Artists")
                    CardRowSkeleton(160.dp)
                }
            }
        }
        // 5 made for you
        item {
            Column(Modifier.padding(bottom = 20.dp)) {
                SectionHeader("Made For You")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        MixCard("My Mix", "Your personal mix", MixBrushes[0]) {
                            if (vm.songs.isEmpty()) playSearch("trending songs") else vm.shuffleAll()
                        }
                    }
                    item {
                        val n = vm.songs.count { it.id in vm.favs }
                        MixCard("Liked Mix", "$n songs you love", MixBrushes[1]) { vm.playFavourites() }
                    }
                    item {
                        MixCard("Fresh Adds", "Newest on your phone", MixBrushes[2]) { vm.play(added, 0) }
                    }
                }
            }
        }
        // 6 based on your listening (existing feed)
        item { FeedSection(vm, goArtist) }
        // 7 favourite artists
        item {
            Column(Modifier.padding(bottom = 20.dp)) {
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
                } else if (!vm.loaded) {
                    SectionHeader("Your Favorite Artists")
                    CardRowSkeleton(160.dp)
                }
            }
        }
        // 9 mood
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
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
            Column(Modifier.padding(bottom = 20.dp)) {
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
        // 11 discover more banner
        item {
            Column(Modifier.padding(bottom = 20.dp)) {
                SectionHeader("Discover More")
                val shape = RoundedCornerShape(24.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(110.dp)
                        .clip(shape)
                        .background(MixBrushes[0])
                        .clickable(onClick = goSearch),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text("Discover\nNew Music", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("Explore songs, artists and playlists you'll love.", color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp)
                    }
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 20.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.92f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = PlayerAccent, modifier = Modifier.size(26.dp))
                    }
                }
            }
        }
        // 12 genres
        item {
            Column {
                SectionHeader("Genres")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(Genres) { _, g ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable { playSearch("$g music") }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(g, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (onMore != null) {
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onMore),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
}

/** Parallelogram clip (leans right) for the Daily Mix cover strips. */
private class SlantShape(private val slant: androidx.compose.ui.unit.Dp) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val s = with(density) { slant.toPx() }
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(s, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - s, size.height)
            lineTo(0f, size.height)
            close()
        }
        return androidx.compose.ui.graphics.Outline.Generic(p)
    }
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
    Column(Modifier.width(160.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick)) {
        Box(Modifier.size(160.dp).clip(RoundedCornerShape(24.dp)).background(colors.primaryContainer)) {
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
        Text(
            name,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        val sub = if (songs.size >= 2) "${songs.size} songs" else "Artist"
        Text(
            sub,
            fontSize = 12.sp,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** Trending artist: picture, heart, name, follower count and a Follow button. */
@Composable
private fun TrendingCard(a: ArtistInfo, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val followed = a.id in Cloud.following
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier
            .width(172.dp)
            .clip(shape)
            .background(colors.primaryContainer)
            .border(1.dp, colors.outlineVariant, shape)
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
                    Brush.verticalGradient(0.6f to Color.Transparent, 1f to colors.primaryContainer),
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
                    .clickable { Cloud.toggleFollow(a) },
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
private fun PlayBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.size(30.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.PlayArrow, null, tint = PlayerAccent, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun QuickChip(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun MixCard(title: String, subtitle: String, brush: Brush, onClick: () -> Unit) {
    Box(
        Modifier
            .width(200.dp)
            .height(120.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(brush)
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, null, tint = PlayerAccent, modifier = Modifier.size(22.dp))
        }
    }
}
