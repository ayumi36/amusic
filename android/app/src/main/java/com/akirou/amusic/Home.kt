package com.akirou.amusic

import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
private const val IDX_MIXES = 5
private const val IDX_ARTISTS = 7

@Composable
fun HomeScreen(
    vm: AppVm,
    goFavs: () -> Unit,
    goLibrary: () -> Unit,
    goSearch: () -> Unit,
    goProfile: () -> Unit,
    goArtist: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var status by remember { mutableStateOf("") }

    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greeting = when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }

    val history = remember(vm.current?.id) { Feed.history(ctx) }
    val played = remember(vm.songs, history) {
        history.mapNotNull { h -> vm.songs.firstOrNull { "${it.title} ${it.artist}" == h } }.take(10)
    }
    val added = remember(vm.songs) { vm.songs.sortedByDescending { it.dateAdded }.take(12) }
    val recent = if (played.isNotEmpty()) played else added
    val recentTitle = if (played.isNotEmpty()) "Recently Played" else "Recently Added"

    val artists = remember(vm.songs, vm.favs) {
        vm.songs.filter { it.artist != "Unknown artist" }
            .groupBy { it.artist }
            .entries
            .sortedByDescending { e -> e.value.count { it.id in vm.favs } * 100 + e.value.size }
            .take(10)
    }
    val albums = remember(vm.songs) {
        vm.songs.filter { it.album.isNotBlank() }
            .groupBy { it.albumId }
            .values
            .sortedByDescending { it.size }
            .take(10)
    }

    fun playSearch(q: String) {
        scope.launch {
            status = "Finding $q..."
            status = runCatching {
                val hit = NewPipeResolver.searchSongs(q).first()
                vm.playOnline(listOf(NewPipeResolver.resolveAudio(hit.key, hit.subtitle)!!))
                ""
            }.getOrElse { "Could not play: ${it.message}" }
        }
    }

    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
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
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = goSearch)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text("Search songs, artists, albums...", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // 2 Daily Mix hero
        item {
            val shape = RoundedCornerShape(28.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(170.dp)
                    .clip(shape)
                    .background(HeroBrush),
            ) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 40.dp, y = (-40).dp)
                        .size(170.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f)),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (-24).dp, y = 30.dp)
                        .size(100.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f)),
                )
                Column(Modifier.padding(20.dp)) {
                    Text("Your\nDaily Mix", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("A mix of your favorite songs\nand new discoveries.", color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(20.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.92f))
                        .clickable { if (vm.songs.isEmpty()) playSearch("trending songs") else vm.shuffleAll() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = PlayerAccent, modifier = Modifier.size(28.dp))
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
                QuickChip(Icons.Rounded.Shuffle, "Shuffle", Modifier.weight(1f)) {
                    if (vm.songs.isEmpty()) playSearch("trending songs") else vm.shuffleAll()
                }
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
                        itemsIndexed(recent, key = { _, s -> s.id }) { i, s ->
                            Column(Modifier.width(112.dp).clickable { vm.play(recent, i) }) {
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
        item { FeedSection(vm) }
        // 7 favourite artists
        item {
            Column(Modifier.padding(bottom = 20.dp)) {
                if (artists.isNotEmpty()) {
                    SectionHeader("Your Favorite Artists", goLibrary)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(artists, key = { _, e -> e.key }) { _, e ->
                            ArtistCard(e.key, e.value) { goArtist(e.key) }
                        }
                    }
                }
            }
        }
        // 9 mood
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                SectionHeader("For Your Mood")
                Moods.chunked(3).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { (label, q) ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable { playSearch(q) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    maxLines = 1,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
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

@Composable
private fun ArtistCard(name: String, songs: List<Song>, onClick: () -> Unit) {
    Box(
        Modifier
            .width(136.dp)
            .height(172.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick),
    ) {
        Artwork(songs.first(), Modifier.fillMaxSize(), 0.dp, 384)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))
            ),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(
                name,
                color = Color.White,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text("${songs.size} songs", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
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
