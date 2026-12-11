package com.akirou.amusic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Which picture an empty state shows in its centre. */
enum class EmptyArt(val icon: ImageVector) {
    Music(Icons.Rounded.MusicNote),
    Heart(Icons.Rounded.Favorite),
    Artist(Icons.Rounded.Person),
    Playlist(Icons.Rounded.QueueMusic),
    Search(Icons.Rounded.Search),
    History(Icons.Rounded.History),
    Sparkle(Icons.Rounded.AutoAwesome),
}

/**
 * Empty screen / empty row: a small drawn illustration, a title, one line of help and an optional button.
 * The full-size version ([compact] = false) fills the space it is given and sits in the middle of it, clear of the bottom nav.
 */
@Composable
fun EmptyState(
    art: EmptyArt,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    inline: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .then(if (compact || inline) Modifier.fillMaxWidth() else Modifier.fillMaxSize().padding(bottom = LocalNavInset.current))
            .padding(horizontal = 32.dp, vertical = if (compact) 8.dp else if (inline) 28.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        EmptyArtwork(art, if (compact) 96.dp else 148.dp)
        Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
        Text(title, fontSize = if (compact) 15.sp else 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(colors.onSurface.copy(alpha = 0.12f))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) { Text(actionLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** Neutral (charcoal / gray) art: soft rings, a few sparkles, the icon in a disc and two tilted mini covers. */
@Composable
private fun EmptyArtwork(art: EmptyArt, boxSize: Dp) {
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface
    Box(Modifier.size(boxSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = this.size.minDimension / 2f
            drawCircle(ink.copy(alpha = 0.04f), r, c)
            drawCircle(ink.copy(alpha = 0.05f), r * 0.78f, c)
            drawCircle(ink.copy(alpha = 0.07f), r * 0.58f, c)
            drawCircle(ink.copy(alpha = 0.22f), r * 0.045f, Offset(c.x - r * 0.80f, c.y - r * 0.25f))
            drawCircle(ink.copy(alpha = 0.16f), r * 0.070f, Offset(c.x + r * 0.82f, c.y + r * 0.10f))
            drawCircle(ink.copy(alpha = 0.18f), r * 0.035f, Offset(c.x + r * 0.35f, c.y - r * 0.88f))
            drawCircle(ink.copy(alpha = 0.14f), r * 0.050f, Offset(c.x - r * 0.45f, c.y + r * 0.85f))
        }
        Box(
            Modifier.size(boxSize * 0.42f).clip(CircleShape).background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(art.icon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(boxSize * 0.22f)) }
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = boxSize * 0.06f, end = boxSize * 0.04f)
                .rotate(14f).size(boxSize * 0.24f).clip(RoundedCornerShape(boxSize * 0.05f)).background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.MusicNote, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(boxSize * 0.13f)) }
        Box(
            Modifier.align(Alignment.BottomStart).padding(bottom = boxSize * 0.08f, start = boxSize * 0.04f)
                .rotate(-12f).size(boxSize * 0.22f).clip(RoundedCornerShape(boxSize * 0.05f)).background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Headphones, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(boxSize * 0.12f)) }
    }
}
