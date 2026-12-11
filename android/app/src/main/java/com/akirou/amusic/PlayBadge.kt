package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The small play badge on top of a cover. Blackish tint with a white icon; with [adaptive] it turns white
 * (dark icon) in the light theme only. While [loading] the icon becomes a spinner.
 */
@Composable
fun CoverPlayBadge(
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    size: Dp = 30.dp,
    adaptive: Boolean = false,
) {
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val white = adaptive && light
    val bg = if (white) Color.White.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.55f)
    val fg = if (white) PlayerAccent else Color.White
    Box(
        modifier.size(size).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(size * 0.55f), color = fg, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Rounded.PlayArrow, null, tint = fg, modifier = Modifier.size(size * 0.62f))
        }
    }
}
