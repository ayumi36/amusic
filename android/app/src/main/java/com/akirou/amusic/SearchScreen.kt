package com.akirou.amusic

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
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

/** A browse card under the popular artists: tap to search [query]. */
private data class GenreCard(val title: String, val query: String, val color: Color)

private val GenreCards = listOf(
    GenreCard("Hindi", "bollywood hits", Color(0xFFD81B60)),
    GenreCard("Punjabi", "punjabi hits", Color(0xFFEF6C00)),
    GenreCard("Tamil", "tamil hits", Color(0xFF8E24AA)),
    GenreCard("Telugu", "telugu hits", Color(0xFF00897B)),
    GenreCard("K-Pop", "kpop hits", Color(0xFF5E35B1)),
    GenreCard("Anime", "anime openings", Color(0xFF1E88E5)),
    GenreCard("Lo-fi", "lofi beats", Color(0xFF3949AB)),
    GenreCard("Hip-Hop", "hip hop hits", Color(0xFF6D4C41)),
    GenreCard("Pop", "pop hits", Color(0xFFEC407A)),
    GenreCard("Rock", "rock classics", Color(0xFFC62828)),
    GenreCard("Workout", "workout music", Color(0xFF2E7D32)),
    GenreCard("Romance", "romantic songs", Color(0xFFAD1457)),
    GenreCard("Party", "party songs", Color(0xFFFF8F00)),
    GenreCard("Chill", "chill vibes", Color(0xFF00838F)),
)

/** Cover picture for each browse card (first result of its search). Saved on the device, so it is fetched only once. */
private object CardCovers {
    private const val KEY = "search_card_covers"
    val urls = mutableStateMapOf<String, String>()
    private var loaded = false
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val o = JSONObject(prefs(ctx).getString(KEY, "{}"))
            o.keys().forEach { urls[it] = o.getString(it) }
        }
    }

    private fun save(ctx: Context) {
        val o = JSONObject()
        urls.forEach { (k, v) -> o.put(k, v) }
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    suspend fun fill(ctx: Context) {
        for (card in GenreCards) {
            if (urls[card.title] != null) continue
            val art = try {
                NewPipeResolver.searchSongs(card.query).firstOrNull { it.art.isNotBlank() }?.art
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (art != null) {
                urls[card.title] = art
                save(ctx)
            }
        }
    }
}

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
        Modifier.fillMaxWidth().heightIn(min = 44.dp).rippleClickable(onClick = onClick).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.onSurface, modifier = Modifier.padding(end = 18.dp).size(22.dp))
        Text(text, Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onFill != null) {
            IconButton(onClick = onFill, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.NorthWest, "Use", tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Set by the Home search pill: the Search tab then opens with its field focused and the keyboard up. */
internal var searchFocusPending = false

/** Slim search pill (the stock TextField is always 56dp tall). */
@Composable
internal fun CompactSearchField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "Search songs or paste a Spotify link",
    startPadding: Dp = 16.dp,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onSearch: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = startPadding, end = 16.dp).height(44.dp)
            .clip(RoundedCornerShape(22.dp)).background(colors.surfaceVariant).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, color = colors.onSurfaceVariant, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.onSurface, fontSize = 15.sp),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .onFocusChanged { onFocusChange(it.isFocused) },
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = { onChange("") }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.Close, "Clear", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}

/** Browse card: colour gradient, title top-left, a tilted cover tucked into the bottom-right corner. */
@Composable
private fun GenreTile(card: GenreCard, cover: String, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, cover) {
        value = if (cover.isBlank()) null else Covers.fromUrl(ctx, cover, 240)
    }
    Box(
        modifier.height(100.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(card.color, lerp(card.color, Color.Black, 0.45f))))
            .clickable(onClick = onClick),
    ) {
        Text(
            card.title,
            Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 12.dp),
            color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
        )
        Box(
            Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 12.dp).size(76.dp).rotate(24f)
                .shadow(10.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.12f)),
        ) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }
}

