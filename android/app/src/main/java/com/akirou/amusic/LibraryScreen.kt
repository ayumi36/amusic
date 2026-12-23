package com.akirou.amusic

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Refresh
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@Composable
private fun ArtSquare(url: String, size: Dp, shape: Shape = RoundedCornerShape(6.dp), px: Int = 240) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val bmp by produceState<Bitmap?>(null, url, px) {
        value = if (url.isBlank()) null else Covers.fromUrl(ctx, url, px)
    }
    Box(Modifier.size(size).clip(shape).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Playlist picture: 2x2 mosaic of its covers, a single cover, or a note icon when it is empty. */
@Composable
private fun PlaylistCover(p: Playlist, size: Dp, corner: Dp = 6.dp, px: Int = 240) {
    val colors = MaterialTheme.colorScheme
    val arts = p.tracks.map { it.art }.filter { it.isNotBlank() }.distinct()
    when {
        arts.size >= 4 -> Column(Modifier.size(size).clip(RoundedCornerShape(corner))) {
            Row {
                ArtSquare(arts[0], size / 2, RectangleShape, px)
                ArtSquare(arts[1], size / 2, RectangleShape, px)
            }
            Row {
                ArtSquare(arts[2], size / 2, RectangleShape, px)
                ArtSquare(arts[3], size / 2, RectangleShape, px)
            }
        }
        arts.isNotEmpty() -> ArtSquare(arts[0], size, RoundedCornerShape(corner), px * 2)
        else -> Box(
            Modifier.size(size).clip(RoundedCornerShape(corner)).background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.QueueMusic, null, tint = colors.onSurfaceVariant) }
    }
}

@Composable
private fun LibRow(title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier, leading: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().rippleClickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LibPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) colors.primary else colors.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurface,
        )
    }
}

