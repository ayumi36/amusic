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

// ---------- Soft surfaces: flat translucent fills, no rims or sheens ----------

@Composable
fun isDarkUi(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Soft translucent glass (used where real backdrop glass is not available). */
fun Modifier.glass(shape: Shape, tint: Color = Color.Transparent): Modifier = composed {
    val base = if (isDarkUi()) Color(0xFFB9C4FF).copy(alpha = 0.09f) else Color.White.copy(alpha = 0.80f)
    this
        .clip(shape)
        .background(base)
        .background(tint)
}

/** Solid (not see-through) flat surface used by the bottom nav and the mini player: soft indigo, no border. */
fun Modifier.barSurface(shape: Shape): Modifier = composed {
    this
        .clip(shape)
        .background(if (isDarkUi()) Color(0xFF1A1928) else Color.White)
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
