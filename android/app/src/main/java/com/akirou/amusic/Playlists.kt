package com.akirou.amusic

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A playlist the user made. Songs are online songs (the stream url is resolved when they are played). */
data class Playlist(val id: String, val name: String, val created: Long, val tracks: List<PluginResult>)

/** Playlists saved on this device. Newest first. */
object Playlists {
    private const val KEY = "playlists"
    private var mine by mutableStateOf<List<Playlist>>(emptyList())
    private var loaded = false

    /** This account's own playlists plus the shared ones. */
    val all: List<Playlist>
        get() = (SharedPlaylists.all + mine.filterNot { SharedPlaylists.has(it.id) }).sortedByDescending { it.created }

    /** Turns one of your playlists into a shared one. Returns its invite code, or null when it could not be done. */
    suspend fun share(ctx: Context, id: String): String? {
        if (SharedPlaylists.has(id)) return SharedPlaylists.code(id)
        val p = mine.firstOrNull { it.id == id } ?: return null
        if (!SharedPlaylists.create(p)) return null
        update(ctx, mine.filterNot { it.id == id })
        return SharedPlaylists.code(id)
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun reset() {
        mine = emptyList()
        loaded = false
    }

    fun load(ctx: Context) {
        SharedPlaylists.start()
        if (loaded) return
        loaded = true
        mine = runCatching {
            val a = JSONArray(prefs(ctx).getString(KEY, "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val t = o.optJSONArray("t") ?: JSONArray()
                Playlist(
                    id = o.getString("id"),
                    name = o.getString("n"),
                    created = o.optLong("c"),
                    tracks = (0 until t.length()).map { j ->
                        val x = t.getJSONObject(j)
                        PluginResult(
                            title = x.optString("t"),
                            subtitle = x.optString("s"),
                            key = x.getString("k"),
                            album = x.optString("al"),
                            art = x.optString("a"),
                            durationSec = x.optLong("d"),
                        )
                    },
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun update(ctx: Context, list: List<Playlist>) {
        val before = mine.associateBy { it.id }
        save(ctx, list)
        val ids = list.map { it.id }.toSet()
        before.keys.filter { it !in ids }.forEach { LibrarySync.removePlaylist(it) }
        list.filter { before[it.id] != it }.forEach { LibrarySync.putPlaylist(it) }
    }

    /** After login: bring the account's playlists here and upload the ones only this phone has. */
    suspend fun sync(ctx: Context) {
        load(ctx)
        val remote = LibrarySync.playlists() ?: return
        val there = remote.map { it.id }.toSet()
        val onlyHere = mine.filter { it.id !in there }
        onlyHere.forEach { LibrarySync.putPlaylist(it) }
        save(ctx, (remote + onlyHere).sortedByDescending { it.created })
    }

    private fun save(ctx: Context, list: List<Playlist>) {
        mine = list
        val a = JSONArray()
        list.forEach { p ->
            val t = JSONArray()
            p.tracks.forEach { r ->
                t.put(
                    JSONObject().put("t", r.title).put("s", r.subtitle).put("k", r.key)
                        .put("al", r.album).put("a", r.art).put("d", r.durationSec),
                )
            }
            a.put(JSONObject().put("id", p.id).put("n", p.name).put("c", p.created).put("t", t))
        }
        prefs(ctx).edit().putString(KEY, a.toString()).apply()
    }

    fun create(ctx: Context, name: String): Playlist {
        load(ctx)
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { "My playlist" }, System.currentTimeMillis(), emptyList())
        update(ctx, listOf(p) + mine)
        return p
    }

    /** A new playlist that already holds [tracks] (used by the YouTube import). */
    fun createWith(ctx: Context, name: String, tracks: List<PluginResult>): Playlist {
        load(ctx)
        val p = Playlist(
            UUID.randomUUID().toString(),
            name.trim().ifEmpty { "YouTube playlist" },
            System.currentTimeMillis(),
            tracks.distinctBy { it.key },
        )
        update(ctx, listOf(p) + mine)
        return p
    }

    fun rename(ctx: Context, id: String, name: String) {
        if (SharedPlaylists.has(id)) return SharedPlaylists.rename(id, name)
        update(ctx, mine.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }) else it })
    }

    fun delete(ctx: Context, id: String) {
        if (SharedPlaylists.has(id)) SharedPlaylists.remove(id)
        update(ctx, mine.filterNot { it.id == id })
    }

    /** False when the song is already in the playlist. */
    fun add(ctx: Context, id: String, r: PluginResult): Boolean {
        val p = all.firstOrNull { it.id == id } ?: return false
        if (p.tracks.any { it.key == r.key }) return false
        if (SharedPlaylists.has(id)) {
            SharedPlaylists.editTracks(ctx, id) { now -> if (now.any { it.key == r.key }) now else now + r }
        } else {
            update(ctx, mine.map { if (it.id == id) it.copy(tracks = it.tracks + r) else it })
        }
        return true
    }

    fun removeTrack(ctx: Context, id: String, key: String) {
        if (SharedPlaylists.has(id)) {
            SharedPlaylists.editTracks(ctx, id) { now -> now.filterNot { it.key == key } }
        } else {
            update(ctx, mine.map { if (it.id == id) it.copy(tracks = it.tracks.filterNot { t -> t.key == key }) else it })
        }
    }
}

@Composable
internal fun NamePlaylistDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AppDialog(
        title = title,
        onDismiss = onDismiss,
        confirmText = "Save",
        onConfirm = { onDone(text) },
        icon = Icons.Rounded.QueueMusic,
    ) {
        AppTextField(
            value = text,
            onChange = { text = it },
            placeholder = "Playlist name",
            autoFocus = true,
            onDone = { onDone(text) },
        )
    }
}

/** Bottom sheet: pick a playlist for [track], or make a new one. */
@Composable
internal fun AddToPlaylistSheet(track: PluginResult, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Playlists.load(ctx)
    var naming by remember { mutableStateOf(false) }
    MinimalSheet(onDismiss) {
        Text(
            "Add to playlist",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 6.dp),
        )
        SheetRow(SheetOp(Icons.Rounded.Add, "New playlist") { naming = true })
        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
            Playlists.all.forEach { p ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .rippleClickable {
                            val added = Playlists.add(ctx, p.id, track)
                            Toast.makeText(ctx, if (added) "Added to ${p.name}" else "Already in ${p.name}", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.QueueMusic, null, tint = colors.onSurface.copy(alpha = 0.75f), modifier = Modifier.size(22.dp))
                    Column(Modifier.padding(start = 20.dp)) {
                        Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${p.tracks.size} ${if (p.tracks.size == 1) "song" else "songs"}",
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    if (naming) {
        NamePlaylistDialog("New playlist", "", onDismiss = { naming = false }) { name ->
            val p = Playlists.create(ctx, name)
            Playlists.add(ctx, p.id, track)
            Toast.makeText(ctx, "Added to ${p.name}", Toast.LENGTH_SHORT).show()
            naming = false
            onDismiss()
        }
    }
}

/** What an import ended with. */
private sealed interface ImportOutcome {
    data class Made(val playlistId: String) : ImportOutcome
    data class Single(val track: PluginResult) : ImportOutcome
    data class Fail(val message: String) : ImportOutcome
}

/**
 * Shared import card: icon badge, link input with Paste / clear, a progress bar with a status line and the error.
 * [run] does the work for the pasted text and reports progress text as it goes.
 */
@Composable
private fun ImportLinkDialog(
    title: String,
    hint: String,
    placeholder: String,
    icon: ImageVector,
    onDismiss: () -> Unit,
    onPlaylist: (String) -> Unit,
    run: suspend (text: String, progress: (String) -> Unit) -> ImportOutcome,
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(error) {
        if (error.isNotEmpty()) {
            shake.snapTo(0f)
            shake.animateTo(0f, keyframes {
                durationMillis = 360
                -10f at 50
                10f at 120
                -6f at 190
                4f at 260
                0f at 360
            })
        }
    }
    var track by remember { mutableStateOf<PluginResult?>(null) }

    val picked = track
    if (picked != null) {
        AddToPlaylistSheet(picked, onDismiss)
        return
    }

    fun go() {
        if (busy || text.isBlank()) return
        busy = true
        error = ""
        status = ""
        scope.launch {
            try {
                when (val out = run(text, { status = it })) {
                    is ImportOutcome.Made -> {
                        // short success tick before the card closes
                        status = ""
                        done = true
                        delay(550)
                        onPlaylist(out.playlistId)
                    }
                    is ImportOutcome.Single -> track = out.track
                    is ImportOutcome.Fail -> error = out.message
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load it: ${(e.message ?: "check your connection").take(80)}"
            }
            busy = false
        }
    }

    AppDialog(
        title = title,
        hint = hint,
        icon = icon,
        onDismiss = onDismiss,
        confirmText = when {
            done -> "Imported \u2713"
            busy -> "Importing\u2026"
            else -> "Import"
        },
        confirmEnabled = !busy && !done && text.isNotBlank(),
        dismissEnabled = !busy,
        onConfirm = { go() },
    ) {
        AppTextField(
            value = text,
            onChange = { text = it; error = "" },
            placeholder = placeholder,
            leadingIcon = Icons.Rounded.Link,
            enabled = !busy,
            autoFocus = true,
            showPaste = true,
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
            onDone = { go() },
            modifier = Modifier.graphicsLayer { translationX = shake.value.dp.toPx() },
        )
        AnimatedVisibility(
            visible = busy && !done,
            enter = fadeIn(tween(Motion.Medium)) + expandVertically(tween(Motion.Medium, easing = Motion.EaseOut)),
            exit = fadeOut(tween(Motion.Quick)) + shrinkVertically(tween(Motion.Quick)),
        ) {
            Column {
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(status, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        AnimatedVisibility(
            visible = error.isNotEmpty(),
            enter = fadeIn(tween(Motion.Medium)) + expandVertically(tween(Motion.Medium, easing = Motion.EaseOut)),
            exit = fadeOut(tween(Motion.Quick)) + shrinkVertically(tween(Motion.Quick)),
        ) {
            Column {
                Spacer(Modifier.height(10.dp))
                Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        }
    }
}

private suspend fun importYouTube(ctx: Context, text: String): ImportOutcome {
    val link = NewPipeResolver.parseYouTubeLink(text)
        ?: return ImportOutcome.Fail("That is not a YouTube or YouTube Music link")
    return when (link) {
        is NewPipeResolver.YtLink.Collection -> {
            val pl = NewPipeResolver.playlist(link.id)
            if (pl.tracks.isEmpty()) {
                ImportOutcome.Fail("No songs found in that playlist. Is it private?")
            } else {
                val p = Playlists.createWith(ctx, pl.name, pl.tracks)
                Toast.makeText(ctx, "Imported ${pl.tracks.size} songs", Toast.LENGTH_SHORT).show()
                ImportOutcome.Made(p.id)
            }
        }
        is NewPipeResolver.YtLink.Track -> {
            val r = NewPipeResolver.trackInfo(link.id)
            if (r == null) ImportOutcome.Fail("Could not load that song") else ImportOutcome.Single(r)
        }
    }
}

private suspend fun importSpotify(ctx: Context, text: String, progress: (String) -> Unit): ImportOutcome {
    var link = SpotifyImport.parse(text)
    if (link == null && SpotifyImport.isShort(text)) {
        progress("Opening link\u2026")
        link = SpotifyImport.expand(text)?.let { SpotifyImport.parse(it) }
    }
    if (link == null) return ImportOutcome.Fail("That is not a Spotify playlist, album or song link")
    progress("Reading Spotify\u2026")
    val loaded = SpotifyImport.load(link)
    if (loaded.items.isEmpty()) return ImportOutcome.Fail("No songs found. Is the playlist private?")
    val found = SpotifyImport.resolveAll(loaded.items) { done, total -> progress("Matching songs $done / $total") }
    if (found.isEmpty()) return ImportOutcome.Fail("Could not match those songs on YouTube Music")
    if (link.type == "track") return ImportOutcome.Single(found.first())
    val p = Playlists.createWith(ctx, loaded.name, found)
    Toast.makeText(ctx, "Imported ${found.size} of ${loaded.items.size} songs", Toast.LENGTH_SHORT).show()
    return ImportOutcome.Made(p.id)
}

/**
 * Paste a YouTube / YouTube Music link. A playlist link becomes a new playlist with all its songs;
 * a song link opens the "Add to playlist" sheet for that song.
 */
@Composable
internal fun ImportYouTubeDialog(onDismiss: () -> Unit, onPlaylist: (String) -> Unit) {
    val ctx = LocalContext.current
    ImportLinkDialog(
        title = "Import from YouTube",
        hint = "Playlist or song link",
        placeholder = "Paste a playlist or song link",
        icon = Icons.Rounded.Link,
        onDismiss = onDismiss,
        onPlaylist = onPlaylist,
    ) { text, _ -> importYouTube(ctx, text) }
}

/**
 * Paste a public Spotify playlist, album or song link. The songs are matched on YouTube Music (up to 100),
 * so the new playlist plays like any other one.
 */
@Composable
internal fun ImportSpotifyDialog(onDismiss: () -> Unit, onPlaylist: (String) -> Unit) {
    val ctx = LocalContext.current
    ImportLinkDialog(
        title = "Import from Spotify",
        hint = "Public playlist, album or song link",
        placeholder = "Paste a Spotify link",
        icon = Icons.Rounded.LibraryMusic,
        onDismiss = onDismiss,
        onPlaylist = onPlaylist,
    ) { text, progress -> importSpotify(ctx, text, progress) }
}
