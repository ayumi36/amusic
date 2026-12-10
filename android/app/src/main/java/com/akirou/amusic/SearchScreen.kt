package com.akirou.amusic

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Shown when the search box is empty. */
private val PopularSearches = listOf(
    "trending songs", "arijit singh", "lofi beats", "taylor swift",
    "anime openings", "punjabi hits", "gym workout", "bollywood romantic",
)

/** Kept outside the composable so results survive tab switches. */
private object SearchState {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Pair<MusicPlugin, PluginResult>>>(emptyList())
    var suggestions by mutableStateOf<List<String>>(emptyList())
    var artist by mutableStateOf<ArtistHit?>(null)
    var searchedFor by mutableStateOf("")
}

/** Songs the user played from Search, newest first, saved on the device. */
private object Recents {
    private const val KEY = "search_recent_plays"
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun load(ctx: Context): List<Pair<String, PluginResult>> = runCatching {
        val a = JSONArray(prefs(ctx).getString(KEY, "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            o.getString("p") to PluginResult(
                title = o.optString("t"),
                subtitle = o.optString("s"),
                key = o.getString("k"),
                album = o.optString("al"),
                art = o.optString("a"),
                durationSec = o.optLong("d"),
            )
        }
    }.getOrDefault(emptyList())

    private fun save(ctx: Context, list: List<Pair<String, PluginResult>>) {
        val a = JSONArray()
        list.forEach { (p, r) ->
            a.put(
                JSONObject().put("p", p).put("t", r.title).put("s", r.subtitle).put("k", r.key)
                    .put("al", r.album).put("a", r.art).put("d", r.durationSec),
            )
        }
        prefs(ctx).edit().putString(KEY, a.toString()).apply()
    }

    fun add(ctx: Context, pluginId: String, r: PluginResult): List<Pair<String, PluginResult>> {
        val list = (listOf(pluginId to r) + load(ctx).filterNot { it.first == pluginId && it.second.key == r.key }).take(15)
        save(ctx, list)
        return list
    }

    fun remove(ctx: Context, pluginId: String, key: String): List<Pair<String, PluginResult>> {
        val list = load(ctx).filterNot { it.first == pluginId && it.second.key == key }
        save(ctx, list)
        return list
    }

    fun clear(ctx: Context) = save(ctx, emptyList())
}

/** Live "as you type" suggestions (the same ones YouTube shows). */
private suspend fun fetchSuggestions(q: String): List<String> = withContext(Dispatchers.IO) {
    val c = URL("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=${Uri.encode(q)}")
        .openConnection() as HttpURLConnection
    c.connectTimeout = 5000
    c.readTimeout = 5000
    c.setRequestProperty("User-Agent", "AMusic/0.2")
    try {
        val body = c.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONArray(body).getJSONArray(1)
        (0 until arr.length()).map { arr.getString(it) }.take(5)
    } finally {
        c.disconnect()
    }
}

private fun subtitleOf(plugin: MusicPlugin, result: PluginResult): String =
    if (plugin.category == "Metadata") result.subtitle
    else listOf("Song", result.subtitle).filter { it.isNotBlank() }.joinToString(" \u2022 ")

@Composable
private fun SearchCircleArt(url: String, size: Dp) {
    val colors = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, url) {
        value = if (url.isBlank()) null else Covers.fromUrl(ctx, url, 240)
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(colors.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } ?: Icon(Icons.Rounded.Person, null, tint = colors.onPrimaryContainer)
    }
}

