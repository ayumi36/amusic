package com.akirou.amusic

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL

private data class SpList(val id: String, val name: String, val tracks: List<Pair<String, String>>)

/** Reads Spotify's public embed page. No login; public playlists only. */
private suspend fun loadPlaylist(id: String): SpList = withContext(Dispatchers.IO) {
    val c = URL("https://open.spotify.com/embed/playlist/$id").openConnection()
    c.connectTimeout = 15000
    c.readTimeout = 20000
    val html = c.getInputStream().bufferedReader().use { it.readText() }
    val json = html.substringAfter("id=\"__NEXT_DATA__\"").substringAfter('>').substringBefore("</script>")
    val e = JSONObject(json).getJSONObject("props").getJSONObject("pageProps")
        .getJSONObject("state").getJSONObject("data").getJSONObject("entity")
    val list = e.getJSONArray("trackList")
    SpList(id, e.optString("name", "Playlist"), (0 until list.length()).map {
        val t = list.getJSONObject(it)
        t.optString("title") to t.optString("subtitle")
    })
}

@Composable
fun SpotifySection(vm: AppVm) {
    val prefs = LocalContext.current.getSharedPreferences("amusic", Context.MODE_PRIVATE)
    val scope = rememberCoroutineScope()
    var ids by remember { mutableStateOf(prefs.getStringSet("sp_lists", emptySet()).orEmpty().toSet()) }
    var lists by remember { mutableStateOf<List<SpList>>(emptyList()) }
    var open by remember { mutableStateOf<SpList?>(null) }
    var link by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    fun save(next: Set<String>) {
        ids = next
        prefs.edit().putStringSet("sp_lists", next).apply()
    }
    LaunchedEffect(ids) {
        lists = ids.mapNotNull { runCatching { loadPlaylist(it) }.getOrNull() }
    }

    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
        Text("Spotify playlists", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        lists.forEach { l ->
            ListItem(
                headlineContent = { Text(l.name) },
                supportingContent = { Text("${l.tracks.size} songs") },
                modifier = Modifier.clickable { status = ""; open = l },
            )
        }
        OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Paste a public playlist link") })
        TextButton(onClick = {
            val id = Regex("playlist[/:]([A-Za-z0-9]{10,})").find(link)?.groupValues?.get(1)
            if (id == null) status = "Not a playlist link"
            else scope.launch {
                status = "Loading..."
                runCatching { loadPlaylist(id) }
                    .onSuccess { save(ids + id); link = ""; status = "" }
                    .onFailure { status = "Could not load: ${it.message}" }
            }
        }) { Text("Add") }
        if (open == null && status.isNotEmpty()) Text(status)
    }

    open?.let { l ->
        AlertDialog(
            onDismissRequest = { open = null; status = "" },
            title = { Text(l.name) },
            text = {
                Column {
                    if (status.isNotEmpty()) Text(status)
                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(l.tracks) { (title, artist) ->
                            ListItem(
                                headlineContent = { Text(title) },
                                supportingContent = { Text(artist) },
                                modifier = Modifier.clickable {
                                    scope.launch {
                                        status = "Finding $title..."
                                        status = runCatching {
                                            val hit = NewPipeResolver.searchSongs("$title $artist").first()
                                            vm.playOnline(listOf(NewPipeResolver.resolveAudio(hit.key, artist)!!))
                                            ""
                                        }.getOrElse { "Could not play: ${it.message}" }
                                    }
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = null; status = "" }) { Text("Close") } },
            dismissButton = { TextButton(onClick = { save(ids - l.id); open = null }) { Text("Remove") } },
        )
    }
}
