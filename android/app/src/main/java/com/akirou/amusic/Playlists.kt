package com.akirou.amusic

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    var all by mutableStateOf<List<Playlist>>(emptyList())
        private set
    private var loaded = false

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        all = runCatching {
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
        all = list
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
        update(ctx, listOf(p) + all)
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
        update(ctx, listOf(p) + all)
        return p
    }

    fun rename(ctx: Context, id: String, name: String) =
        update(ctx, all.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }) else it })

    fun delete(ctx: Context, id: String) = update(ctx, all.filterNot { it.id == id })

    /** False when the song is already in the playlist. */
    fun add(ctx: Context, id: String, r: PluginResult): Boolean {
        val p = all.firstOrNull { it.id == id } ?: return false
        if (p.tracks.any { it.key == r.key }) return false
        update(ctx, all.map { if (it.id == id) it.copy(tracks = it.tracks + r) else it })
        return true
    }

    fun removeTrack(ctx: Context, id: String, key: String) =
        update(ctx, all.map { if (it.id == id) it.copy(tracks = it.tracks.filterNot { t -> t.key == key }) else it })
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

/**
 * Paste a YouTube / YouTube Music link. A playlist link becomes a new playlist with all its songs;
 * a song link opens the "Add to playlist" sheet for that song.
 */
@Composable
internal fun ImportYouTubeDialog(onDismiss: () -> Unit, onPlaylist: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var track by remember { mutableStateOf<PluginResult?>(null) }

    val picked = track
    if (picked != null) {
        AddToPlaylistSheet(picked, onDismiss)
        return
    }

    fun go() {
        val link = NewPipeResolver.parseYouTubeLink(text)
        if (link == null) {
            error = "That is not a YouTube or YouTube Music link"
            return
        }
        busy = true
        error = ""
        scope.launch {
            try {
                when (link) {
                    is NewPipeResolver.YtLink.Collection -> {
                        val pl = NewPipeResolver.playlist(link.id)
                        if (pl.tracks.isEmpty()) {
                            error = "No songs found in that playlist. Is it private?"
                        } else {
                            val p = Playlists.createWith(ctx, pl.name, pl.tracks)
                            Toast.makeText(ctx, "Imported ${pl.tracks.size} songs", Toast.LENGTH_SHORT).show()
                            onPlaylist(p.id)
                        }
                    }
                    is NewPipeResolver.YtLink.Track -> {
                        val r = NewPipeResolver.trackInfo(link.id)
                        if (r == null) error = "Could not load that song" else track = r
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load it: ${(e.message ?: "check your connection").take(80)}"
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Import from YouTube") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = "" },
                    singleLine = true,
                    enabled = !busy,
                    placeholder = { Text("Paste a playlist or song link") },
                )
                if (busy) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy && text.isNotBlank(), onClick = { go() }) { Text("Import") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}
