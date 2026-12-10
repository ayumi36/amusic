package com.akirou.amusic

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Grey placeholder with a light sweep moving across it. Clip the modifier first to give it rounded corners. */
@Composable
fun Modifier.shimmer(): Modifier {
    val t = rememberInfiniteTransition(label = "shimmer")
    val p by t.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "shimmerX",
    )
    // plain neutral grey (not the purple theme container), light sweep on top
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val base = if (dark) Color(0xFF2B2C30) else Color(0xFFE3E4E8)
    val sweep = if (dark) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.6f)
    return this.drawBehind {
        drawRect(base)
        val w = size.width
        drawRect(
            Brush.horizontalGradient(
                listOf(Color.Transparent, sweep, Color.Transparent),
                startX = (p - 0.3f) * w,
                endX = (p + 0.3f) * w,
            )
        )
    }
}

@Composable
fun SkeletonBox(modifier: Modifier, corner: Dp = 12.dp) {
    Box(modifier.clip(RoundedCornerShape(corner)).shimmer())
}

/** Placeholder for song rows (cover, two text lines, heart, menu). */
@Composable
fun TrackRowsSkeleton(rows: Int = 4, rowHeight: Dp = 76.dp) {
    Column(Modifier.fillMaxWidth()) {
        repeat(rows) {
            Row(
                Modifier.fillMaxWidth().height(rowHeight).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBox(Modifier.size(52.dp), 12.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBox(Modifier.fillMaxWidth(0.6f).height(14.dp), 7.dp)
                    Spacer(Modifier.height(8.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.35f).height(11.dp), 6.dp)
                }
                Spacer(Modifier.width(16.dp))
                SkeletonBox(Modifier.size(24.dp), 12.dp)
                Spacer(Modifier.width(20.dp))
                SkeletonBox(Modifier.size(24.dp), 12.dp)
            }
        }
    }
}

/** Placeholder for a row of square cards (artists). */
@Composable
fun CardRowSkeleton(card: Dp = 160.dp, count: Int = 3) {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(count) {
            Column(Modifier.width(card)) {
                SkeletonBox(Modifier.size(card), 24.dp)
                Spacer(Modifier.height(8.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.7f).height(14.dp), 7.dp)
                Spacer(Modifier.height(6.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.4f).height(11.dp), 6.dp)
            }
        }
    }
}
