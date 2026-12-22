package com.akirou.amusic

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/*
 * Spotify-style lyrics. Every size below was measured from a 1080 px wide reference screenshot
 * and is written in "reference pixels"; [kUnit] turns one reference pixel into dp for this screen,
 * so the layout has the same proportions on every phone.
 */

/** Google Sans (open source, OFL), variable font in res/font/google_sans.ttf. */
@OptIn(ExperimentalTextApi::class)
private val GoogleSans = FontFamily(
    Font(R.font.google_sans, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.google_sans, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.google_sans, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.google_sans, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

/** dp per reference pixel (reference screenshot is 1080 px wide). */
@Composable
private fun kUnit(): Dp = (LocalConfiguration.current.screenWidthDp / 1080f).dp

/** Font size for [px] reference pixels. */
@Composable
private fun refSp(k: Dp, px: Float): TextUnit {
    val d = LocalDensity.current
    return with(d) { (k * px).toSp() }
}

/** Dark, muted version of the cover colour (Spotify's lyrics card / lyrics page background). */
@Composable
private fun coverMuted(song: Song, v: Float): Color {
    val ctx = LocalContext.current
    val hue by produceState(floatArrayOf(0f, 0f), song.id) { value = coverHue(ctx, song) }
    val c by animateColorAsState(
        Color.hsv(hue[0].coerceIn(0f, 360f), (hue[1] * 0.5f).coerceIn(0f, 0.3f), v),
        tween(600),
        label = "lyricsBg",
    )
    return c
}

/**
 * One lyric line. Grow/shrink is a scale on the graphics layer (no text re-layout), the row's padding
 * opens up around the line being sung. Laid out at 1/1.2 width so the grown line still fits.
 */
@Composable
private fun LyricRow(text: String, synced: Boolean, state: Int, k: Dp, onClick: (() -> Unit)?) {
    // state: 0 = already sung, 1 = being sung, 2 = still to come
    val active = synced && state == 1
    val spec = tween<Float>(450, easing = FastOutSlowInEasing)
    val scale by animateFloatAsState(if (active) 1.2f else 1f, spec, label = "lyricScale")
    val alpha by animateFloatAsState(
        when {
            !synced -> 0.95f
            state == 1 -> 1f
            else -> 0.7f
        },
        spec,
        label = "lyricAlpha",
    )
    val pad by animateFloatAsState(if (active) 42f else 21f, spec, label = "lyricPad")
    val size = refSp(k, 33f)
    Box(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.dimClickable(onClick = onClick) else Modifier)
            .padding(vertical = k * pad),
    ) {
        Text(
            text.ifBlank { "\u266A" },
            Modifier
                .fillMaxWidth(if (synced) 0.83f else 1f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                    transformOrigin = TransformOrigin(0f, 0.5f)
                },
            color = Color.White,
            fontSize = size,
            lineHeight = size * 1.2f,
            letterSpacing = size * -0.03f,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * The list of lines. The sung line rests [activeTop] reference pixels below the top of the list
 * and glides there whenever the line changes.
 */
@Composable
fun LyricsView(
    lyrics: Lyrics,
    position: () -> Long,
    onSeek: (Long) -> Unit,
    k: Dp,
    activeTop: Float,
    modifier: Modifier = Modifier,
    userScroll: Boolean = false,
    tappable: Boolean = false,
) {
    val lines = lyrics.lines
    // Only changes when the sung line changes, so the list does not recompose on every position tick.
    val active by remember(lyrics) {
        derivedStateOf { if (lyrics.synced) lines.indexOfLast { it.timeMs <= position() + 250 } else -1 }
    }
    val state = rememberLazyListState()
    val density = LocalDensity.current
    val topPx = with(density) { (k * activeTop).roundToPx() }
    val shrinkPx = with(density) { (k * 42f).toPx() }
    LaunchedEffect(lyrics) {
        var prev = -1
        snapshotFlow { active }.collectLatest { a ->
            if (a < 0) return@collectLatest
            val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == a }
            if (info != null) {
                // the line that was sung before is shrinking while we scroll: aim a little further
                val fix = if (prev in 0 until a) shrinkPx else 0f
                state.animateScrollBy(info.offset - topPx - fix, tween(550, easing = FastOutSlowInEasing))
            } else {
                state.animateScrollToItem((a - 1).coerceAtLeast(0))
            }
            prev = a
        }
    }
    LazyColumn(
        state = state,
        userScrollEnabled = userScroll,
        contentPadding = PaddingValues(bottom = k * (if (userScroll) 700f else 320f)),
        modifier = modifier,
    ) {
        itemsIndexed(lines) { i, line ->
            LyricRow(
                line.text,
                lyrics.synced,
                when {
                    i == active -> 1
                    i < active -> 0
                    else -> 2
                },
                k,
                if (tappable && lyrics.synced) ({ onSeek(line.timeMs) }) else null,
            )
        }
    }
}

// ---------------------------------------------------------------- preview card

/** "Lyrics preview" card: flat muted cover colour, 2 sung lines, the line being sung, 2 coming, "Show lyrics". */
/** "Lyrics preview" card + full lyrics page, all in Google Sans. */
@Composable
fun LyricsCard(vm: AppVm, song: Song, modifier: Modifier = Modifier) {
    ProvideTextStyle(LocalTextStyle.current.copy(fontFamily = GoogleSans)) {
        LyricsCardBody(vm, song, modifier)
    }
}

@Composable
private fun LyricsCardBody(vm: AppVm, song: Song, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val k = kUnit()
    var full by remember { mutableStateOf(false) }
    // lyrics are loaded when the song starts, so most of the time they are already here (no wait at all)
    val state by produceState<Pair<Boolean, Lyrics?>>(Covers.cachedLyrics(song)?.let { true to it } ?: (false to null), song.id) {
        val hit = Covers.cachedLyrics(song)
        if (hit != null) {
            value = true to hit
            return@produceState
        }
        value = false to null
        value = true to withContext(Dispatchers.IO) { Covers.lyricsFull(ctx, song) }
    }
    val (loaded, lyrics) = state
    if (loaded && lyrics == null) return // no lyrics: no card
    val c1 = coverMuted(song, 0.30f)
    val c2 = coverMuted(song, 0.34f)
    Column(
        modifier
            .padding(horizontal = k * 41f)
            .fillMaxWidth()
            .clip(RoundedCornerShape(k * 44f))
            .background(Brush.linearGradient(listOf(c1, c2)))
            .clickable(enabled = lyrics != null) { full = true }
            .padding(start = k * 41f, end = k * 41f, top = k * 42f, bottom = k * 61f),
    ) {
        Text(
            "Lyrics preview",
            color = Color.White,
            fontSize = refSp(k, 38f),
            letterSpacing = refSp(k, 38f) * -0.02f,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(k * 54f))
        if (lyrics == null) {
            // grey placeholder lines with a sweep, instead of the "Loading lyrics..." text
            Column(verticalArrangement = Arrangement.spacedBy(k * 30f)) {
                listOf(0.92f, 0.7f, 0.85f, 0.55f, 0.78f).forEach { w ->
                    SkeletonBox(Modifier.fillMaxWidth(w).height(k * 34f), 10.dp)
                }
            }
        } else {
            LyricsView(
                lyrics,
                { vm.positionMs },
                { vm.seekTo(it) },
                k,
                activeTop = 194f,
                modifier = Modifier.fillMaxWidth().height(k * 500f),
            )
            Spacer(Modifier.height(k * 40f))
            Box(
                Modifier
                    .height(k * 82f)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .clickable { full = true }
                    .padding(horizontal = k * 41f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Show lyrics",
                    color = Color.White,
                    fontSize = refSp(k, 31f),
                    letterSpacing = refSp(k, 31f) * -0.02f,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    if (full && lyrics != null) LyricsDialog(vm, song, lyrics) { full = false }
}

// ---------------------------------------------------------------- full-screen lyrics

/** Thin seek bar: black fill, white dot (like the reference). */
@Composable
private fun LyricsSeek(progress: Float, k: Dp, onChange: (Float) -> Unit, onFinish: () -> Unit, modifier: Modifier = Modifier) {
    val onChangeNow by rememberUpdatedState(onChange)
    val onFinishNow by rememberUpdatedState(onFinish)
    Canvas(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                onChangeNow((down.position.x / size.width).coerceIn(0f, 1f))
                drag(down.id) { c ->
                    onChangeNow((c.position.x / size.width).coerceIn(0f, 1f))
                    c.consume()
                }
                onFinishNow()
            }
        },
    ) {
        val h = (k * 8f).toPx()
        val cy = size.height / 2f
        val r = CornerRadius(h / 2f, h / 2f)
        drawRoundRect(Color.Black.copy(alpha = 0.3f), Offset(0f, cy - h / 2f), Size(size.width, h), r)
        val x = size.width * progress.coerceIn(0f, 1f)
        drawRoundRect(Color.Black, Offset(0f, cy - h / 2f), Size(x, h), r)
        drawCircle(Color.White, (k * 12f).toPx(), Offset(x, cy))
    }
}

@Composable
fun LyricsDialog(vm: AppVm, song: Song, lyrics: Lyrics, onClose: () -> Unit) {
    val k = kUnit()
    val ctx = LocalContext.current
    val bg = coverMuted(song, 0.21f)
    var menu by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // draw under the system bars and paint them with the page colour (no see-through status bar)
        val view = LocalView.current
        val argb = bg.toArgb()
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                // the default dialog window background is an inset drawable: it leaves a gap on every side and lets the player show through
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(argb))
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                w.setDimAmount(0f)
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    w.attributes = w.attributes.apply {
                        layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
                w.statusBarColor = argb
                w.navigationBarColor = argb
            }
        }
        Column(Modifier.fillMaxSize().background(bg).statusBarsPadding().navigationBarsPadding()) {
            // header: chevron, title + artist, 3 dots
            Row(
                Modifier.fillMaxWidth().height(k * 140f).padding(horizontal = k * 30f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(k * 110f)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Close", Modifier.size(k * 76f), tint = Color.White)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        song.title,
                        color = Color.White,
                        fontSize = refSp(k, 31f),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        cleanArtist(song.artist),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = refSp(k, 30f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(k * 110f)) {
                        Icon(Icons.Rounded.MoreVert, "More", Modifier.size(k * 60f), tint = Color.White)
                    }
                    PlayerMenu(vm, song, menu) { menu = false }
                }
            }

            // the lyrics fade into the page colour above the seek bar instead of running into it
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LyricsView(
                    lyrics,
                    { vm.positionMs },
                    { vm.seekTo(it) },
                    k,
                    activeTop = 433f,
                    modifier = Modifier.fillMaxSize().padding(horizontal = k * 41f),
                    userScroll = true,
                    tappable = true,
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(k * 170f)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, bg))),
                )
            }
            Spacer(Modifier.height(k * 12f))
            // seek bar + times
            val dur = song.durationMs.coerceAtLeast(1L)
            var drag by remember { mutableStateOf<Float?>(null) }
            val progress = drag ?: (vm.positionMs.toFloat() / dur).coerceIn(0f, 1f)
            LyricsSeek(
                progress,
                k,
                onChange = { drag = it },
                onFinish = {
                    drag?.let { vm.seekTo((it * dur).toLong()) }
                    drag = null
                },
                modifier = Modifier.fillMaxWidth().height(k * 44f).padding(horizontal = k * 61f),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = k * 61f),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(fmt((progress * dur).toLong()), color = Color.White.copy(alpha = 0.7f), fontSize = refSp(k, 29f))
                Text(fmt(song.durationMs), color = Color.White.copy(alpha = 0.7f), fontSize = refSp(k, 29f))
            }
            Spacer(Modifier.height(k * 22f))

            // play / pause in the middle, share on the right
            Box(Modifier.fillMaxWidth().height(k * 163f)) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(k * 163f)
                        .clip(CircleShape)
                        .background(Color.Black)
                        .popClickable { vm.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        null,
                        Modifier.size(k * 76f),
                        tint = Color.White,
                    )
                }
                IconButton(
                    onClick = { shareSong(ctx, song) },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = k * 30f).size(k * 110f),
                ) {
                    Icon(Icons.Rounded.Share, "Share", Modifier.size(k * 58f), tint = Color.White)
                }
            }
            Spacer(Modifier.height(k * 24f))
        }
    }
}