/** "Recent" list (songs played from Search) with a Clear all button. */
private fun LazyListScope.recentSection(
    vm: AppVm,
    recents: List<Pair<String, PluginResult>>,
    loadingKey: String?,
    colors: ColorScheme,
    onOpen: (MusicPlugin, PluginResult) -> Unit,
    onRemove: (String, String) -> Unit,
    onClear: () -> Unit,
) {
    if (recents.isEmpty()) return
    item {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SearchHeader("Recent") }
            TextButton(onClick = onClear) { Text("Clear all") }
        }
    }
    items(recents, key = { it.first + it.second.key }) { (pid, r) ->
        val plugin = Plugins.all.firstOrNull { it.id == pid }
        if (plugin != null) {
            TrackRow(
                title = r.title,
                subtitle = subtitleOf(plugin, r),
                vid = if (plugin.id == YT_PLUGIN) r.key else "",
                onClick = { onOpen(plugin, r) },
                leading = { UrlArt(r.art) },
            ) {
                if (loadingKey == plugin.id + r.key) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 2.dp)
                } else {
                    if (plugin.category != "Metadata") {
                        val fav = vm.isFavOnline(pid, r.key)
                        IconButton(onClick = { vm.toggleFavOnline(pid, r) }) {
                            Icon(
                                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if (fav) "Remove from Favourites" else "Add to Favourites",
                                tint = if (fav) colors.primary else colors.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { onRemove(pid, r.key) }) {
                        Icon(Icons.Rounded.Close, "Remove", tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineSearchScreen(vm: AppVm, goArtist: (String) -> Unit = {}, openMenu: () -> Unit = {}) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val active = remember { Plugins.all.filter { it.canInstall && it.id in Plugins.installed(context) } }
    var searching by remember { mutableStateOf(false) }
    val searchCache = remember { HashMap<String, Pair<List<Pair<MusicPlugin, PluginResult>>, ArtistHit?>>() }
    var loadingKey by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<Pair<MusicPlugin, PluginResult>?>(null) }
    var recents by remember { mutableStateOf(Recents.load(context)) }
    var focused by remember { mutableStateOf(false) }
    CardCovers.load(context)
    // shown instantly from the saved copy; refreshed only when it is old
    val popularArtists by produceState<List<ArtistInfo>>(ArtistRepo.cachedTrending(context)) {
        val fresh = runCatching { ArtistRepo.trending(context) }.getOrDefault(emptyList())
        if (fresh.isNotEmpty()) value = fresh
    }
    LaunchedEffect(Unit) { CardCovers.fill(context) }

    val ids = active.map { it.id }.toSet()
    val shown = SearchState.results.filter { it.first.id in ids }
    val typing = SearchState.query.isNotBlank()

    // tapping the field (or typing) takes Search full screen: the title row folds away with a bouncy spring
    val fullscreen = focused || typing
    val hide by animateFloatAsState(
        if (fullscreen) 1f else 0f,
        spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "searchHeader",
    )
    val wobble = remember { Animatable(1f) }
    val fieldStart by animateDpAsState(if (fullscreen) 8.dp else 16.dp, label = "fieldStart")
    var firstRun by remember { mutableStateOf(true) }
    LaunchedEffect(fullscreen) {
        if (firstRun) { firstRun = false; return@LaunchedEffect } // no wobble just for opening the tab
        wobble.snapTo(0.94f)
        wobble.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
    }
    // Popular searches are fixed when the screen opens (saved list, instantly), so they never swap under the finger
    val popularTop = remember {
        ArtistRepo.cachedTrending(context).take(5).map { cleanArtist(it.name) }
            .ifEmpty { listOf("Arijit Singh", "Pritam", "Diljit Dosanjh", "The Weeknd", "Taylor Swift") }
    }
    val fieldFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        if (searchFocusPending) {
            searchFocusPending = false
            delay(120) // let the tab settle first
            runCatching { fieldFocus.requestFocus() }
            keyboard?.show()
        }
    }
    BackHandler(enabled = fullscreen) { focus.clearFocus(); SearchState.query = "" }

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
        val cached = searchCache[q]
        if (cached != null) { // typed before (backspacing): swap back at once
            SearchState.results = cached.first
            SearchState.artist = cached.second
            SearchState.searchedFor = q
            searching = false
            message = ""
            return@LaunchedEffect
        }
        // the old results stay on screen until the new ones are ready, then they cross-fade
        searching = true
        message = ""
        delay(120)
        var failed = ""
        // looked up alongside the songs; both are swapped in together
        val artistJob = async {
            if (q.length < 2 || q.startsWith("http")) return@async null
            try {
                // no song check here: fetching an artist's songs is what made this slow
                NewPipeResolver.searchArtists(q).firstOrNull()?.takeIf { it.subs >= 10_000L }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        // all sources at the same time, not one after another
        val res = active.map { p ->
            async {
                try {
                    p.search(q).map { p to it }
                } catch (e: CancellationException) {
                    throw e // a newer keystroke replaced this search: not an error
                } catch (e: Exception) {
                    failed = "${p.name}: ${e.javaClass.simpleName} ${e.message.orEmpty().take(150)}"
                    emptyList()
                }
            }
        }.flatMap { it.await() }.distinctBy { it.first.id + it.second.key }
        // a slow artist lookup is dropped instead of holding the songs back
        val artist = kotlinx.coroutines.withTimeoutOrNull(600L) { artistJob.await() }
        artistJob.cancel()
        SearchState.artist = artist
        SearchState.results = res
        SearchState.searchedFor = q
        if (failed.isEmpty() && res.isNotEmpty()) {
            if (searchCache.size >= 30) searchCache.clear()
            searchCache[q] = res to artist
        }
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
        Box(
            Modifier.fillMaxWidth()
                .layout { m, c ->
                    val p = m.measure(c)
                    val h = (p.height * (1f - hide.coerceAtLeast(-0.25f))).toInt().coerceAtLeast(0)
                    layout(p.width, h) { p.placeRelative(0, h - p.height) }
                }
                .clipToBounds()
                .graphicsLayer { alpha = (1f - hide).coerceIn(0f, 1f) },
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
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
                Text("Search", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(visible = fullscreen) {
                Box(
                    Modifier.padding(start = 8.dp).size(40.dp).clip(CircleShape).background(colors.surfaceVariant)
                        .popClickable { focus.clearFocus(); SearchState.query = "" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.ChevronLeft, "Back", tint = colors.onSurface) }
            }
            Box(Modifier.weight(1f).graphicsLayer { scaleX = wobble.value; scaleY = wobble.value }) {
                CompactSearchField(
                    SearchState.query,
                    { SearchState.query = it },
                    onFocusChange = { focused = it },
                    startPadding = fieldStart,
                    focusRequester = fieldFocus,
                ) { focus.clearFocus() }
            }
        }
        val note = if (active.isEmpty()) "Install a plugin from the Profile tab" else if (typing) message else ""
        if (note == "No results") {
            EmptyState(
                EmptyArt.Search,
                "No results",
                "Nothing found for \"${SearchState.query.trim()}\". Check the spelling or try something else.",
                compact = SearchState.suggestions.isNotEmpty(),
            )
        } else if (note.isNotEmpty()) {
            Text(note, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = colors.onSurfaceVariant)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp + LocalNavInset.current),
        ) {
            if (!typing && focused) {
                // ---- field tapped, nothing typed: top 5 popular, then recent plays ----
                item { SearchHeader("Popular") }
                items(popularTop, key = { "pop:" + it }) { s ->
                    SuggestionRow(s, Icons.Rounded.TrendingUp, onClick = { searchFor(s) })
                }
                recentSection(
                    vm, recents, loadingKey, colors,
                    onOpen = { p, r -> open(p, r) },
                    onRemove = { pid, key -> recents = Recents.remove(context, pid, key) },
                    onClear = { Recents.clear(context); recents = emptyList() },
                )
            } else if (!typing) {
                // ---- nothing typed yet: recent plays, popular searches, popular artists ----
                recentSection(
                    vm, recents, loadingKey, colors,
                    onOpen = { p, r -> open(p, r) },
                    onRemove = { pid, key -> recents = Recents.remove(context, pid, key) },
                    onClear = { Recents.clear(context); recents = emptyList() },
                )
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
                item { SearchHeader("Browse all") }
                items(GenreCards.chunked(2)) { pair ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { c ->
                            GenreTile(c, CardCovers.urls[c.title].orEmpty(), Modifier.weight(1f)) { searchFor(c.query) }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                // ---- typing: suggestions, then the artist, then songs ----
                items(SearchState.suggestions) { s ->
                    SuggestionRow(s, Icons.Rounded.Search, onClick = { searchFor(s) }, onFill = { SearchState.query = s })
                }
                // the artist sits just above their first song, or on top when none of the songs is theirs
                val artistHit = SearchState.artist
                val artistAt = if (artistHit == null) 0 else {
                    val name = cleanArtist(artistHit.name)
                    if (name.equals(SearchState.searchedFor, ignoreCase = true)) 0
                    else shown.indexOfFirst { it.second.subtitle.contains(name, ignoreCase = true) }.coerceAtLeast(0)
                }
                fun songRows(list: List<Pair<MusicPlugin, PluginResult>>) {
                    items(list, key = { "song:" + it.first.id + it.second.key }) { (plugin, result) ->
                        val meta = plugin.category == "Metadata"
                        val fav = vm.isFavOnline(plugin.id, result.key)
                        Box(
                            Modifier.animateItem(
                                fadeInSpec = androidx.compose.animation.core.tween(140),
                                placementSpec = null,
                                fadeOutSpec = androidx.compose.animation.core.tween(90),
                            ),
                        ) {
                            TrackRow(
                                title = result.title,
                                subtitle = subtitleOf(plugin, result),
                                vid = if (plugin.id == YT_PLUGIN) result.key else "",
                                onClick = { open(plugin, result) },
                                leading = { UrlArt(result.art) },
                            ) {
                                if (loadingKey == plugin.id + result.key) {
                                    CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 2.dp)
                                } else {
                                    if (!meta) {
                                        IconButton(onClick = { vm.toggleFavOnline(plugin.id, result) }) {
                                            Icon(
                                                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                if (fav) "Remove from Favourites" else "Add to Favourites",
                                                tint = if (fav) colors.primary else colors.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    IconButton(onClick = { sheet = plugin to result }) {
                                        Icon(Icons.Rounded.MoreVert, "More", tint = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                songRows(shown.take(artistAt))
                SearchState.artist?.let { a ->
                    item {
                        Row(
                            Modifier.fillMaxWidth().rippleClickable { goArtist(cleanArtist(a.name)) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 16.dp),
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
                songRows(shown.drop(artistAt))
            }
        }
    }

    sheet?.let { (plugin, result) ->
        if (plugin.category == "Metadata") {
            SongSheet(
                onDismiss = { sheet = null },
                title = result.title,
                subtitle = subtitleOf(plugin, result),
                ops = listOf(
                    SheetOp(Icons.AutoMirrored.Rounded.OpenInNew, "Open") { sheet = null; open(plugin, result) },
                ),
            ) { UrlArt(result.art) }
        } else {
            OnlineTrackSheet(
                vm,
                result,
                onDismiss = { sheet = null },
                onPlay = { open(plugin, result) },
                goArtist = { name -> goArtist(name) },
                pluginId = plugin.id,
            )
        }
    }
}
