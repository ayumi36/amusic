package com.akirou.amusic

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.random.Random

private const val GRID = 90
private const val SWEEP = 0.55f // share of the animation the dissolve front needs to cross the logo

/** One logo cell: grid position, colour, how long it flies and where to. */
private class Particle(val x: Int, val y: Int, val color: Color, val life: Float, val dx: Float, val dy: Float)

private fun particlesOf(image: ImageBitmap): List<Particle> {
    val small = Bitmap.createScaledBitmap(image.asAndroidBitmap(), GRID, GRID, true)
    val random = Random(7)
    val out = ArrayList<Particle>()
    for (y in 0 until GRID) for (x in 0 until GRID) {
        val argb = small.getPixel(x, y)
        if (argb ushr 24 < 40) continue
        out += Particle(
            x, y, Color(argb),
            life = 0.25f + 0.20f * random.nextFloat(),
            dx = 30f + 120f * random.nextFloat(),
            dy = 30f - 130f * random.nextFloat(),
        )
    }
    return out
}

/** Opening animation: the logo holds, dissolves into drifting particles, then the app shows (~1.9s). */
@Composable
fun SplashScreen(onDone: () -> Unit) {
    val logo = ImageBitmap.imageResource(R.drawable.amusic_icon)
    val particles = remember(logo) { particlesOf(logo) }
    val dissolve = remember { Animatable(0f) }
    val exit = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        delay(450)
        dissolve.animateTo(1f, tween(1200, easing = LinearEasing))
        exit.animateTo(0f, tween(250))
        onDone()
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exit.value }
            .background(Color.Black)
            // swallow touches so nothing underneath reacts while the splash is up
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val side = 200.dp.toPx()
            val left = (size.width - side) / 2f
            val top = (size.height - side) / 2f
            val cell = side / GRID
            val p = dissolve.value

            // the part the front has not reached yet stays sharp
            clipRect(left = left + side * (p / SWEEP).coerceAtMost(1f), top = top, right = left + side, bottom = top + side) {
                drawImage(
                    logo,
                    dstOffset = IntOffset(left.toInt(), top.toInt()),
                    dstSize = IntSize(side.toInt(), side.toInt()),
                )
            }

            particles.forEach {
                val start = SWEEP * it.x / GRID
                if (p <= start) return@forEach
                val t = ((p - start) / it.life).coerceAtMost(1f)
                if (t >= 1f) return@forEach
                val s = cell * 1.15f * (1f - 0.7f * t)
                drawRect(
                    color = it.color,
                    topLeft = Offset(
                        left + it.x * cell + it.dx.dp.toPx() * t * t,
                        top + it.y * cell + it.dy.dp.toPx() * t * t,
                    ),
                    size = Size(s, s),
                    alpha = 1f - t,
                )
            }
        }
    }
}
