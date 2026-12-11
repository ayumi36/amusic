package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Compact floating glass bar: a pill with Home / Search / Library and a round + button.
 * The gap under it is exactly 10 pixels. [onMeasured] reports the bar's full height so the pages can leave room for it.
 * [onSelect] gets the tab index used by the Shell (0 Home, 1 Search, 3 Library).
 */
@Composable
fun GlassBottomNav(
    selected: Int,
    onCreate: () -> Unit,
    onMeasured: (Int) -> Unit = {},
    onSelect: (Int) -> Unit,
) {
    val dark = isDarkUi()
    val colors = MaterialTheme.colorScheme
    val gap = with(LocalDensity.current) { 10.toDp() }
    val items = listOf(
        Triple(0, "Home", Icons.Rounded.Home),
        Triple(1, "Search", Icons.Rounded.Search),
        Triple(3, "Library", Icons.Rounded.LibraryMusic),
    )
    Row(
        Modifier
            .onSizeChanged { onMeasured(it.height) }
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(54.dp)
                .liquid(27.dp)
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (tab, label, icon) ->
                val on = tab == selected
                val c = if (on) colors.onSurface else colors.onSurfaceVariant
                val itemShape = RoundedCornerShape(22.dp)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(itemShape)
                        .then(
                            if (on) {
                                Modifier
                                    .background(if (dark) Color.White.copy(alpha = 0.14f) else Accent.copy(alpha = 0.18f))
                                    .border(0.75.dp, if (dark) Color.White.copy(alpha = 0.22f) else Accent.copy(alpha = 0.32f), itemShape)
                            } else {
                                Modifier
                            },
                        )
                        .plainClickable { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, contentDescription = label, tint = c, modifier = Modifier.size(20.dp))
                    Text(
                        label,
                        color = c,
                        fontSize = 10.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(if (dark) Color.White else Charcoal)
                .border(0.75.dp, if (dark) Color.White.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.2f), CircleShape)
                .popClickable(onClick = onCreate),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = "Create",
                tint = if (dark) Charcoal else Color.White,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

/** The + button: start a playlist or import one from YouTube. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateSheet(onDismiss: () -> Unit, onOpenPlaylist: (String) -> Unit) {
    val ctx = LocalContext.current
    var naming by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Create",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        ListItem(
            headlineContent = { Text("New playlist") },
            supportingContent = { Text("Start an empty playlist") },
            leadingContent = { Icon(Icons.Rounded.QueueMusic, null) },
            modifier = Modifier.rippleClickable { naming = true },
        )
        ListItem(
            headlineContent = { Text("Import from YouTube") },
            supportingContent = { Text("Paste a playlist or song link") },
            leadingContent = { Icon(Icons.Rounded.Link, null) },
            modifier = Modifier.rippleClickable { importing = true },
        )
        Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
    if (naming) {
        NamePlaylistDialog("New playlist", "", onDismiss = { naming = false }) { name ->
            val p = Playlists.create(ctx, name)
            naming = false
            onOpenPlaylist(p.id)
        }
    }
    if (importing) {
        ImportYouTubeDialog(onDismiss = { importing = false }, onPlaylist = { id ->
            importing = false
            onOpenPlaylist(id)
        })
    }
}
