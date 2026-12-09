package com.akirou.amusic

import android.graphics.Bitmap
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------- Theme: Charcoal Black + A67DF3 only (light = near-white lavender tint + A67DF3) ----------

val Accent = Color(0xFFA67DF3)
val Charcoal = Color(0xFF151518)

private val AmusicColors = lightColorScheme(
    primary = Accent,
    onPrimary = Charcoal,
    primaryContainer = Color(0xFFF0E8FD),
    onPrimaryContainer = Color(0xFF4A2F86),
    secondary = Accent,
    onSecondary = Charcoal,
    secondaryContainer = Color(0xFFF0E8FD),
    onSecondaryContainer = Color(0xFF4A2F86),
    background = Color(0xFFFBF8FF),
    onBackground = Charcoal,
    surface = Color(0xFFFEFCFF),
    onSurface = Charcoal,
    surfaceVariant = Color(0xFFF5EFFE),
    onSurfaceVariant = Color(0xFF6E6683),
    outline = Color(0xFFDCCDF7),
    outlineVariant = Color(0xFFE9DEFB),
)

private val AmusicDarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Charcoal,
    primaryContainer = Color(0xFF2E2540),
    onPrimaryContainer = Color(0xFFE4D6FC),
    secondary = Accent,
    onSecondary = Charcoal,
    secondaryContainer = Color(0xFF2E2540),
    onSecondaryContainer = Color(0xFFE4D6FC),
    background = Charcoal,
    onBackground = Color(0xFFF1ECFA),
    surface = Color(0xFF1E1E22),
    onSurface = Color(0xFFF1ECFA),
    surfaceVariant = Color(0xFF28282D),
    onSurfaceVariant = Color(0xFFA9A2B8),
    outline = Color(0xFF3A3A41),
    outlineVariant = Color(0xFF2C2C32),
)

val PlayerGradient = listOf(Color(0xFF3A2A5E), Color(0xFF5A3FA0), Color(0xFF1E1A2A))
val PlayerAccent = Color(0xFF6B3FD1)

@Composable
fun AmusicTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val scheme = if (dark) AmusicDarkColors else AmusicColors
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}

// ---------- Helpers ----------

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private val artCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

internal fun loadUrlBitmap(url: String): Bitmap? = runCatching {
    java.net.URL(url).openStream().use { android.graphics.BitmapFactory.decodeStream(it) }
}.getOrNull()

/** Album art from the audio file itself (works offline); falls back to a coloured gradient. */
@Composable
fun Artwork(song: Song?, modifier: Modifier = Modifier, corner: Dp = 16.dp, px: Int = 256) {
    val ctx = LocalContext.current
    val key = "${song?.id}:$px"
    val bmp by produceState<Bitmap?>(artCache.get(key), key) {
        val cached = artCache.get(key)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = null
        if (song == null) return@produceState
        value = withContext(Dispatchers.IO) {
            if (song.art.isNotEmpty()) loadUrlBitmap(song.art)
            else runCatching { ctx.contentResolver.loadThumbnail(song.uri, Size(px, px), null) }.getOrNull()
        }?.also { artCache.put(key, it) }
    }
    val shape = RoundedCornerShape(corner)
    val b = bmp
    if (b != null) {
        val img = remember(b) { b.asImageBitmap() }
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape),
        )
    } else {
        val h = (song?.id ?: 0L).mod(360L).toFloat()
        Box(
            modifier = modifier
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        listOf(Color.hsv(h, 0.35f, 0.95f), Color.hsv((h + 40f) % 360f, 0.5f, 0.8f))
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.fillMaxSize(0.4f),
            )
        }
    }
}

@Composable
fun SongRow(song: Song, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song, Modifier.size(52.dp), 12.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                song.artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(fmt(song.durationMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MiniPlayer(vm: AppVm) {
    val s = vm.current ?: return
    val ctx = LocalContext.current
    LaunchedEffect(s.id) { coverHue(ctx, s) } // warm the player background colour
    val shape = RoundedCornerShape(20.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(shape)
            .clickable { vm.showPlayer = true },
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(s, Modifier.size(44.dp), 12.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    s.artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.toggle() }) {
                Icon(if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null)
            }
            IconButton(onClick = { vm.next() }) {
                Icon(Icons.Rounded.SkipNext, contentDescription = null)
            }
        }
    }
}
