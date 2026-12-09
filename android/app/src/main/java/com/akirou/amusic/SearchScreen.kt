package com.akirou.amusic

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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Kept outside the composable so results survive tab switches. */
private object SearchState {
    var query by mutableStateOf("")
    var filter by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<Pair<MusicPlugin, PluginResult>>>(emptyList())
}

private fun subtitleOf(plugin: MusicPlugin, result: PluginResult): String =
    if (plugin.category == "Metadata") result.subtitle
    else listOf("Song", result.subtitle).filter { it.isNotBlank() }.joinToString(" \u2022 ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineSearchScreen(vm: AppVm) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val active = remember { Plugins.all.filter { it.canInstall && it.id in Plugins.installed(context) } }
    var searching by remember { mutableStateOf(false) }
    var loadingKey by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<Pair<MusicPlugin, PluginResult>?>(null) }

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

    Column(Modifier.fillMaxSize()) {
        Text("Search", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        TextField(
            value = SearchState.query,
            onValueChange = { SearchState.query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            shape = RoundedCornerShape(28.dp),
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (SearchState.query.isNotEmpty()) {
                    IconButton(onClick = {
                        SearchState.query = ""
                        SearchState.results = emptyList()
                        message = ""
                    }) { Icon(Icons.Rounded.Close, "Clear") }
                }
            },
            placeholder = { Text("Search songs or paste a Spotify link") },
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedContainerColor = colors.surfaceVariant,
                unfocusedContainerColor = colors.surfaceVariant,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        if (active.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(filter == null, { SearchState.filter = null }, { Text("All") })
                }
                items(active) { p ->
                    FilterChip(filter == p.id, { SearchState.filter = p.id }, { Text(p.name) })
                }
            }
        }
        if (searching && shown.isEmpty()) TrackRowsSkeleton(6, 68.dp)
        else if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        val note = if (active.isEmpty()) "Install a plugin from the Profile tab" else message
        if (note.isNotEmpty()) {
            Text(note, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = colors.onSurfaceVariant)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(shown) { (plugin, result) ->
                val meta = plugin.category == "Metadata"
                val fav = vm.isFavOnline(plugin.id, result.key)
                TrackRow(
                    title = result.title,
                    subtitle = subtitleOf(plugin, result),
                    onClick = { open(plugin, result) },
                    leading = { UrlArt(result.art) },
                ) {
                    if (loadingKey == plugin.id + result.key) {
                        CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { sheet = plugin to result }) {
                            Icon(Icons.Rounded.MoreVert, "More", tint = colors.onSurfaceVariant)
                        }
                        if (!meta) {
                            IconButton(onClick = { vm.toggleFavOnline(plugin.id, result) }) {
                                Icon(
                                    if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    if (fav) "Remove from Favourites" else "Add to Favourites",
                                    tint = if (fav) colors.primary else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    sheet?.let { (plugin, result) ->
        val meta = plugin.category == "Metadata"
        val fav = vm.isFavOnline(plugin.id, result.key)
        ModalBottomSheet(onDismissRequest = { sheet = null }) {
            TrackRow(result.title, subtitleOf(plugin, result), {}, leading = { UrlArt(result.art) })
            Spacer(Modifier.height(8.dp))
            ListItem(
                headlineContent = { Text(if (meta) "Open" else "Play") },
                leadingContent = {
                    Icon(if (meta) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.PlayArrow, null)
                },
                modifier = Modifier.clickable { sheet = null; open(plugin, result) },
            )
            if (!meta) {
                ListItem(
                    headlineContent = { Text(if (fav) "Remove from Favourites" else "Add to Favourites") },
                    leadingContent = {
                        Icon(
                            if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            null,
                            tint = if (fav) colors.primary else LocalContentColor.current,
                        )
                    },
                    modifier = Modifier.clickable { vm.toggleFavOnline(plugin.id, result); sheet = null },
                )
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}
