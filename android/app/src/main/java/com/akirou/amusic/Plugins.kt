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
    val art: String = "",
    val durationSec: Long = 0,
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

internal fun onlineSong(
    url: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long = -1L,
    art: String = "",
    vid: String = "",
): Song {
    // Stable per song: stream urls change every time they are resolved, the video id does not
    // (and this matches PluginResult.toDisplaySong), so covers, lyrics and "now playing" marks line up.
    val id = -(vid.ifEmpty { url }.hashCode().toLong() and 0xffffffffL) - 1
    return Song(id, title, artist, album, 0L, durationMs, Uri.parse(url), 0L, art, vid)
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
 * Uses NewPipeExtractor to search YouTube Music and resolve a selected result to an
 * audio-only stream. AMusic hands the resolved URL to its existing Media3 player.
 */
private object YouTubeMusicAudio : MusicPlugin {
    override val id = "youtube-music"
    override val name = "YouTube Music"
    override val description = "Search YouTube Music and play available audio in AMusic."
    override val category = "Audio"
    override val repositoryUrl = "https://github.com/TeamNewPipe/NewPipeExtractor"
    override val setupHint = "Stream availability and formats depend on the source. NewPipeExtractor is GPL-3.0-or-later."

    override suspend fun search(query: String): List<PluginResult> =
        NewPipeResolver.searchSongs(query)

    override suspend fun tracks(result: PluginResult): List<Song> =
        listOfNotNull(NewPipeResolver.resolveAudio(result.key, result.subtitle))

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
        // share links can carry a locale prefix: open.spotify.com/intl-de/track/<id>
        val segments = parsed.pathSegments.dropWhile { it.startsWith("intl-") }
        val type = segments.firstOrNull() ?: return emptyList()
        if (type !in setOf("track", "album", "playlist")) return emptyList()
        val id = segments.getOrNull(1)?.takeIf { it.matches(Regex("[A-Za-z0-9]{10,}")) }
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
        YouTubeMusicAudio,
    )

    /** Every installable plugin is on by default until the user changes the saved list. */
    fun installed(ctx: Context): Set<String> {
        val prefs = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)
        return if (prefs.contains("plugins")) prefs.getStringSet("plugins", emptySet()).orEmpty().toSet()
        else all.filter { it.canInstall }.map { it.id }.toSet()
    }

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


