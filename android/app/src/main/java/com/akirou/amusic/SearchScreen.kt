package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Kept outside the composable so results survive tab switches. */
private object SearchState {
    var query by mutableStateOf("")
    var filter by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<Pair<MusicPlugin, PluginResult>>>(emptyList())
}

@Composable
fun OnlineSearchScreen(vm: AppVm) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val active = remember { Plugins.all.filter { it.canInstall && it.id in Plugins.installed(context) } }
    var searching by remember { mutableStateOf(false) }
    var loadingKey by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }

    val ids = active.map { it.id }.toSet()
    val installedResults = SearchState.results.filter { it.first.id in ids }
    val filter = SearchState.filter?.takeIf { it in ids }
    val shown = installedResults.filter { filter == null || it.first.id == filter }

    fun search() {
        val q = SearchState.query.trim()
        if (q.isEmpty() || active.isEmpty() || searching) return
        focus.clearFocus()
        scope.launch {
            searching = true
            message = ""
            var failed = ""
            SearchState.results = active.flatMap { p ->
                runCatching { p.search(q).map { p to it } }.getOrElse { failed = "${p.name}: ${it.javaClass.simpleName} ${it.message.orEmpty().take(150)}"; emptyList() }
            }
            searching = false
            message = when {
                failed.isNotEmpty() -> failed
                SearchState.results.isEmpty() -> "No results"
                else -> ""
            }
        }
    }

    fun open(plugin: MusicPlugin, result: PluginResult) {
        if (loadingKey != null || plugin.openResult(context, result)) return
        scope.launch {
            loadingKey = plugin.id + result.key
            val list = runCatching { plugin.tracks(result) }.getOrDefault(emptyList())
            loadingKey = null
            message = if (list.isEmpty()) "Nothing playable here" else ""
            if (list.isNotEmpty()) vm.playOnline(list)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Search", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
        OutlinedTextField(
            value = SearchState.query,
            onValueChange = { SearchState.query = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            placeholder = { Text("Search songs or paste a Spotify link") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        if (active.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(filter == null, { SearchState.filter = null }, { Text("All") })
                }
                items(active) { p ->
                    FilterChip(filter == p.id, { SearchState.filter = p.id }, { Text(p.name) })
                }
            }
        }
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        val note = if (active.isEmpty()) "Install a plugin from the Profile tab" else message
        if (note.isNotEmpty()) {
            Text(note, Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(shown) { (plugin, result) ->
                PluginSongRow(plugin, result, loadingKey == plugin.id + result.key) { open(plugin, result) }
            }
        }
    }
}

@Composable
private fun PluginSongRow(plugin: MusicPlugin, result: PluginResult, loading: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            val art by produceState<android.graphics.Bitmap?>(null, result.art) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { loadUrlBitmap(result.art) }
            }
            art?.let {
                androidx.compose.foundation.Image(
                    it.asImageBitmap(), null, Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            } ?: Icon(Icons.Rounded.MusicNote, null, tint = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(result.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(result.subtitle, result.durationSec.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60, it % 60) }.orEmpty(), plugin.name).filter { it.isNotBlank() }.joinToString(" • "),
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            plugin.category == "Metadata" ->
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open", tint = colors.primary)
            else -> {
                if ("preview" in plugin.category) {
                    Text("30s", fontSize = 11.sp, color = colors.primary, modifier = Modifier.padding(end = 4.dp))
                }
                Icon(Icons.Rounded.PlayArrow, "Play", tint = colors.primary)
            }
        }
    }
}