/** The Library tab: Liked Songs, your playlists and the artists you follow, in one list. */
@Composable
fun LibraryScreen(
    vm: AppVm,
    openMenu: () -> Unit,
    goLiked: () -> Unit,
    goArtist: (String) -> Unit,
    goPlaylist: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Playlists.load(ctx)
    var filter by remember { mutableStateOf<String?>(null) } // "playlists" | "artists" | null = everything
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var plusMenu by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importingSpotify by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }

    val likedCount = vm.songs.count { it.id in vm.favs } + vm.favOnline.size
    val q = query.trim().lowercase()
    val showLiked = filter != "artists" && (q.isEmpty() || "liked songs".contains(q))
    val playlists = if (filter == "artists") emptyList() else Playlists.all.filter { q.isEmpty() || it.name.lowercase().contains(q) }
    val artists = if (filter == "playlists") emptyList() else Cloud.following.values.reversed().filter { q.isEmpty() || it.name.lowercase().contains(q) }

    Column(Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center) {
        Text("Your Library", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(colors.primaryContainer).plainClickable(onClick = openMenu),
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
                    Icon(Icons.Rounded.Person, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, "Search library")
            }
            Box {
                IconButton(onClick = { plusMenu = true }) { Icon(Icons.Rounded.Add, "Add playlist") }
                AppMenu(plusMenu, { plusMenu = false }) {
                    AppMenuItem("New playlist", { plusMenu = false; creating = true })
                    AppMenuItem("Import from YouTube", { plusMenu = false; importing = true })
                    AppMenuItem("Import from Spotify", { plusMenu = false; importingSpotify = true })
                    AppMenuItem("Join shared playlist", { plusMenu = false; joining = true })
                }
            }
        }
        }
        if (searching) {
            CompactSearchField(query, { query = it }, "Search your library")
            Spacer(Modifier.height(4.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibPill("Playlists", filter == "playlists") { filter = if (filter == "playlists") null else "playlists" }
            LibPill("Artists", filter == "artists") { filter = if (filter == "artists") null else "artists" }
        }
        if (!showLiked && playlists.isEmpty() && artists.isEmpty()) {
            if (q.isNotEmpty()) {
                EmptyState(EmptyArt.Search, "Nothing matches", "No results for \"$query\". Try a different name.")
            } else {
                EmptyState(EmptyArt.Playlist, "Nothing here yet", "Your playlists and followed artists will show up here.")
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp + LocalNavInset.current)) {
            if (showLiked) {
                item(key = "liked") {
                    LibRow("Liked Songs", "Playlist \u2022 $likedCount ${if (likedCount == 1) "song" else "songs"}", goLiked, Modifier.animateItem()) {
                        Box(
                            Modifier.size(56.dp).clip(RoundedCornerShape(6.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFF8E8EE5)))),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
                    }
                }
            }
            items(playlists, key = { "p:" + it.id }) { p ->
                LibRow(p.name, "Playlist \u2022 ${p.tracks.size} ${if (p.tracks.size == 1) "song" else "songs"}", { goPlaylist(p.id) }, Modifier.animateItem()) {
                    PlaylistCover(p, 56.dp)
                }
            }
            items(artists, key = { "a:" + it.id }) { a ->
                LibRow(a.name, "Artist", { goArtist(a.name) }, Modifier.animateItem()) {
                    Box(
                        Modifier.size(56.dp).clip(CircleShape).background(colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (a.image.isNotBlank()) {
                            AsyncImage(
                                model = a.image,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(Icons.Rounded.Person, null, tint = colors.onPrimaryContainer)
                        }
                    }
                }
            }
            if (filter == null && q.isEmpty() && playlists.isEmpty() && artists.isEmpty()) {
                item {
                    EmptyState(
                        EmptyArt.Playlist,
                        "No playlists yet",
                        "Tap + to make a playlist or import one from YouTube. Follow artists from their page and they show up here.",
                        modifier = Modifier.fillParentMaxHeight(0.7f),
                    )
                }
            }
        }
    }

    if (creating) {
        NamePlaylistDialog("New playlist", "", onDismiss = { creating = false }) { name ->
            val p = Playlists.create(ctx, name)
            creating = false
            goPlaylist(p.id)
        }
    }
    if (importing) {
        ImportYouTubeDialog(onDismiss = { importing = false }) { id ->
            importing = false
            goPlaylist(id)
        }
    }
    if (joining) {
        JoinPlaylistDialog(onDismiss = { joining = false }) { id ->
            joining = false
            // the shared list arrives a moment later through the listener, so open it from the Library
            if (SharedPlaylists.has(id)) goPlaylist(id)
        }
    }
    if (importingSpotify) {
        ImportSpotifyDialog(onDismiss = { importingSpotify = false }) { id ->
            importingSpotify = false
            goPlaylist(id)
        }
    }
}

/** Wide pill button under the playlist title. */
@Composable
private fun PlaylistAction(label: String, icon: ImageVector, fill: Color, content: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(48.dp).clip(RoundedCornerShape(50)).background(fill).popClickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = content)
    }
}

