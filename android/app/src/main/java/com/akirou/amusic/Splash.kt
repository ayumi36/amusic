package com.akirou.amusic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SplashBg = Color(0xFF070A14)
private val SplashViolet = Color(0xFF9B6BFF)
private val SplashBlue = Color(0xFF2D8CFF)

/** One petal, measured on the 1254x1254 logo artwork. */
private class Petal(
    val cx: Float, val cy: Float, val rx: Float, val ry: Float, val rot: Float,
    val outer: Color, val inner: Color,
)

private const val ART = 1254f
private val Heart = Offset(620f, 642f)

// Clockwise from the top, each one overlapping the one before it.
private val Petals = listOf(
    Petal(606f, 380f, 183f, 225f, 20f, Color(0xFF6CCBFA), Color(0xFF3B4FE0)),
    Petal(780f, 450f, 245f, 148f, -26f, Color(0xFF45C8FB), Color(0xFF0757E8)),
    Petal(868f, 678f, 245f, 180f, 22f, Color(0xFF66C9FC), Color(0xFF0560F0)),
    Petal(810f, 868f, 158f, 238f, 2f, Color(0xFF86D2FC), Color(0xFF0A45D8)),
    Petal(530f, 915f, 238f, 170f, -38f, Color(0xFFC187F8), Color(0xFF1B14B0)),
    Petal(345f, 758f, 220f, 143f, 14f, Color(0xFFC96CF9), Color(0xFF3A1AB8)),
    Petal(388f, 503f, 183f, 228f, -36f, Color(0xFFE0A8FA), Color(0xFF4A3AF0)),
)

/**
 * Opening animation: the petals unfurl one by one from the centre, settle into the real logo,
 * take one slow breath, then the screen fades into the app (~3.2s).
 */
@Composable
fun SplashScreen(onDone: () -> Unit) {
    val bloom = remember { Petals.map { Animatable(0f) } }
    val reveal = remember { Animatable(0f) }
    val breath = remember { Animatable(0f) }
    val exit = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        val unfurl = CubicBezierEasing(0.3f, 1.25f, 0.5f, 1f)
        coroutineScope {
            bloom.forEachIndexed { i, petal ->
                launch {
                    delay(i * 80L)
                    petal.animateTo(1f, tween(850, easing = unfurl))
                }
            }
        }
        reveal.animateTo(1f, tween(300))
        breath.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
        breath.animateTo(0f, tween(650, easing = FastOutSlowInEasing))
        exit.animateTo(0f, tween(300))
        onDone()
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exit.value }
            .background(SplashBg)
            // swallow touches so nothing underneath reacts while the splash is up
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .drawBehind {
                val open = reveal.value
                val r = size.width * (0.45f + 0.12f * open + 0.14f * breath.value)
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            SplashViolet.copy(alpha = 0.22f + 0.22f * breath.value),
                            SplashBlue.copy(alpha = 0.10f + 0.10f * breath.value),
                            Color.Transparent,
                        ),
                        center,
                        r,
                    ),
                    radius = r,
                    center = center,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(220.dp)
                .graphicsLayer {
                    val s = 1f + 0.08f * breath.value
                    scaleX = s
                    scaleY = s
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (reveal.value >= 1f) return@Canvas
                val k = size.width / ART
                Petals.forEachIndexed { i, p ->
                    val t = bloom[i].value
                    val grow = 0.15f + 0.85f * t
                    val middle = Offset(p.cx, p.cy)
                    withTransform({
                        scale(k, k, Offset.Zero)
                        rotate(-110f * (1f - t), Heart)
                        scale(grow, grow, Heart)
                        rotate(p.rot, middle)
                    }) {
                        drawOval(
                            Brush.linearGradient(
                                listOf(p.outer, p.inner),
                                start = middle + (middle - Heart) * 0.8f,
                                end = Heart,
                            ),
                            topLeft = Offset(p.cx - p.rx, p.cy - p.ry),
                            size = Size(p.rx * 2, p.ry * 2),
                            alpha = t.coerceIn(0f, 1f),
                        )
                    }
                }
            }
            // The real artwork (with the note) fades in over the drawn petals.
            Image(
                painterResource(R.drawable.amusic_icon),
                null,
                Modifier.fillMaxSize().graphicsLayer { alpha = reveal.value },
            )
        }
    }
}
