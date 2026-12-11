package com.akirou.amusic

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** One place for every animation timing, so the whole app moves the same way. Only alpha / scale / translation are animated. */
internal object Motion {
    const val Quick = 160
    const val Medium = 260
    const val Slow = 360

    /** Fast start, long soft landing. */
    val EaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
}

/** Dialog card: fades in and grows from 92% with a soft spring. */
internal fun Modifier.popIn(): Modifier = composed {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 420f)) }
    graphicsLayer {
        val v = p.value
        alpha = v.coerceIn(0f, 1f)
        val s = 0.92f + 0.08f * v
        scaleX = s
        scaleY = s
    }
}

/** Fades in and rises a little, [index] x [stepMs] after the first item (cards, chips). */
internal fun Modifier.staggerIn(index: Int, stepMs: Int = 45, rise: Dp = 14.dp): Modifier = composed {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(30L + index * stepMs.toLong())
        p.animateTo(1f, tween(Motion.Medium, easing = Motion.EaseOut))
    }
    graphicsLayer {
        alpha = p.value
        translationY = (1f - p.value) * rise.toPx()
    }
}

/** A page appearing: tabs fade and settle in, detail pages also slide in from the right a little. */
internal fun Modifier.pageEnter(isTab: Boolean): Modifier = composed {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(if (isTab) 220 else Motion.Medium, easing = Motion.EaseOut)) }
    graphicsLayer {
        alpha = p.value
        if (isTab) {
            val s = 0.985f + 0.015f * p.value
            scaleX = s
            scaleY = s
        } else {
            translationX = (1f - p.value) * 28.dp.toPx()
        }
    }
}

internal fun miniPlayerEnter(): EnterTransition =
    slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 2 } + fadeIn(tween(Motion.Medium))

internal fun miniPlayerExit(): ExitTransition =
    slideOutVertically(tween(Motion.Quick)) { it / 2 } + fadeOut(tween(Motion.Quick))

/** The like heart: colour fades between outline and filled, and it pops with a small bounce when toggled. */
@Composable
internal fun AnimatedHeart(fav: Boolean, offTint: Color, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(if (fav) colors.primary else offTint, tween(Motion.Medium), label = "heartTint")
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(fav) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        scale.snapTo(0.7f)
        scale.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
    }
    Icon(
        if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (fav) "Remove from Favourites" else "Add to Favourites",
        tint = tint,
        modifier = modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
    )
}
