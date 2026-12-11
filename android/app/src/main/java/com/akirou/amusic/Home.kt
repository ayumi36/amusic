package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Calendar

// Fixed LazyColumn positions so the quick chips can scroll to a section.
// 0 hero, 1 quick row, 2 daily mix (only while Continue is the hero), 3 recently played, 4 trending artists,
// 5 new releases, 6 taste, 7 most played, 8 feed, 9 favorite artists
private const val IDX_MIXES = 5
private const val IDX_ARTISTS = 9

@Composable
fun HomeScreen(
    vm: AppVm,
    goFavs: () -> Unit,
    goLibrary: () -> Unit,
    goSearch: () -> Unit,
    goProfile: () -> Unit,
    goArtist: (String) -> Unit,
    goMood: (String) -> Unit,
    goMix: (String) -> Unit,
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

    // Daily Mix: random songs of the day (same all day, new tomorrow)
    val dayKey = remember { System.currentTimeMillis() / 86_400_000L }
    val dailyMix = remember(vm.songs, dayKey) { vm.songs.shuffled(kotlin.random.Random(dayKey)).take(30) }
    val mixCovers = remember(dailyMix) { List(4) { dailyMix.getOrNull(it) ?: dailyMix.firstOrNull() } }

    // Where the last song stopped. Continue Listening shows only while the song is not playing.
    val resume = remember(vm.current?.id, vm.isPlaying, vm.loaded) {
        Resume.load(ctx)?.let { r ->
            if (r.song.vid.isNotEmpty()) r
            else vm.songs.firstOrNull { it.id == r.song.id }?.let { r.copy(song = it) }
        }
    }
    val showContinue = resume != null && !vm.isPlaying
    // continue = unfinished song, mix = songs on the phone, discover = nothing to build a mix from yet
    val heroMode = when {
        showContinue -> "continue"
        vm.songs.isNotEmpty() -> "mix"
        else -> "discover"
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
    val subline = when {
        showContinue -> "Pick up where you left off."
        isNewUser -> "Find your next favorite."
        hour in 5..11 -> "Start your day with music."
        hour in 12..16 -> "Keep the good vibes going."
        hour in 17..23 -> "Made for your taste."
        else -> "Quiet hours, soft songs."
    }
    val coverSong: Song? = when {
        showContinue -> resume?.song
        vm.current != null -> vm.current
        played.isNotEmpty() -> played.first()
        else -> dailyMix.firstOrNull()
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

    val playMix = { if (dailyMix.isEmpty()) playSearch("trending songs") else vm.play(dailyMix, 0) }

    fun resumeNow(r: Resume.Info) {
        val s = r.song
        val cur = vm.current
        if (cur != null && Resume.sameSong(cur, s)) {
            vm.toggle() // the song is still loaded in the player, just paused
            return
        }
        if (s.vid.isEmpty()) {
            vm.play(listOf(s), 0, r.posMs)
        } else {
            // online song: the saved stream url has expired, so resolve it again from the video id
            scope.launch {
                status = "Loading ${s.title}..."
                vm.startResolving(s.vid)
                status = runCatching {
                    val res = NewPipeResolver.resolveAudio(s.vid, s.artist) ?: error("no stream found")
                    vm.playOnline(listOf(res), r.posMs)
                    ""
                }.getOrElse { "Could not play: ${it.message}" }
                vm.finishResolving(s.vid)
            }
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

    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 96.dp)) {
        // 0 hero: logo, bell, profile, greeting, name and the card (Continue / Daily Mix / Discover) over the cover
        item {
            HomeHero(coverSong, greeting, displayName, subline, goProfile) {
                when (heroMode) {
                    "continue" -> if (resume != null) {
                        ContinueCard(
                            song = resume.song,
                            fraction = resume.fraction,
                            loading = vm.isLoadingSong(resume.song),
                            onClick = { resumeNow(resume) },
                        )
                    }
                    "mix" -> HeroGlassCard(
                        leading = { CoverMosaic(mixCovers, 78.dp) },
                        title = "Your Daily Mix",
                        subtitle = "A mix of your favorite artists and similar songs.",
                        onClick = { goMix("daily") },
                        onPlay = { playMix() },
                        onMedia = true,
                    )
                    else -> HeroGlassCard(
                        leading = { DiscoverTile(78.dp) },
                        title = "Discover Music",
                        subtitle = "Explore trending songs, popular playlists and more.",
                        onClick = { goMix("discover") },
                        onPlay = { playSearch("trending songs") },
                        onMedia = true,
                    )
                }
            }
        }
        // 1 quick row
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickChip(Icons.Rounded.Favorite, "Liked", Modifier.weight(1f)) { goFavs() }
                QuickChip(Icons.Rounded.QueueMusic, "For You", Modifier.weight(1f)) {
                    scope.launch { listState.animateScrollToItem(IDX_MIXES) }
                }
                QuickChip(Icons.Rounded.Person, "Artists", Modifier.weight(1f)) {
                    scope.launch { listState.animateScrollToItem(IDX_ARTISTS) }
                }
                QuickChip(Icons.Rounded.PhoneAndroid, "Device", Modifier.weight(1f)) { goLibrary() }
            }
        }
        // 2 Daily Mix below the hero while the hero is busy with Continue Listening (an empty item otherwise, so the indexes stay fixed)
        item {
            if (heroMode == "continue" && dailyMix.isNotEmpty()) {
                Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
                    HeroGlassCard(
                        leading = { CoverMosaic(mixCovers, 78.dp) },
                        title = "Your Daily Mix",
                        subtitle = "${dailyMix.size} songs, fresh every day",
                        onClick = { goMix("daily") },
                        onPlay = { playMix() },
                        onMedia = false,
                    )
                }
            }
        }
        // 3 recently played / added
        item {
            Column {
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
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(bottom = 20.dp),
                    ) {
                        itemsIndexed(recent, key = { _, s -> "${s.vid}#${s.id}" }) { i, s ->
                            Column(Modifier.width(112.dp).clickable { playRecent(i) }) {
                                Box {
                                    Artwork(s, Modifier.size(112.dp), 18.dp, 384)
                                    PlayBadge(Modifier.align(Alignment.BottomEnd).padding(8.dp), loading = vm.isLoadingSong(s))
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
        // 4 trending artists (below Recently Played)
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
        // 5-7 personal rows: new releases, taste, most played
        item { NewReleasesRow(vm) }
        item { TasteRow(vm) }
        item { MostPlayedRow(vm) }
        // 8 based on your listening (existing feed)
        item { FeedSection(vm, goArtist) }
        // 9 favourite artists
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
        // 10 mood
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
        // 11 albums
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
        // 12 discover more (when the hero is already the Discover card there is nothing more to show)
        item {
            if (heroMode != "discover") {
                Column(Modifier.padding(bottom = 20.dp)) {
                    SectionHeader("Discover More")
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        HeroGlassCard(
                            leading = { DiscoverTile(78.dp) },
                            title = "Discover Music",
                            subtitle = "Explore trending songs, popular playlists and more.",
                            onClick = { goMix("discover") },
                            onPlay = { playSearch("trending songs") },
                            onMedia = false,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- hero

/** Cover of the song behind the header, then logo + bell + profile, the greeting and the card. */
@Composable
private fun HomeHero(
    cover: Song?,
    greeting: String,
    name: String,
    sub: String,
    goProfile: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        CoverBackdrop(cover)
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp)) {
            HeroHeader(goProfile)
            Spacer(Modifier.height(26.dp))
            Text(
                greeting,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 30.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Light,
            )
            Text(
                name,
                color = Color.White,
                fontSize = 32.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(sub, color = Color.White.copy(alpha = 0.66f), fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
            content()
        }
    }
}

@Composable
private fun HeroHeader(goProfile: () -> Unit) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // decoded by hand so a bad image can never crash the app: it falls back to plain text
        val logo = remember {
            runCatching {
                android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.amusic_logo)?.asImageBitmap()
            }.getOrNull()
        }
        if (logo != null) {
            Image(
                bitmap = logo,
                contentDescription = "Amusic",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(46.dp),
            )
        } else {
            Text("Amusic", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(42.dp).glassOnMedia(CircleShape).popClickable { comingSoon(ctx, "Notifications") },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Notifications, "Notifications", tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                .plainClickable(onClick = goProfile),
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
                Icon(Icons.Rounded.Person, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
            }
        }
    }
}

/** "Continue Listening": cover, title, artist and how far the song got. Tap = pick up where it stopped. */
@Composable
private fun ContinueCard(song: Song, fraction: Float, loading: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .glassOnMedia(shape)
            .rippleClickable(onClick = onClick)
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 16.dp),
    ) {
        Text("Continue Listening", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(song, Modifier.size(64.dp), 16.dp, 256)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song.artist,
                    color = Color.White.copy(alpha = 0.66f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.16f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction.coerceIn(0.03f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(Accent),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            PlayOrb(onMedia = true, loading = loading, onClick = null)
        }
    }
}

/** Glass card with a leading picture, two lines of text and a round play button. */
@Composable
private fun HeroGlassCard(
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onMedia: Boolean,
) {
    val shape = RoundedCornerShape(26.dp)
    val titleColor = if (onMedia) Color.White else MaterialTheme.colorScheme.onSurface
    val subColor = if (onMedia) Color.White.copy(alpha = 0.68f) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onMedia) Modifier.glassOnMedia(shape) else Modifier.glass(shape))
            .rippleClickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = titleColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                color = subColor,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        PlayOrb(onMedia = onMedia, loading = false, onClick = onPlay)
    }
}

@Composable
private fun PlayOrb(onMedia: Boolean, loading: Boolean, onClick: (() -> Unit)?) {
    val base = Modifier.size(44.dp).clip(CircleShape)
    val styled = if (onMedia) {
        base
            .background(Color.White.copy(alpha = 0.16f))
            .border(0.75.dp, Color.White.copy(alpha = 0.3f), CircleShape)
    } else {
        base.background(Accent)
    }
    Box(
        if (onClick != null) styled.popClickable(onClick = onClick) else styled,
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = "Play",
                tint = if (onMedia) Color.White else PlayerAccent,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

/** 2x2 mosaic of the mix covers. */
@Composable
private fun CoverMosaic(covers: List<Song?>, size: Dp) {
    Column(
        Modifier.size(size).clip(RoundedCornerShape(18.dp)),
        verticalArrangement = Arrangement.spacedBy(1.5.dp),
    ) {
        for (r in 0..1) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                for (c in 0..1) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF2A2A31))) {
                        Artwork(covers.getOrNull(r * 2 + c), Modifier.fillMaxSize(), 0.dp, 160)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverTile(size: Dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF7A5BD0), Color(0xFF2A1F4A)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(34.dp))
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
                modifier = Modifier.size(28.dp).clip(CircleShape).rippleClickable(onClick = onMore),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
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
internal fun TrendingCard(a: ArtistInfo, onOpen: () -> Unit) {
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

@Composable
private fun QuickChip(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .glass(RoundedCornerShape(20.dp))
            .rippleClickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = colors.onSurface.copy(alpha = 0.9f), modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
    }
}
