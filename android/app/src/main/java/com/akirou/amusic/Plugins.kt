package com.akirou.amusic

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class PluginResult(
    val title: String,
    val subtitle: String,
    val key: String,
    val album: String = "",
)

data class SongPlugin(
    val id: String,
    val name: String,
    val description: String,
    val category: String,
    val repositoryUrl: String = "",
    val setupHint: String = "",
    val canInstall: Boolean = true,
)

/** AMusic's native provider contract. Metadata providers may open their official app/site instead of streaming. */
interface MusicPlugin {
    val id: String
    val name: String
    val description: String
    val category: String get() = "Audio"
    val repositoryUrl: String get() = ""
    val setupHint: String get() = ""
    val canInstall: Boolean get() = true

    suspend fun search(query: String): List<PluginResult>
    suspend fun tracks(result: PluginResult): List<Song>

    /** Return true when the result was handled outside AMusic (metadata-only providers). */
    fun openResult(context: Context, result: PluginResult): Boolean = false
}

private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 15000
    connection.readTimeout = 20000
    connection.setRequestProperty("User-Agent", "AMusic/0.2")
    try {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IOException("HTTP $code: ${body.take(180)}")
        body
    } finally {
        connection.disconnect()
    }
}

private suspend fun httpPostJson(url: String, body: JSONObject, headers: Map<String, String> = emptyMap()): String =
    withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 20000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("User-Agent", "AMusic/0.2")
        connection.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("HTTP $code: ${response.take(180)}")
            response
        } finally {
            connection.disconnect()
        }
    }

private fun onlineSong(
    url: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long = -1L,
): Song {
    val id = -(url.hashCode().toLong() and 0xffffffffL) - 1
    return Song(id, title, artist, album, 0L, durationMs, Uri.parse(url), 0L)
}

private fun JSONObject.text(key: String): String =
    when (val value = opt(key)) {
        null -> ""
        is JSONArray -> value.optString(0)
        else -> value.toString()
    }

