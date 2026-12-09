package com.akirou.amusic

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray

/** Listening history (kept on device) and the feed built from it. */
object Feed {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun history(ctx: Context): List<String> {
        val a = JSONArray(prefs(ctx).getString("history", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }

    fun record(ctx: Context, song: Song) {
        val entry = "${song.title} ${song.artist}"
        val old = history(ctx)
        if (old.firstOrNull() == entry) return
        val next = (listOf(entry) + (old - entry)).take(30)
        prefs(ctx).edit().putString("history", JSONArray(next).toString()).apply()
    }

    var seeds: List<String> = emptyList()
    var items by mutableStateOf<List<PluginResult>>(emptyList())

    suspend fun refresh(ctx: Context) {
        val next = history(ctx).take(3)
        if (next == seeds && items.isNotEmpty()) return
        val heard = history(ctx)
        val found = next.flatMap { seed ->
            runCatching {
                NewPipeResolver.related(NewPipeResolver.searchSongs(seed).first().key).take(8)
            }.getOrDefault(emptyList())
        }
        seeds = next
        items = found.distinctBy { it.key }
            .filter { r -> heard.none { it.startsWith(r.title, ignoreCase = true) } }
            .shuffled().take(12)
    }
}

@Composable
fun FeedSection(vm: AppVm) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(vm.current?.id) {
        loading = true
        Feed.refresh(ctx)
        loading = false
    }
    Column(Modifier.padding(bottom = 16.dp)) {
        Text("Based on your listening", Modifier.padding(horizontal = 20.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (loading && Feed.items.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
        else if (Feed.items.isEmpty()) Text("Play a few songs to build your feed", Modifier.padding(horizontal = 20.dp))
        if (status.isNotEmpty()) Text(status, Modifier.padding(horizontal = 20.dp))
        Feed.items.forEach { r ->
            ListItem(
                headlineContent = { Text(r.title, maxLines = 1) },
                supportingContent = { Text(r.subtitle, maxLines = 1) },
                leadingContent = {
                    Artwork(onlineSong(r.key, r.title, r.subtitle, "", art = r.art), Modifier.size(52.dp), 12.dp, 160)
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                modifier = Modifier.clickable {
                    scope.launch {
                        status = "Loading ${r.title}..."
                        status = runCatching {
                            vm.playOnline(listOf(NewPipeResolver.resolveAudio(r.key, r.subtitle)!!))
                            ""
                        }.getOrElse { "Could not play: ${it.message}" }
                    }
                },
            )
        }
    }
}
