package com.akirou.amusic

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

// ---------- Soft glass: very light translucent fill, a faint top sheen and a hairline rim ----------

@Composable
fun isDarkUi(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Soft translucent glass (used where real backdrop glass is not available). */
fun Modifier.glass(shape: Shape, tint: Color = Color.Transparent): Modifier = composed {
    val dark = isDarkUi()
    val base = if (dark) Color(0xFFB9C4FF).copy(alpha = 0.07f) else Color.White.copy(alpha = 0.80f)
    val sheen = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.01f)))
    } else {
        Brush.verticalGradient(listOf(Accent.copy(alpha = 0.08f), Accent.copy(alpha = 0f)))
    }
    val rim = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f)))
    } else {
        Brush.verticalGradient(listOf(Color(0x265B4B8A), Color(0x105B4B8A)))
    }
    this
        .clip(shape)
        .background(base)
        .background(sheen)
        .background(tint)
        .border(0.5.dp, rim, shape)
}

/**
 * Solid (not see-through) bar surface used by the bottom nav and the mini player.
 * Same base colour as the quick chips on Home (Liked / For You / Artists / Device): the page colour with the
 * soft glass tint, sheen and rim painted on top, but fully opaque so nothing shows through.
 */
fun Modifier.barSurface(shape: Shape): Modifier = composed {
    val dark = isDarkUi()
    val page = MaterialTheme.colorScheme.background
    val base = if (dark) Color(0xFFB9C4FF).copy(alpha = 0.07f) else Color.White.copy(alpha = 0.80f)
    val sheen = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.01f)))
    } else {
        Brush.verticalGradient(listOf(Accent.copy(alpha = 0.08f), Accent.copy(alpha = 0f)))
    }
    val rim = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f)))
    } else {
        Brush.verticalGradient(listOf(Color(0x265B4B8A), Color(0x105B4B8A)))
    }
    this
        .clip(shape)
        .background(page)
        .background(base)
        .background(sheen)
        .border(0.5.dp, rim, shape)
}

/** Soft glass that sits on top of a photo / gradient / cover: light frosted tint, never a dark slab. */
fun Modifier.glassOnMedia(shape: Shape): Modifier =
    this
        .clip(shape)
        .background(Color(0xFF0B1030).copy(alpha = 0.26f))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))))
        .border(
            0.5.dp,
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.08f))),
            shape,
        )

private class HeroPalette(val base: List<Color>, val a: Color, val b: Color, val c: Color)

/** One colour mood per weekday, Sunday first. */
private val HeroPalettes = listOf(
    HeroPalette(listOf(Color(0xFF1A1033), Color(0xFF0B0B1A)), Color(0xFFB06CFF), Color(0xFF3A6BFF), Color(0xFFFF6FB5)),
    HeroPalette(listOf(Color(0xFF0C1A3D), Color(0xFF050A14)), Color(0xFF9B6BFF), Color(0xFF2E8BFF), Color(0xFF7B5CFF)),
    HeroPalette(listOf(Color(0xFF2B0F24), Color(0xFF0D0710)), Color(0xFFFF7A59), Color(0xFFC13A8B), Color(0xFFFFB04A)),
    HeroPalette(listOf(Color(0xFF07261F), Color(0xFF050E0C)), Color(0xFF2EE6A6), Color(0xFF1F8FFF), Color(0xFF8AFF6F)),
    HeroPalette(listOf(Color(0xFF150B33), Color(0xFF080614)), Color(0xFF8A5CFF), Color(0xFF2EC4FF), Color(0xFFFF5CAA)),
    HeroPalette(listOf(Color(0xFF2E0F1F), Color(0xFF0F070B)), Color(0xFFFF5C8A), Color(0xFFFFA45C), Color(0xFF9B5CFF)),
    HeroPalette(listOf(Color(0xFF0A1E2E), Color(0xFF05080F)), Color(0xFF38E1D0), Color(0xFF4C6FFF), Color(0xFFB06CFF)),
)