private fun openExternal(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private object InternetArchive : MusicPlugin {
    override val id = "archive"
    override val name = "Internet Archive"
    override val description = "Netlabel releases and live concert recordings from archive.org"
    override val category = "Audio"

    override suspend fun search(query: String): List<PluginResult> {
        val clean = query.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val q = Uri.encode("($clean) AND collection:(netlabels OR etree)")
        val json = httpGet("https://archive.org/advancedsearch.php?q=$q&fl[]=identifier&fl[]=title&fl[]=creator&rows=20&output=json")
        val docs = JSONObject(json).getJSONObject("response").getJSONArray("docs")
        return (0 until docs.length()).map {
            val document = docs.getJSONObject(it)
            PluginResult(document.text("title"), document.text("creator"), document.text("identifier"))
        }
    }

    override suspend fun tracks(result: PluginResult): List<Song> {
        val base = "https://archive.org"
        val files = JSONObject(httpGet("$base/metadata/${result.key}")).getJSONArray("files")
        return (0 until files.length()).map { files.getJSONObject(it) }
            .filter { it.text("name").endsWith(".mp3", true) }
            .map {
                val file = it.text("name")
                onlineSong(
                    "$base/download/${result.key}/${Uri.encode(file, "/")}",
                    it.text("title").ifBlank { file },
                    result.subtitle,
                    result.title,
                )
            }
    }
}

private object RadioBrowser : MusicPlugin {
    override val id = "radio"
    override val name = "Radio Browser"
    override val description = "Live internet radio stations from radio-browser.info"
    override val category = "Audio"

    override suspend fun search(query: String): List<PluginResult> {
        val json = JSONArray(
            httpGet("https://de1.api.radio-browser.info/json/stations/search?name=${Uri.encode(query)}&limit=20&hidebroken=true&is_https=true&order=clickcount&reverse=true")
        )
        return (0 until json.length()).map { json.getJSONObject(it) }
            .filter { it.optInt("hls") == 0 }
            .map { PluginResult(it.text("name").trim(), it.text("country"), it.text("url_resolved")) }
    }

    override suspend fun tracks(result: PluginResult) =
        listOf(onlineSong(result.key, result.title, result.subtitle, "Radio"))
}

/**
 * Deezer's public catalogue exposes 30-second preview URLs. AMusic plays only that preview;
 * it does not attempt to unlock or fetch full tracks.
 */
private object DeezerPreview : MusicPlugin {
    override val id = "deezer"
    override val name = "Montanha Plugin Deezer"
    override val description = "Search the Deezer catalogue and play official 30-second previews."
    override val category = "Metadata + preview"

    override suspend fun search(query: String): List<PluginResult> {
        if (query.isBlank()) return emptyList()
        val root = JSONObject(httpGet("https://api.deezer.com/search?q=${Uri.encode(query)}&limit=25"))
        val data = root.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { index ->
            val track = data.optJSONObject(index) ?: return@mapNotNull null
            val preview = track.optString("preview").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            val artist = track.optJSONObject("artist")?.optString("name").orEmpty()
            val album = track.optJSONObject("album")?.optString("title").orEmpty()
            PluginResult(
                title = track.optString("title").ifBlank { "Unknown track" },
                subtitle = artist,
                key = preview,
                album = album,
            )
        }
    }

    override suspend fun tracks(result: PluginResult): List<Song> =
        listOf(onlineSong(result.key, result.title, result.subtitle, result.album, 30_000L))
}

/**
 * The Spotube YouTube Music plugin is a ZIPLINE metadata plugin. This native adapter makes
 * independent catalogue-search requests and opens the selected result in YouTube Music.
 * It does not download or extract YouTube audio.
 */
private object YouTubeMusicMetadata : MusicPlugin {
    override val id = "youtube-music"
    override val name = "YouTube Music"
    override val description = "Search YouTube Music tracks and open them in the official player."
    override val category = "Metadata"
    override val repositoryUrl = "https://github.com/piper-plumber/spotube-plugin-youtube-music"
    override val setupHint = "Metadata search only. Playback opens YouTube Music."

    override suspend fun search(query: String): List<PluginResult> {
        if (query.isBlank()) return emptyList()
        val payload = JSONObject().apply {
            put("context", JSONObject().put("client", JSONObject()
                .put("clientName", "WEB_REMIX")
                .put("clientVersion", "1.20250616.01.00")
                .put("hl", "en")
                .put("gl", "US")))
            put("query", query)
        }
        val response = JSONObject(
            httpPostJson(
                "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
                payload,
                mapOf("Origin" to "https://music.youtube.com", "Referer" to "https://music.youtube.com/"),
            )
        )
        val output = mutableListOf<PluginResult>()
        collectYouTubeItems(response, output)
        return output.distinctBy { it.key }.take(25)
    }

    override suspend fun tracks(result: PluginResult): List<Song> = emptyList()

    override fun openResult(context: Context, result: PluginResult): Boolean {
        if (result.key.isBlank()) return false
        openExternal(context, "https://music.youtube.com/watch?v=${Uri.encode(result.key)}")
        return true
    }

    private fun collectYouTubeItems(value: Any?, output: MutableList<PluginResult>) {
        when (value) {
            is JSONObject -> {
                val renderer = value.optJSONObject("musicResponsiveListItemRenderer")
                if (renderer != null) {
                    parseYouTubeItem(renderer)?.let(output::add)
                    return
                }
                val keys = value.keys()
                while (keys.hasNext()) collectYouTubeItems(value.opt(keys.next()), output)
            }
            is JSONArray -> for (index in 0 until value.length()) collectYouTubeItems(value.opt(index), output)
        }
    }

    private fun parseYouTubeItem(item: JSONObject): PluginResult? {
        val columns = item.optJSONArray("flexColumns") ?: return null
        if (columns.length() == 0) return null
        val title = columnText(columns.optJSONObject(0)).ifBlank { return null }
        val artist = if (columns.length() > 1) columnText(columns.optJSONObject(1)) else ""
        val videoId = findVideoId(item).orEmpty()
        if (videoId.isBlank()) return null
        return PluginResult(title, artist, videoId)
    }

    private fun columnText(column: JSONObject?): String {
        val renderer = column?.optJSONObject("musicResponsiveListItemFlexColumnRenderer") ?: return ""
        val text = renderer.optJSONObject("text") ?: return ""
        text.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = text.optJSONArray("runs") ?: return ""
        return (0 until runs.length()).mapNotNull { runs.optJSONObject(it)?.optString("text") }
            .filter { it.isNotBlank() }
            .joinToString("")
    }

    private fun findVideoId(value: Any?): String? = when (value) {
        is JSONObject -> {
            value.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
                ?: value.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
                ?: run {
                    val keys = value.keys()
                    var found: String? = null
                    while (keys.hasNext() && found == null) found = findVideoId(value.opt(keys.next()))
                    found
                }
        }
        is JSONArray -> {
            var found: String? = null
            for (index in 0 until value.length()) {
                if (found == null) found = findVideoId(value.opt(index))
            }
            found
        }
        else -> null
    }
}

/**
 * The upstream Spotify plugin is a Spotube ZIPLINE package and needs Spotify's login/session
 * flow. This small native adapter uses Spotify's public oEmbed endpoint for shared URLs only.
 * It never asks for or stores a Spotify password, cookie, or private token.
 */
private object SpotifyMetadata : MusicPlugin {
    override val id = "spotify"
    override val name = "Spotify"
    override val description = "Look up public Spotify track, album or playlist links."
    override val category = "Metadata"
    override val repositoryUrl = "https://github.com/sonic-liberation/spotube-plugin-spotify"
    override val setupHint = "Paste a public Spotify share link in Search. This adapter does not sign in."

    override suspend fun search(query: String): List<PluginResult> {
        val input = query.trim()
        val parsed = Uri.parse(input)
        val scheme = parsed.scheme ?: return emptyList()
        if ((scheme != "https" && scheme != "http") || parsed.host != "open.spotify.com") return emptyList()
        val type = parsed.pathSegments.firstOrNull() ?: return emptyList()
        if (type !in setOf("track", "album", "playlist")) return emptyList()
        val id = parsed.pathSegments.getOrNull(1)?.takeIf { it.matches(Regex("[A-Za-z0-9]{10,}")) }
            ?: return emptyList()
        val canonicalUrl = "https://open.spotify.com/$type/$id"
        val json = JSONObject(httpGet("https://open.spotify.com/oembed?url=${Uri.encode(canonicalUrl)}"))
        val title = json.optString("title").ifBlank { "$type $id" }
        val author = json.optString("author_name")
        return listOf(PluginResult(title, author, canonicalUrl))
    }

    override suspend fun tracks(result: PluginResult): List<Song> = emptyList()

    override fun openResult(context: Context, result: PluginResult): Boolean {
        if (!result.key.startsWith("https://open.spotify.com/")) return false
        openExternal(context, result.key)
        return true
    }
}

/**
 * The Lossless Sources card in Spotube installs a .smplug bundle which depends on Spotube's
 * ZIPLINE host APIs and permission sandbox. It cannot be loaded by AMusic's native interface.
 * Keep it visible, but do not pretend that toggling it installs or runs that package.
 */
private object LosslessSourcesInfo : MusicPlugin {
    override val id = "lossless-sources"
    override val name = "Lossless Sources"
    override val description = "Spotube's Monochrome / hifi-api source router (FLAC)."
    override val category = "Audio source"
    override val repositoryUrl = "https://github.com/kipavy/spotube-plugin-lossless-sources"
    override val setupHint = "Requires Spotube's .smplug ZIPLINE runtime; not yet compatible with AMusic."
    override val canInstall = false
    override suspend fun search(query: String) = emptyList<PluginResult>()
    override suspend fun tracks(result: PluginResult) = emptyList<Song>()
}

object Plugins {
    val all: List<MusicPlugin> = listOf(
        SpotifyMetadata,
        LosslessSourcesInfo,
        YouTubeMusicMetadata,
        DeezerPreview,
        InternetArchive,
        RadioBrowser,
    )

    fun installed(ctx: Context): Set<String> =
        ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)
            .getStringSet("plugins", emptySet()).orEmpty().toSet()

    fun save(ctx: Context, ids: Set<String>) {
        ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)
            .edit().putStringSet("plugins", ids).apply()
    }
}

