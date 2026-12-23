package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The one dropdown used everywhere: a soft rounded card with rounded ripple rows. */
@Composable
fun AppMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    color: Color = Color.Unspecified, // the player passes its cover colour
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = when {
            color != Color.Unspecified -> color
            isDarkUi() -> Color.Black
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)),
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
        content = content,
    )
}

@Composable
fun AppMenuItem(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    subtitle: String? = null,
    selected: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 8.dp).widthIn(min = 180.dp).fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) colors.onSurface.copy(alpha = 0.1f) else Color.Transparent)
            .rippleClickable(onClick = onClick)
            .heightIn(min = 46.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.onSurface, maxLines = 1)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1)
        }
        if (selected) {
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Rounded.Check, null, Modifier.size(19.dp), tint = colors.onSurface)
        }
    }
}
