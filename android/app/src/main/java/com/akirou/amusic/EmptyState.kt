package com.akirou.amusic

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Favorite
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Which icon an empty state shows. */
enum class EmptyArt(val icon: ImageVector) {
    Music(Icons.Rounded.MusicNote),
    Heart(Icons.Rounded.Favorite),
    Artist(Icons.Rounded.Person),
    Playlist(Icons.Rounded.QueueMusic),
    Search(Icons.Rounded.Search),
    History(Icons.Rounded.History),
    Download(Icons.Rounded.Download),
    Bell(Icons.Rounded.Notifications),
    Sparkle(Icons.Rounded.AutoAwesome),
}

/**
 * Minimal empty screen / empty row: one quiet icon, a title, one line of help and an optional button.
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
            .padding(horizontal = 40.dp, vertical = if (compact) 8.dp else if (inline) 28.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(art.icon, null, Modifier.size(if (compact) 24.dp else 32.dp), tint = colors.onSurfaceVariant.copy(alpha = 0.7f))
        Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
        Text(title, fontSize = if (compact) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(colors.onSurface.copy(alpha = 0.12f))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) { Text(actionLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}