@Composable
fun PluginManagerScreen() {
    val context = LocalContext.current
    var installed by remember { mutableStateOf(Plugins.installed(context)) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Plugin Manager", fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        items(Plugins.all) { plugin ->
            val enabled = plugin.id in installed
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(plugin.name, fontWeight = FontWeight.SemiBold)
                            Text(plugin.category, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        if (plugin.canInstall) {
                            Button(onClick = {
                                installed = if (enabled) installed - plugin.id else installed + plugin.id
                                Plugins.save(context, installed)
                            }) {
                                Text(if (enabled) "Remove" else "Install")
                            }
                        } else {
                            Text("Runtime required", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(plugin.description, fontSize = 13.sp)
                    if (plugin.setupHint.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(plugin.setupHint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (plugin.repositoryUrl.isNotBlank()) {
                        TextButton(
                            onClick = { openExternal(context, plugin.repositoryUrl) },
                            contentPadding = PaddingValues(0.dp),
                        ) { Text("View source") }
                    }
                }
            }
        }
    }
}

@Composable
fun OnlineSearchScreen(vm: AppVm) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = remember { Plugins.all.filter { it.canInstall && it.id in Plugins.installed(context) } }
    var query by remember { mutableStateOf("") }
    var status by remember {
        mutableStateOf(if (active.isEmpty()) "Install a plugin from the Profile tab" else "")
    }
    var results by remember { mutableStateOf<List<Pair<MusicPlugin, PluginResult>>>(emptyList()) }

    fun search() {
        if (query.isBlank() || active.isEmpty()) return
        scope.launch {
            status = "Searching…"
            var failed = false
            results = active.flatMap { plugin ->
                runCatching { plugin.search(query).map { plugin to it } }
                    .getOrElse { failed = true; emptyList() }
            }
            status = when {
                failed && results.isEmpty() -> "Sources could not be reached"
                failed -> "Some sources could not be reached"
                results.isEmpty() && query.startsWith("http") &&
                    !query.contains("open.spotify.com") -> "No results"
                results.isEmpty() -> "No results. Spotify accepts a share link; YouTube Music and Deezer accept text searches."
                else -> ""
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search online or paste a Spotify link") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        if (status.isNotEmpty()) Text(status, Modifier.padding(vertical = 12.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(results) { (plugin, result) ->
                Column(
                    Modifier.fillMaxWidth().clickable {
                        if (plugin.openResult(context, result)) {
                            status = "Opened ${plugin.name}"
                        } else {
                            scope.launch {
                                status = "Loading…"
                                val list = runCatching { plugin.tracks(result) }.getOrDefault(emptyList())
                                status = if (list.isEmpty()) {
                                    "No in-app stream is available for this result"
                                } else {
                                    ""
                                }
                                if (list.isNotEmpty()) vm.playOnline(list)
                            }
                        }
                    }.padding(vertical = 10.dp),
                ) {
                    Text(result.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("${plugin.name} • ${result.subtitle}", fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}