@Composable
private fun SearchHeader(text: String) {
    Text(
        text,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SuggestionRow(text: String, icon: ImageVector, onClick: () -> Unit, onFill: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.onSurface, modifier = Modifier.padding(end = 20.dp))
        Text(text, Modifier.weight(1f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onFill != null) {
            IconButton(onClick = onFill) { Icon(Icons.Rounded.NorthWest, "Use", tint = colors.onSurfaceVariant) }
        } else {
            Spacer(Modifier.height(48.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineSearchScreen(vm: AppVm, goArtist: (String) -> Unit = {}) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val active = remember { Plugins.all.filter { it.canInstall && it.id in Plugins.installed(context) } }
    var searching by remember { mutableStateOf(false) }
    var loadingKey by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<Pair<MusicPlugin, PluginResult>?>(null) }
    var recents by remember { mutableStateOf(Recents.load(context)) }
    val popularArtists by produceState(emptyList<ArtistInfo>()) {
        value = runCatching { ArtistRepo.trending(context) }.getOrDefault(emptyList())
    }

    val ids = active.map { it.id }.toSet()
    val shown = SearchState.results.filter { it.first.id in ids }
    val typing = SearchState.query.isNotBlank()

    // suggestions appear almost instantly while typing
    LaunchedEffect(SearchState.query) {
        val q = SearchState.query.trim()
        if (q.isEmpty()) {
            SearchState.suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(150)
        SearchState.suggestions = try {
            fetchSuggestions(q)
        } catch (e: CancellationException) {
            throw e // a newer keystroke replaced this search: not an error
        } catch (e: Exception) {
            emptyList()
        }
    }

    // results load while typing too (small pause so we do not search on every single key)
    LaunchedEffect(SearchState.query) {
        val q = SearchState.query.trim()
        if (q.isEmpty()) {
            SearchState.results = emptyList()
            SearchState.artist = null
            SearchState.searchedFor = ""
            searching = false
            message = ""
            return@LaunchedEffect
        }
        if (q == SearchState.searchedFor) return@LaunchedEffect // coming back to the tab: keep what we have
        if (active.isEmpty()) return@LaunchedEffect
        delay(400)
        searching = true
        message = ""
        var failed = ""
        val artistJob = async {
            if (q.length >= 3 && !q.startsWith("http")) runCatching { NewPipeResolver.searchArtists(q).firstOrNull() }.getOrNull() else null
        }
        val res = active.flatMap { p ->
            try {
                p.search(q).map { p to it }
            } catch (e: CancellationException) {
                throw e // a newer keystroke replaced this search: not an error
            } catch (e: Exception) {
                failed = "${p.name}: ${e.javaClass.simpleName} ${e.message.orEmpty().take(150)}"
                emptyList()
            }
        }
        SearchState.results = res
        SearchState.artist = artistJob.await()
        SearchState.searchedFor = q
        searching = false
        message = when {
            failed.isNotEmpty() -> failed
            res.isEmpty() -> "No results"
            else -> ""
        }
    }

    fun open(plugin: MusicPlugin, result: PluginResult) {
        if (loadingKey != null) return
        if (plugin.category != "Metadata") recents = Recents.add(context, plugin.id, result)
        if (plugin.openResult(context, result)) return
        scope.launch {
            loadingKey = plugin.id + result.key
            val list = runCatching { plugin.tracks(result) }.getOrDefault(emptyList())
            loadingKey = null
            message = if (list.isEmpty()) "Nothing playable here" else ""
            if (list.isNotEmpty()) vm.playOnline(list)
        }
    }

    fun searchFor(text: String) {
        focus.clearFocus()
        SearchState.query = text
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
                    IconButton(onClick = { SearchState.query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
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
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        val note = if (active.isEmpty()) "Install a plugin from the Profile tab" else if (typing) message else ""
        if (note.isNotEmpty()) {
            Text(note, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = colors.onSurfaceVariant)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp),
        ) {
            if (!typing) {
                // ---- nothing typed yet: recent plays, popular searches, popular artists ----
                if (recents.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SearchHeader("Recent") }
                            TextButton(onClick = { Recents.clear(context); recents = emptyList() }) { Text("Clear all") }
                        }
                    }
                    items(recents, key = { it.first + it.second.key }) { (pid, r) ->
                        val plugin = Plugins.all.firstOrNull { it.id == pid }
                        if (plugin != null) {
                            TrackRow(
                                title = r.title,
                                subtitle = subtitleOf(plugin, r),
                                onClick = { open(plugin, r) },
                                leading = { UrlArt(r.art) },
                            ) {
                                if (loadingKey == plugin.id + r.key) {
                                    CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 2.dp)
                                } else {
                                    IconButton(onClick = { recents = Recents.remove(context, pid, r.key) }) {
                                        Icon(Icons.Rounded.Close, "Remove", tint = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                item { SearchHeader("Popular searches") }
                items(PopularSearches) { s ->
                    SuggestionRow(s, Icons.Rounded.TrendingUp, onClick = { searchFor(s) })
                }
                if (popularArtists.isNotEmpty()) {
                    item { SearchHeader("Popular artists") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(popularArtists, key = { it.id }) { a ->
                                Column(
                                    Modifier.width(96.dp).clickable { goArtist(a.name) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    SearchCircleArt(a.image, 96.dp)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        cleanArtist(a.name),
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // ---- typing: suggestions, then the artist, then songs ----
                items(SearchState.suggestions) { s ->
                    SuggestionRow(s, Icons.Rounded.Search, onClick = { searchFor(s) }, onFill = { SearchState.query = s })
                }
                SearchState.artist?.let { a ->
                    item {
                        Row(
                            Modifier.fillMaxWidth().clickable { goArtist(cleanArtist(a.name)) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SearchCircleArt(a.image, 56.dp)
                            Column(Modifier.padding(start = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        cleanArtist(a.name),
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(
                                        Icons.Rounded.Verified,
                                        "Verified artist",
                                        tint = androidx.compose.ui.graphics.Color(0xFF3DDC84),
                                        modifier = Modifier.padding(start = 6.dp).size(18.dp),
                                    )
                                }
                                Text("Artist", fontSize = 13.sp, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (searching && shown.isEmpty()) item { TrackRowsSkeleton(6, 68.dp) }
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
