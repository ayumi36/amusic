package com.akirou.amusic

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class PluginResult(val title: String, val subtitle: String, val key: String)

/** An online audio source. Add a new object to [Plugins.all] to ship another one. */
interface AudioPlugin {
    val id: String
    val name: String
    val description: String
    suspend fun search(query: String): List<PluginResult>
    suspend fun tracks(result: PluginResult): List<Song>
}

private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 15000
    c.setRequestProperty("User-Agent", "AMusic/0.1")
    try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
}

private fun onlineSong(url: String, title: String, artist: String, album: String): Song {
    val id = -(url.hashCode().toLong() and 0xffffffffL) - 1
    return Song(id, title, artist, album, -1L, 0L, Uri.parse(url), 0L)
}

private fun JSONObject.text(key: String): String =
    when (val v = opt(key)) {
        null -> ""
        is JSONArray -> v.optString(0)
        else -> v.toString()
    }

private object InternetArchive : AudioPlugin {
    override val id = "archive"
    override val name = "Internet Archive"
    override val description = "Netlabel releases and live concert recordings from archive.org"

    override suspend fun search(query: String): List<PluginResult> {
        val clean = query.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val q = Uri.encode("($clean) AND collection:(netlabels OR etree)")
        val json = httpGet("https://archive.org/advancedsearch.php?q=$q&fl[]=identifier&fl[]=title&fl[]=creator&rows=20&output=json")
        val docs = JSONObject(json).getJSONObject("response").getJSONArray("docs")
        return (0 until docs.length()).map {
            val d = docs.getJSONObject(it)
            PluginResult(d.text("title"), d.text("creator"), d.text("identifier"))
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

private object RadioBrowser : AudioPlugin {
    override val id = "radio"
    override val name = "Radio Browser"
    override val description = "Live internet radio stations from radio-browser.info"

    override suspend fun search(query: String): List<PluginResult> {
        val a = JSONArray(httpGet("https://de1.api.radio-browser.info/json/stations/search?name=${Uri.encode(query)}&limit=20&hidebroken=true&is_https=true&order=clickcount&reverse=true"))
        return (0 until a.length()).map { a.getJSONObject(it) }
            .filter { it.optInt("hls") == 0 }
            .map { PluginResult(it.text("name").trim(), it.text("country"), it.text("url_resolved")) }
    }

    override suspend fun tracks(result: PluginResult) =
        listOf(onlineSong(result.key, result.title, result.subtitle, "Radio"))
}

object Plugins {
    val all: List<AudioPlugin> = listOf(InternetArchive, RadioBrowser)

    fun installed(ctx: Context): Set<String> =
        ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE).getStringSet("plugins", emptySet())!!.toSet()

    fun save(ctx: Context, ids: Set<String>) {
        ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE).edit().putStringSet("plugins", ids).apply()
    }
}

@Composable
fun PluginManagerScreen() {
    val ctx = LocalContext.current
    var installed by remember { mutableStateOf(Plugins.installed(ctx)) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Plugin Manager", fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        items(Plugins.all) { p ->
            val on = p.id in installed
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(p.name, fontWeight = FontWeight.SemiBold)
                    Text(p.description, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        installed = if (on) installed - p.id else installed + p.id
                        Plugins.save(ctx, installed)
                    }) { Text(if (on) "Remove" else "Install") }
                }
            }
        }
    }
}

@Composable
fun OnlineSearchScreen(vm: AppVm) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = remember { Plugins.all.filter { it.id in Plugins.installed(ctx) } }
    var query by remember { mutableStateOf("") }
    var status by remember {
        mutableStateOf(if (active.isEmpty()) "Install a plugin from the Profile tab" else "")
    }
    var results by remember { mutableStateOf<List<Pair<AudioPlugin, PluginResult>>>(emptyList()) }

    fun search() {
        if (query.isBlank() || active.isEmpty()) return
        scope.launch {
            status = "Searching…"
            var failed = false
            results = active.flatMap { p ->
                runCatching { p.search(query).map { p to it } }
                    .getOrElse { failed = true; emptyList() }
            }
            status = when {
                failed -> "Some sources could not be reached"
                results.isEmpty() -> "No results"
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
            placeholder = { Text("Search online") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        if (status.isNotEmpty()) Text(status, Modifier.padding(vertical = 12.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(results) { _, (plugin, r) ->
                Column(
                    Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            status = "Loading…"
                            val list = runCatching { plugin.tracks(r) }.getOrDefault(emptyList())
                            status = if (list.isEmpty()) "Nothing playable here" else ""
                            vm.playOnline(list)
                        }
                    }.padding(vertical = 10.dp),
                ) {
                    Text(r.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("${plugin.name} • ${r.subtitle}", fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}
