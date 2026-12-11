package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The one bottom sheet look used everywhere: flat surface, big top corners, a tiny handle, no tonal tint.
 * Content goes in as plain rows, there is no divider or card inside.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MinimalSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = 0.40f),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(colors.onSurface.copy(alpha = 0.18f)),
            )
        },
    ) {
        content()
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
}

/** One line in a sheet: a small icon and a label. */
internal class SheetOp(
    val icon: ImageVector,
    val label: String,
    val tint: Color? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun SheetRow(op: SheetOp) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .rippleClickable(onClick = op.onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(op.icon, null, tint = op.tint ?: colors.onSurface.copy(alpha = 0.75f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(20.dp))
        Text(op.label, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A song's menu. Top: cover, title and artist with the heart at the right end. Under it three quick cards
 * ([quick]: the actions used most), then the remaining [ops] as plain rows.
 * Leave [fav] null to hide the heart.
 */
@Composable
internal fun SongSheet(
    onDismiss: () -> Unit,
    title: String,
    subtitle: String,
    ops: List<SheetOp>,
    quick: List<SheetOp> = emptyList(),
    fav: Boolean? = null,
    onFav: () -> Unit = {},
    art: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MinimalSheet(onDismiss) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = if (fav != null) 12.dp else 24.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            art()
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (fav != null) {
                IconButton(onClick = onFav) {
                    Icon(
                        if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (fav) "Remove from Favourites" else "Add to Favourites",
                        tint = if (fav) colors.primary else colors.onSurface.copy(alpha = 0.75f),
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
        if (quick.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                quick.take(3).forEach { QuickCard(it, Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        ops.forEach { SheetRow(it) }
    }
}

/** One of the three quick cards under the song: a big icon over a short label. */
@Composable
private fun QuickCard(op: SheetOp, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .glass(RoundedCornerShape(22.dp))
            .rippleClickable(onClick = op.onClick)
            .padding(horizontal = 6.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(op.icon, null, tint = op.tint ?: colors.onSurface.copy(alpha = 0.9f), modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            op.label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Opens the system share sheet with plain text. */
internal fun shareText(ctx: android.content.Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
    ctx.startActivity(android.content.Intent.createChooser(send, "Share song"))
}

internal fun toast(ctx: android.content.Context, text: String) {
    android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).show()
}
