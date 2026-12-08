package com.akirou.amusic

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import org.json.JSONArray

private val hueCache = java.util.concurrent.ConcurrentHashMap<Long, FloatArray>()

/** Dominant hue/saturation of the cover (cached, so the player background never has to re-colour). */
suspend fun coverHue(ctx: Context, song: Song): FloatArray {
    hueCache[song.id]?.let { return it }
    val result = withContext(Dispatchers.IO) {
            runCatching {
                val src = if (song.art.isNotEmpty()) loadUrlBitmap(song.art)!!
                else ctx.contentResolver.loadThumbnail(song.uri, android.util.Size(96, 96), null)
                val small = Bitmap.createScaledBitmap(src.copy(Bitmap.Config.ARGB_8888, false), 24, 24, true)
                // Group pixels into 12 hue buckets and take the strongest one.
                val weight = FloatArray(12)
                val hues = FloatArray(12)
                val sats = FloatArray(12)
                val hsv = FloatArray(3)
                for (x in 0 until 24) for (y in 0 until 24) {
                    android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
                    val w = hsv[1] * hsv[2]
                    val i = (hsv[0] / 30f).toInt().coerceIn(0, 11)
                    weight[i] += w
                    hues[i] += hsv[0] * w
                    sats[i] += hsv[1] * w
                }
                val best = weight.indices.maxBy { weight[it] }
                if (weight[best] < 1f) floatArrayOf(0f, 0f)
                else floatArrayOf(hues[best] / weight[best], (sats[best] / weight[best]).coerceAtMost(0.75f))
            }.getOrElse { floatArrayOf(song.id.mod(360L).toFloat(), 0.5f) }
    }
    hueCache[song.id] = result
    return result
}

/** Background gradient made from the cover's most colourful pixels. */
@Composable
fun coverBrush(song: Song): Brush {
    val ctx = LocalContext.current
    // Start from the cached colour (no animation) or neutral grey, never a placeholder blue.
    val hue by produceState(hueCache[song.id] ?: floatArrayOf(0f, 0f), song.id) {
        value = coverHue(ctx, song)
    }
    val top by animateColorAsState(Color.hsv(hue[0].coerceIn(0f, 360f), hue[1], 0.48f), tween(600), label = "top")
    val bottom by animateColorAsState(Color.hsv(hue[0].coerceIn(0f, 360f), hue[1], 0.14f), tween(600), label = "bottom")
    return Brush.verticalGradient(listOf(top, bottom))
}

@Composable
fun LyricsPanel(song: Song) {
    val text by produceState("Loading lyrics...", song.id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val q = song.title.substringBefore(" (") + " " + song.artist.removeSuffix(" - Topic")
                val url = java.net.URL("https://lrclib.net/api/search?q=" + android.net.Uri.encode(q))
                val list = JSONArray(url.openStream().bufferedReader().use { it.readText() })
                (0 until list.length()).map { list.getJSONObject(it) }
                    .firstOrNull { !it.isNull("plainLyrics") }?.getString("plainLyrics") ?: "No lyrics found"
            }.getOrElse { "Could not load lyrics" }
        }
    }
    Text(text, Modifier.fillMaxSize().verticalScroll(rememberScrollState()), color = Color.White,
        fontSize = 16.sp, lineHeight = 26.sp, textAlign = TextAlign.Center)
}

fun downloadSong(ctx: Context, song: Song) {
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    if (song.uri.scheme?.startsWith("http") != true) return toast("Already on this phone")
    runCatching {
        val ext = if (song.uri.getQueryParameter("mime") == "audio/webm") "webm" else "m4a"
        val name = "${song.title} - ${song.artist}".replace(Regex("[\\\\/:*?\"<>|]"), "_").take(100)
        val request = DownloadManager.Request(song.uri)
            .setTitle(song.title)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "Amusic/$name.$ext")
        ctx.getSystemService(DownloadManager::class.java).enqueue(request)
        toast("Downloading to Music/Amusic")
    }.onFailure { toast("Download failed: ${it.message}") }
}

private var sleepJob: Job? = null

@Composable
fun PlayerMenu(vm: AppVm, song: Song, open: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    DropdownMenu(open, onClose) {
        DropdownMenuItem({ Text("Share") }, {
            onClose()
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "${song.title} - ${song.artist}")
            ctx.startActivity(Intent.createChooser(send, "Share song"))
        })
        listOf(15, 30, 60).forEach { minutes ->
            DropdownMenuItem({ Text("Sleep in $minutes min") }, {
                onClose()
                sleepJob?.cancel()
                sleepJob = vm.viewModelScope.launch {
                    delay(minutes * 60_000L)
                    if (vm.isPlaying) vm.toggle()
                }
            })
        }
        DropdownMenuItem({ Text("Cancel sleep timer") }, { onClose(); sleepJob?.cancel() })
    }
}

@Composable
fun PlayerAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val tint = Color.White.copy(alpha = if (active) 1f else 0.7f)
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint)
        Text(label, color = tint, fontSize = 11.sp)
    }
}

@Composable
fun PlayerActions(vm: AppVm, song: Song, panel: String, onPanel: (String) -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    fun flip(p: String) = onPanel(if (panel == p) "" else p)
    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        PlayerAction(Icons.Rounded.Description, "Lyrics", panel == "lyrics") { flip("lyrics") }
        PlayerAction(Icons.Rounded.QueueMusic, "Queue", panel == "queue") { flip("queue") }
        PlayerAction(Icons.Rounded.Download, "Download") { downloadSong(ctx, song) }
        Box {
            PlayerAction(Icons.Rounded.MoreHoriz, "More") { menu = true }
            PlayerMenu(vm, song, menu) { menu = false }
        }
    }
}

@Composable
fun PlayerOverflow(vm: AppVm, song: Song) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Options", tint = Color.White) }
        PlayerMenu(vm, song, menu) { menu = false }
    }
}
