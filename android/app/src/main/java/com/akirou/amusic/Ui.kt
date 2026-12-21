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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import androidx.compose.animation.core.animateFloat
import kotlinx.coroutines.withContext

// ---------- Theme: AMOLED black + graphite, periwinkle (8B7CFF, from the logo) only as an accent ----------

val Accent = Color(0xFF8B7CFF)
val Charcoal = Color(0xFF121214)

private val AmusicColors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEAE6FF),
    onPrimaryContainer = Color(0xFF2A2A30),
    secondary = Accent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAE6FF),
    onSecondaryContainer = Color(0xFF2A2A30),
    background = Color(0xFFF5F2FF), // soft lavender tint instead of pure white
    onBackground = Color(0xFF16161A),
    surface = Color(0xFFFDFBFF),
    onSurface = Color(0xFF16161A),
    surfaceVariant = Color(0xFFEAE5F8),
    onSurfaceVariant = Color(0xFF6B6B75),
    outline = Color(0xFFD8D2EA),
    outlineVariant = Color(0xFFE4DFF2),
)

private val AmusicDarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1B1B1F),
    onPrimaryContainer = Color(0xFFE8E6EC),
    secondary = Accent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1B1B1F),
    onSecondaryContainer = Color(0xFFE8E6EC),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF2F2F4),
    surface = Color(0xFF121214),
    onSurface = Color(0xFFF2F2F4),
    surfaceVariant = Color(0xFF1C1C1F),
    onSurfaceVariant = Color(0xFF9A9AA3),
    outline = Color(0xFF2E2E33),
    outlineVariant = Color(0xFF232327),
)

val PlayerGradient = listOf(Color(0xFF2A2A31), Color(0xFF16161A), Color(0xFF000000))
val PlayerAccent = Color(0xFF16161A)

/**
 * Google Sans everywhere. Drop the font files into res/font as google_sans_light / _regular / _medium /
 * _semibold / _bold (.ttf or .otf); any subset works. Without them the system font is used and nothing breaks.
 */
private fun appFontFamily(ctx: android.content.Context): FontFamily? {
    val files = listOf(
        "google_sans_light" to FontWeight.Light,
        "google_sans_regular" to FontWeight.Normal,
        "google_sans_medium" to FontWeight.Medium,
        "google_sans_semibold" to FontWeight.SemiBold,
        "google_sans_bold" to FontWeight.Bold,
    )
    val fonts = files.mapNotNull { (name, weight) ->
        val id = ctx.resources.getIdentifier(name, "font", ctx.packageName)
        if (id != 0 && runCatching { ctx.resources.getFont(id) }.isSuccess) Font(id, weight) else null
    }
    return if (fonts.isEmpty()) variableGoogleSans() else FontFamily(fonts)
}

/** The bundled variable font (res/font/google_sans.ttf), one file for every weight. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variableGoogleSans(): FontFamily = FontFamily(
    listOf(300 to FontWeight.Light, 400 to FontWeight.Normal, 500 to FontWeight.Medium, 600 to FontWeight.SemiBold, 700 to FontWeight.Bold)
        .map { (w, fw) ->
            Font(R.font.google_sans, fw, variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w)))
        }
)

/** Named type scale. Use `style = AmType.x` instead of loose fontSize / fontWeight values. */
object AmType {
    val greetingLight = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Light, letterSpacing = (-0.5).sp)
    val greetingName = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    val section = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val tile = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val artistName = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val cardTitle = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val cardSub = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp)
    val listTitle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    val listSub = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    val button = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val moodTitle = TextStyle(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
    val moodCaption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp)
    val nav = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp)
}

