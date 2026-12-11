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
    val base = if (dark) Color(0xFF181820).copy(alpha = 0.84f) else Color.White.copy(alpha = 0.82f)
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
        .background(Color(0xFF0A0A12).copy(alpha = 0.46f))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.03f))))
        .border(
            0.75.dp,
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.07f))),
            shape,
        )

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
        Crossfade(
            targetState = cover,
            animationSpec = tween(600),
            modifier = Modifier.matchParentSize().clipToBounds(),
            label = "cover",
        ) { s ->
            if (s != null) {
                Artwork(
                    s,
                    Modifier.fillMaxSize().graphicsLayer { scaleX = 1.2f; scaleY = 1.2f }.blur(16.dp),
                    0.dp,
                    512,
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(listOf(Color(0xFF3A2D5C), Color(0xFF15131F))),
                    ),
                )
            }
        }
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f)))
    }
    if (heroRes == 0) Box(
        Modifier.matchParentSize().background(
            Brush.verticalGradient(
                0f to bg.copy(alpha = 0.9f),
                0.08f to bg.copy(alpha = 0f),
                0.58f to bg.copy(alpha = 0f),
                1f to bg,
            ),
        ),
    )
}