/** One playlist: Play / Shuffle and its songs. Rename or delete from the menu. */
@Composable
fun PlaylistScreen(vm: AppVm, id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Playlists.load(ctx)
    var status by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val p = Playlists.all.firstOrNull { it.id == id }
    LaunchedEffect(p == null) { if (p == null) onBack() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    if (p == null) return
    val shared = SharedPlaylists.has(p.id)
    val member = shared && !SharedPlaylists.isOwner(p.id)
    val removeLabel = if (member) "Leave playlist" else "Delete playlist"

    fun share() {
        scope.launch {
            val code = Playlists.share(ctx, p.id)
            if (code == null) {
                android.widget.Toast.makeText(ctx, "Sign in and check your internet to share", android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            val text = "Join my Amusic playlist \"${p.name}\". In Library tap + then Join shared playlist, and paste:\n$code"
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, text)
            ctx.startActivity(android.content.Intent.createChooser(send, "Share playlist"))
        }
    }

    fun play(shuffled: Boolean, start: Int = 0) {
        if (p.tracks.isEmpty()) return
        status = ""
        if (shuffled) vm.playOnlineQueue(p.tracks.shuffled(), 0) { status = it }
        else vm.playOnlineQueue(p.tracks, start) { status = it }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ChevronLeft, "Back") }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                CompactMenu(expanded = menu, onDismiss = { menu = false }) {
                    CompactMenuItem(Icons.Rounded.Share, "Share playlist") { menu = false; share() }
                    if (shared && !member) {
                        CompactMenuItem(Icons.Rounded.Refresh, "Reset code") {
                            menu = false
                            scope.launch {
                                val msg = if (SharedPlaylists.resetCode(p.id)) "Code reset. Share the playlist to send the new one"
                                else "Could not reset, check your internet"
                                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    CompactMenuItem(Icons.Rounded.Edit, "Rename") { menu = false; renaming = true }
                    CompactMenuItem(Icons.Rounded.DeleteOutline, removeLabel) { menu = false; deleting = true }
                }
            }
        }
        // the header scrolls away with the songs, so a long list gets the whole screen
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp + LocalNavInset.current)) {
            item(key = "header") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlaylistCover(p, 220.dp, 20.dp, 360)
                    Spacer(Modifier.height(18.dp))
                    Text(
                        p.name,
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val minutes = (p.tracks.sumOf { it.durationSec } / 60).toInt()
                    val length = when {
                        minutes >= 60 -> " \u2022 ${minutes / 60} hr ${minutes % 60} min"
                        minutes > 0 -> " \u2022 $minutes min"
                        else -> ""
                    }
                    Text(
                        "${p.tracks.size} ${if (p.tracks.size == 1) "song" else "songs"}$length",
                        fontSize = 13.sp,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PlaylistAction("Play", Icons.Rounded.PlayArrow, colors.primary, Color.White, Modifier.weight(1f)) { play(false) }
                        PlaylistAction("Shuffle", Icons.Rounded.Shuffle, colors.surfaceVariant, colors.onSurface, Modifier.weight(1f)) { play(true) }
                    }
                    if (status.isNotEmpty()) Text(status, color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            if (p.tracks.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        EmptyArt.Playlist,
                        "No songs yet",
                        "In Search, tap \u22EE on a song and choose \"Add to playlist\".",
                    )
                }
            }
            itemsIndexed(p.tracks, key = { _, t -> t.key }) { i, t ->
                Box(Modifier.animateItem()) {
                    TrackRow(
                        title = t.title,
                        subtitle = artistMeta(cleanArtist(t.subtitle), t.durationSec),
                        vid = t.key,
                        onClick = { play(false, i) },
                        leading = { UrlArt(t.art) },
                    ) {
                        OnlineSongActions(
                            vm, t,
                            onPlay = { play(false, i) },
                            onRemove = { Playlists.removeTrack(ctx, p.id, t.key) },
                        )
                    }
                }
            }
        }
    }

    if (renaming) {
        NamePlaylistDialog("Rename playlist", p.name, onDismiss = { renaming = false }) { name ->
            Playlists.rename(ctx, p.id, name)
            renaming = false
        }
    }
    if (deleting) {
        AppDialog(
            title = if (member) "Leave \"${p.name}\"?" else "Delete \"${p.name}\"?",
            hint = when {
                member -> "It stays for the others."
                shared -> "It is deleted for everyone who joined."
                else -> "The songs themselves are not deleted."
            },
            icon = Icons.Rounded.Delete,
            onDismiss = { deleting = false },
            confirmText = if (member) "Leave" else "Delete",
            confirmColor = Color(0xFFE5484D),
            onConfirm = { deleting = false; Playlists.delete(ctx, p.id) },
        )
    }
}
