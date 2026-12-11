package com.akirou.amusic

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

// ---------- Soft glass fallback: translucent fill, a faint top sheen and a thin light rim ----------

@Composable
fun isDarkUi(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Plain translucent glass (used where real backdrop glass is not available). */
fun Modifier.glass(shape: Shape, tint: Color = Color.Transparent): Modifier = composed {
    val dark = isDarkUi()
    val base = if (dark) Color(0xFF1B1B1F).copy(alpha = 0.97f) else Color.White.copy(alpha = 0.97f)
    val sheen = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.02f)))
    } else {
        Brush.verticalGradient(listOf(Accent.copy(alpha = 0.10f), Accent.copy(alpha = 0f)))
    }
    val rim = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f)))
    } else {
        Brush.verticalGradient(listOf(Color(0x2E5B4B8A), Color(0x145B4B8A)))
    }
    this
        .clip(shape)
        .background(base)
        .background(sheen)
        .background(tint)
        .border(0.75.dp, rim, shape)
}

/**
 * Plain bar surface, no blur and no refraction: charcoal in dark mode, light gray in light mode, with a faint rim.
 * Used by the bottom nav and the mini player.
 */
fun Modifier.barSurface(shape: Shape): Modifier = composed {
    val dark = isDarkUi()
    val fill = if (dark) Color(0xFF262626) else Color(0xFFF0F0F0)
    val rim = if (dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.07f)
    this
        .clip(shape)
        .background(fill.copy(alpha = 0.97f))
        .border(0.75.dp, rim, shape)
}

/** Glass that sits on top of a photo / cover (always dark and see-through, in both themes). */
fun Modifier.glassOnMedia(shape: Shape): Modifier =
    this
        .clip(shape)
        .background(Color(0xFF0A0A12).copy(alpha = 0.74f))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.03f))))
        .border(
            0.75.dp,
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.07f))),
            shape,
        )

private class HeroPalette(val base: List<Color>, val a: Color, val b: Color, val c: Color)

/** One colour mood per weekday, Sunday first. */
private val HeroPalettes = listOf(
    HeroPalette(listOf(Color(0xFF1A1033), Color(0xFF0B0B1A)), Color(0xFFB06CFF), Color(0xFF3A6BFF), Color(0xFFFF6FB5)),
    HeroPalette(listOf(Color(0xFF081B33), Color(0xFF050A14)), Color(0xFF2EC4FF), Color(0xFF2A5BFF), Color(0xFF7B5CFF)),
    HeroPalette(listOf(Color(0xFF2B0F24), Color(0xFF0D0710)), Color(0xFFFF7A59), Color(0xFFC13A8B), Color(0xFFFFB04A)),
    HeroPalette(listOf(Color(0xFF07261F), Color(0xFF050E0C)), Color(0xFF2EE6A6), Color(0xFF1F8FFF), Color(0xFF8AFF6F)),
    HeroPalette(listOf(Color(0xFF150B33), Color(0xFF080614)), Color(0xFF8A5CFF), Color(0xFF2EC4FF), Color(0xFFFF5CAA)),
    HeroPalette(listOf(Color(0xFF2E0F1F), Color(0xFF0F070B)), Color(0xFFFF5C8A), Color(0xFFFFA45C), Color(0xFF9B5CFF)),
    HeroPalette(listOf(Color(0xFF0A1E2E), Color(0xFF05080F)), Color(0xFF38E1D0), Color(0xFF4C6FFF), Color(0xFFB06CFF)),
)

/** Today's gradient banner, drawn in code (a different mood each weekday): glows in three corners and a soft light sweep. */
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
                    center = Offset(w * 0.92f, h * 0.10f),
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
 * Uses the picture of the day (hero_1..hero_7 in res/drawable-nodpi); without one it falls back to the blurred song cover.
 */
@Composable
fun BoxScope.CoverBackdrop(cover: Song?) {
    val bg = MaterialTheme.colorScheme.background
    val heroRes = rememberHeroRes()
    if (heroRes != 0) {
        // your 16:9 banner: full width, pinned to the top; the card below overlaps its lower edge
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).align(Alignment.TopCenter)) {
            Image(
                painter = painterResource(heroRes),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                alignment = Alignment.Center,
                contentScale = ContentScale.Crop,
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f)))
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to bg.copy(alpha = 0.55f),
                        0.14f to bg.copy(alpha = 0f),
                        0.5f to bg.copy(alpha = 0f),
                        1f to bg,
                    ),
                ),
            )
        }
    } else {
        HeroGradient()
    }
    if (heroRes == 0) Box(
        Modifier.matchParentSize().background(
            Brush.verticalGradient(
                0f to bg.copy(alpha = 0.3f),
                0.08f to bg.copy(alpha = 0f),
                0.58f to bg.copy(alpha = 0f),
                1f to bg,
            ),
        ),
    )
}