private fun amTypography(f: FontFamily?): Typography {
    val base = Typography()
    val fam = f ?: FontFamily.Default
    fun TextStyle.u() = copy(fontFamily = fam)
    return base.copy(
        displayLarge = base.displayLarge.u(), displayMedium = base.displayMedium.u(), displaySmall = base.displaySmall.u(),
        headlineLarge = AmType.greetingName.u(), headlineMedium = AmType.section.u(), headlineSmall = AmType.moodTitle.u(),
        titleLarge = AmType.section.u(), titleMedium = AmType.artistName.u(), titleSmall = AmType.cardTitle.u(),
        bodyLarge = AmType.listTitle.u(), bodyMedium = AmType.listSub.u(), bodySmall = AmType.cardSub.u(),
        labelLarge = AmType.button.u(), labelMedium = AmType.cardSub.u(), labelSmall = AmType.nav.u(),
    )
}

private fun Typography.withFont(f: FontFamily): Typography {
    fun TextStyle.u() = copy(fontFamily = f)
    return copy(
        displayLarge = displayLarge.u(), displayMedium = displayMedium.u(), displaySmall = displaySmall.u(),
        headlineLarge = headlineLarge.u(), headlineMedium = headlineMedium.u(), headlineSmall = headlineSmall.u(),
        titleLarge = titleLarge.u(), titleMedium = titleMedium.u(), titleSmall = titleSmall.u(),
        bodyLarge = bodyLarge.u(), bodyMedium = bodyMedium.u(), bodySmall = bodySmall.u(),
        labelLarge = labelLarge.u(), labelMedium = labelMedium.u(), labelSmall = labelSmall.u(),
    )
}

@Composable
fun AmusicTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val scheme = if (dark) AmusicDarkColors else AmusicColors
    val ctx = LocalContext.current
    val typography = remember {
        val family = appFontFamily(ctx)
        amTypography(family)
    }
    MaterialTheme(colorScheme = scheme, typography = typography) {
        CompositionLocalProvider(
            LocalContentColor provides scheme.onBackground,
            LocalIndication provides PressScale, // no ripple: scale-bounce by default (see Feedback.kt)
            content = content,
        )
    }
}

// ---------- Helpers ----------

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}


/** Album art from the audio file itself (works offline); falls back to a coloured gradient. */
@Composable
fun Artwork(song: Song?, modifier: Modifier = Modifier, corner: Dp = 16.dp, px: Int = 256) {
    val ctx = LocalContext.current
    val key = "${song?.id}:${song?.art}:$px"
    // true once loading finished (or there is nothing to load): until then a shimmer is shown, not the note icon
    val settledState = remember(key) {
        androidx.compose.runtime.mutableStateOf(song == null || Covers.cached(song, px) != null)
    }
    val bmp by produceState<Bitmap?>(song?.let { Covers.cached(it, px) }, key) {
        if (song == null) {
            value = null
            return@produceState
        }
        val cached = Covers.cached(song, px)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = null
        value = Covers.load(ctx, song, px)
        // An online cover can fail while the network is busy (a song just started): try again a few times
        var attempt = 0
        while (value == null && song.art.isNotEmpty() && attempt < 4) {
            attempt++
            kotlinx.coroutines.delay(1500L * attempt)
            value = Covers.load(ctx, song, px)
        }
        settledState.value = true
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
    } else if (!settledState.value) {
        Box(modifier.clip(shape).shimmer())
    } else {
        val h = (song?.id ?: 0L).mod(360L).toFloat()
        Box(
            modifier = modifier
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF34343B), Color(0xFF1B1B1F))
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxSize(0.4f),
            )
        }
    }
}

/** Little equalizer beside the playing song: the bars bounce while playing and rest when paused. */
@Composable
fun EqBars(playing: Boolean, modifier: Modifier = Modifier) {
    val levels = if (playing) {
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq")
        listOf(420, 310, 520, 370).map { ms ->
            t.animateFloat(
                0.2f, 1f,
                androidx.compose.animation.core.infiniteRepeatable(
                    androidx.compose.animation.core.tween(ms),
                    androidx.compose.animation.core.RepeatMode.Reverse,
                ),
                label = "eqBar",
            )
        }
    } else null
    androidx.compose.foundation.Canvas(modifier.size(16.dp, 14.dp)) {
        val w = size.width / 7f // 4 bars with 3 gaps of the same width
        for (i in 0 until 4) {
            val h = size.height * (levels?.get(i)?.value ?: 0.25f)
            drawRoundRect(
                Accent,
                topLeft = androidx.compose.ui.geometry.Offset(i * 2 * w, size.height - h),
                size = androidx.compose.ui.geometry.Size(w, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2),
            )
        }
    }
}