/** Today's gradient banner, drawn in code (a different mood each weekday): corner glows, a soft light wave and a sweep. */
@Composable
private fun BoxScope.HeroGradient() {
    val day = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
    val p = HeroPalettes[day]
    Box(
        Modifier.matchParentSize().drawBehind {
            val w = size.width
            val h = size.height
            drawRect(Brush.verticalGradient(p.base))
            drawRect(
                Brush.radialGradient(
                    colors = listOf(p.a.copy(alpha = 0.85f), Color.Transparent),
                    center = Offset(w * 0.92f, h * 0.06f),
                    radius = w * 0.95f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(p.b.copy(alpha = 0.70f), Color.Transparent),
                    center = Offset(w * 0.05f, h * 0.38f),
                    radius = w * 0.85f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(p.c.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(w * 0.75f, h * 0.62f),
                    radius = w * 0.75f,
                ),
            )
            // soft light wave: a glow under the curve plus a thin highlight along it
            val fill = Path().apply {
                moveTo(0f, h * 0.62f)
                cubicTo(w * 0.30f, h * 0.40f, w * 0.62f, h * 0.82f, w, h * 0.36f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                fill,
                Brush.verticalGradient(
                    colors = listOf(p.b.copy(alpha = 0.30f), Color.Transparent),
                    startY = h * 0.38f,
                    endY = h,
                ),
            )
            val curve = Path().apply {
                moveTo(0f, h * 0.62f)
                cubicTo(w * 0.30f, h * 0.40f, w * 0.62f, h * 0.82f, w, h * 0.36f)
            }
            drawPath(curve, Color.White.copy(alpha = 0.14f), style = Stroke(width = 1.5.dp.toPx()))
            drawRect(
                Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent),
                    start = Offset(0f, h * 0.75f),
                    end = Offset(w, h * 0.10f),
                ),
            )
        },
    )
}

/**
 * Header picture that fills the parent Box and fades into the page background at the bottom.
 * Uses the picture of the day (hero_1..hero_7 in res/drawable-nodpi); without one it draws the code gradient.
 * [underStatusBar]: the picture / gradient also runs behind the (transparent) status bar, with no dark fade on top.
 */
@Composable
fun BoxScope.CoverBackdrop(cover: Song?, underStatusBar: Boolean = false) {
    val bg = MaterialTheme.colorScheme.background
    val heroRes = rememberHeroRes()
    val topInset = if (underStatusBar) {
        with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    } else {
        0.dp
    }
    val topFade = if (underStatusBar) 0f else 0.55f
    if (heroRes != 0) {
        // gradient.webp (about 6:5) fills the whole header box: status bar, logo row, greeting and the card
        run {
            Box(Modifier.matchParentSize()) {
                Image(
                    painter = painterResource(heroRes),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    alignment = Alignment.Center,
                    contentScale = ContentScale.Crop,
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to bg.copy(alpha = topFade),
                            0.14f to bg.copy(alpha = 0f),
                            0.5f to bg.copy(alpha = 0f),
                            1f to bg,
                        ),
                    ),
                )
            }
        }
    } else {
        HeroGradient()
    }
    if (heroRes == 0) Box(
        Modifier.matchParentSize().background(
            Brush.verticalGradient(
                0f to bg.copy(alpha = if (underStatusBar) 0f else 0.3f),
                0.08f to bg.copy(alpha = 0f),
                0.58f to bg.copy(alpha = 0f),
                1f to bg,
            ),
        ),
    )
}

/** Home only: once the list scrolls, a soft page-colour fade sits behind the status bar so icons stay readable. */
@Composable
fun HomeStatusScrim(listState: LazyListState, modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.background
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 160 }
    }
    val a by animateFloatAsState(if (scrolled) 1f else 0f, tween(200), label = "statusScrim")
    val h = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    Box(
        modifier
            .fillMaxWidth()
            .height(h + 10.dp)
            .graphicsLayer { alpha = a }
            .background(Brush.verticalGradient(listOf(bg.copy(alpha = 0.94f), bg.copy(alpha = 0f)))),
    )
}
