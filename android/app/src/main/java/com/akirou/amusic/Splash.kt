package com.akirou.amusic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val SplashBg = Color(0xFF151518)
private val SplashViolet = Color(0xFFA67DF3)
private val SplashBlue = Color(0xFF7A4BD6)

/**
 * Opening animation: the logo blooms open (grows with a small turn), takes one slow breath,
 * then the screen fades into the app (~2.5s).
 */
@Composable
fun SplashScreen(onDone: () -> Unit) {
    val open = remember { Animatable(0f) }
    val breath = remember { Animatable(0f) }
    val exit = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch { open.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
        }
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
                val r = size.width * (0.40f + 0.17f * open.value + 0.14f * breath.value)
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            SplashViolet.copy(alpha = 0.22f * open.value + 0.22f * breath.value),
                            SplashBlue.copy(alpha = 0.10f * open.value + 0.10f * breath.value),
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
        Image(
            painterResource(R.drawable.amusic_icon),
            null,
            Modifier.size(220.dp).graphicsLayer {
                val s = 0.4f + 0.6f * open.value + 0.08f * breath.value
                scaleX = s
                scaleY = s
                rotationZ = -60f * (1f - open.value)
                alpha = open.value
            },
        )
    }
}