/**
 * Song row. Pass [vm] to get the heart and 3-dots; [online] is set for YouTube Music results.
 * With a [number] the row is the quiet ranked style: number, cover, title, length and only the 3-dots.
 */
@Composable
fun SongRow(song: Song, active: Boolean, vm: AppVm? = null, online: PluginResult? = null, number: Int? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .rippleClickable(onClick = onClick)
            .padding(start = 16.dp, end = if (vm != null) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text("$number", Modifier.width(28.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Artwork(song, Modifier.size(52.dp), 12.dp, 160)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (active) EqBars(vm?.isPlaying == true, Modifier.padding(end = 8.dp))
                Text(
                    song.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                if (number != null) fmt(song.durationMs) else song.artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (number == null) Text(fmt(song.durationMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (vm != null) {
            if (online != null) OnlineSongActions(vm, online, onPlay = onClick, heart = number == null)
            else LocalSongActions(vm, song, onPlay = onClick, heart = number == null)
        }
    }
}

@Composable
fun MiniPlayer(vm: AppVm) {
    val s = vm.current
    val loading = vm.isLoading
    if (s == null && !loading) return
    val ctx = LocalContext.current
    // the bar takes the colour of the song's cover
    val dark = isDarkUi()
    val hue by androidx.compose.runtime.produceState(floatArrayOf(0f, 0f), s?.id) { if (s != null) value = coverHue(ctx, s) }
    val tone by androidx.compose.animation.animateColorAsState(
        if (dark) Color.hsv(hue[0].coerceIn(0f, 360f), hue[1].coerceIn(0f, 0.65f), 0.28f)
        else Color.hsv(hue[0].coerceIn(0f, 360f), (hue[1] * 0.22f).coerceIn(0f, 1f), 0.98f),
        androidx.compose.animation.core.tween(600),
        label = "miniTone",
    )
    // a second, deeper shade with a shifted hue, so the bar is a gradient and not one flat colour
    val toneEnd by androidx.compose.animation.animateColorAsState(
        if (dark) Color.hsv((hue[0] + 40f) % 360f, hue[1].coerceIn(0f, 0.7f), 0.15f)
        else Color.hsv((hue[0] + 40f) % 360f, (hue[1] * 0.35f).coerceIn(0f, 1f), 0.92f),
        androidx.compose.animation.core.tween(600),
        label = "miniToneEnd",
    )
    val bar = if (dark) Color.White else MaterialTheme.colorScheme.onSurface
    // Outer R = Inner R + padding: 24dp pill, 8dp padding, so the cover is 16dp and the corners are concentric
    val outerR = 24.dp
    val pad = 8.dp
    val shape = RoundedCornerShape(outerR)
    val dur = (s?.durationMs ?: 0L).coerceAtLeast(1L)
    val progress = (vm.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 5.dp)
            .fillMaxWidth()
            .barSurface(shape)
            .background(Brush.horizontalGradient(listOf(tone, toneEnd)))
            .plainClickable(enabled = s != null) { vm.showPlayer = true },
    ) {
        Row(
            Modifier.padding(pad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(s, Modifier.size(48.dp), outerR - pad, 160)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s?.title ?: "Loading…",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (loading && s != null) "Loading…" else s?.artist.orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(5.dp))
                // thin progress line under the text
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(bar),
                    )
                }
            }
            // no press feedback on the mini player: plain taps, no ripple
            Box(
                Modifier.size(44.dp).plainClickable { if (!loading) vm.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.5.dp)
                } else {
                    Icon(if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null)
                }
            }
            Box(
                Modifier.size(44.dp).plainClickable { vm.next() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = null)
            }
        }
    }
}
