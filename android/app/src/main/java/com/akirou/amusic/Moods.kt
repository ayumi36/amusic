package com.akirou.amusic

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Mood(
    val id: String,
    val icon: ImageVector,
    val title: String,
    val blurb: String,
    val query: String,
    val top: Color,
    val bottom: Color,
)

val MoodList = listOf(
    Mood("relax", Icons.Rounded.Spa, "Relax", "Calm and unwind", "relaxing chill songs", Color(0xFF2F7A63), Color(0xFF123A2E)),
    Mood("study", Icons.Rounded.MenuBook, "Study", "Focus and flow", "study focus lofi", Color(0xFF3F62B5), Color(0xFF16284F)),
    Mood("workout", Icons.Rounded.FitnessCenter, "Workout", "Pump it up", "workout gym songs", Color(0xFFC24E31), Color(0xFF501C11)),
    Mood("travel", Icons.Rounded.Flight, "Travel", "Road trip mix", "road trip songs", Color(0xFF2F86B5), Color(0xFF113649)),
    Mood("sad", Icons.Rounded.Cloud, "Sad", "Feel it out", "sad songs", Color(0xFF5B6896), Color(0xFF1E2439)),
    Mood("romance", Icons.Rounded.Favorite, "Romance", "For the heart", "romantic songs", Color(0xFFB04A78), Color(0xFF481830)),
)

/** Songs of a mood page: saved on the phone for 24 h so the page opens instantly and stays the same. */
object MoodRepo {
    private const val TTL_MS = 24L * 60 * 60 * 1000
    private val mem = HashMap<String, List<PluginResult>>()

    suspend fun songs(ctx: Context, m: Mood): List<PluginResult> {
        mem[m.id]?.let { return it }
        val key = "mood_${m.id}"
        val cached = ResultCache.read(ctx, key)
        if (cached != null && cached.second.isNotEmpty() && System.currentTimeMillis() - cached.first < TTL_MS) {
            mem[m.id] = cached.second
            return cached.second
        }
        val fresh = runCatching { NewPipeResolver.searchSongs(m.query) }.getOrNull()
        if (!fresh.isNullOrEmpty()) {
            val list = fresh.distinctBy { it.key }.take(30)
            mem[m.id] = list
            ResultCache.write(ctx, key, list)
            return list
        }
        return cached?.second.orEmpty() // offline: an older saved list is better than nothing
    }
}

/** "For Your Mood": two cards per row. */
@Composable
fun MoodGrid(onOpen: (Mood) -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MoodList.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { m -> MoodCard(m, Modifier.weight(1f)) { onOpen(m) } }
            }
        }
    }
}

@Composable
private fun MoodCard(m: Mood, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(96.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(m.top, m.bottom)))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Icon(m.icon, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.TopEnd).size(30.dp))
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(m.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(m.blurb, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
        }
    }
}

/** A mood's music page: header, Play all / Shuffle and the songs. */
@Composable
fun MoodScreen(vm: AppVm, moodId: String, onBack: () -> Unit, goArtist: (String) -> Unit) {
    val mood = MoodList.firstOrNull { it.id == moodId } ?: MoodList.first()
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var songs by remember { mutableStateOf<List<PluginResult>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<PluginResult?>(null) }

    LaunchedEffect(mood.id) {
        loading = true
        songs = MoodRepo.songs(ctx, mood)
        loading = false
    }

    fun playFrom(list: List<PluginResult>, i: Int) {
        status = ""
        vm.playOnlineQueue(list, i) { status = it }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .background(Brush.verticalGradient(listOf(mood.top, colors.background))),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.padding(8.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                }
                Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 18.dp)) {
                    Icon(mood.icon, null, tint = Color.White, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(mood.title, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text(mood.blurb, fontSize = 13.sp, color = colors.onSurfaceVariant)
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(onClick = { playFrom(songs, 0) }, enabled = songs.isNotEmpty()) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play all")
                }
                OutlinedButton(onClick = { playFrom(songs.shuffled(), 0) }, enabled = songs.isNotEmpty()) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Shuffle")
                }
            }
        }
        if (loading && songs.isEmpty()) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) }
        } else if (songs.isEmpty()) {
            item {
                Text(
                    "Could not load songs. Check your connection and try again.",
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (status.isNotEmpty()) {
            item { Text(status, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), fontSize = 12.sp, color = colors.onSurfaceVariant) }
        }
        itemsIndexed(songs) { i, r ->
            OnlineTrackRow(vm, r, onPlay = { playFrom(songs, i) }, onMore = { sheet = r })
        }
    }

    sheet?.let { r ->
        OnlineTrackSheet(
            vm,
            r,
            onDismiss = { sheet = null },
            onPlay = { playFrom(songs, songs.indexOf(r).coerceAtLeast(0)) },
            goArtist = goArtist,
        )
    }
}
