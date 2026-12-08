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

object Plugins {
    val all: List<MusicPlugin> = listOf(
        SpotifyMetadata,
        YouTubeMusicMetadata,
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


