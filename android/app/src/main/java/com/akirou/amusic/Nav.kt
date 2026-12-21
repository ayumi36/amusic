package com.akirou.amusic

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Floating bottom bar: a compact solid pill with Home / Search / Library and a round + button, 16dp from each side.
 * The selected tab is a light pill that slides smoothly between the tabs.
 * The gap under it is exactly 10 pixels. [onMeasured] reports the bar's full height so the pages can leave room for it.
 * [onSelect] gets the tab index used by the Shell (0 Home, 1 Search, 3 Library).
 */
@Composable
fun GlassBottomNav(
    selected: Int,
    onCreate: () -> Unit,
    createOpen: Boolean = false,
    onMeasured: (Int) -> Unit = {},
    onSelect: (Int) -> Unit,
) {
    val dark = isDarkUi()
    val colors = MaterialTheme.colorScheme
    val gap = 20.dp
    val items = listOf(
        Triple(0, "Home", Icons.Rounded.Home),
        Triple(1, "Search", Icons.Rounded.Search),
        Triple(3, "Library", Icons.Rounded.LibraryMusic),
    )
    val barH = 65.dp
    val plusRot by animateFloatAsState(
        if (createOpen) 45f else 0f,
        spring(dampingRatio = 0.7f, stiffness = 380f),
        label = "plusRot",
    )
    val pad = 5.dp
    Row(
        Modifier
            .onSizeChanged { onMeasured(it.height) }
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = gap, end = gap, bottom = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .height(barH)
                .barSurface(RoundedCornerShape(barH / 2))
                .background(if (dark) Charcoal else Color.White),
        ) {
            val itemW = (maxWidth - pad * 2) / items.size
            val idx = items.indexOfFirst { it.first == selected }
            val pillX by animateDpAsState(
                pad + itemW * idx.coerceAtLeast(0),
                spring(dampingRatio = 0.8f, stiffness = 380f),
                label = "navPillX",
            )
            val pillAlpha by animateFloatAsState(if (idx >= 0) 1f else 0f, tween(180), label = "navPillAlpha")
            // the sliding selection pill
            Box(
                Modifier
                    .offset(x = pillX, y = pad)
                    .width(itemW)
                    .height(barH - pad * 2)
                    .graphicsLayer { alpha = pillAlpha }
                    .clip(RoundedCornerShape((barH - pad * 2) / 2))
                    .background(if (dark) Color.White.copy(alpha = 0.13f) else Color(0xFFDADADA)),
            )
            Row(
                Modifier.fillMaxSize().padding(pad),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { (tab, label, icon) ->
                    val on = tab == selected
                    val c by animateColorAsState(
                        if (dark) { if (on) Color.White else Color(0xFFD0D1D9) } else if (on) colors.onSurface else colors.onSurfaceVariant,
                        tween(200),
                        label = "navTint",
                    )
                    // each tab plays its own little move when it gets selected
                    val anim = remember { Animatable(1f) }
                    LaunchedEffect(on) {
                        if (on) {
                            anim.snapTo(0f)
                            anim.animateTo(
                                1f,
                                if (tab == 1) tween(650) else spring(dampingRatio = 0.35f, stiffness = 300f),
                            )
                        } else {
                            anim.snapTo(1f)
                        }
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape((barH - pad * 2) / 2))
                            .plainClickable { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            icon,
                            contentDescription = label,
                            tint = c,
                            modifier = Modifier.size(22.dp).graphicsLayer {
                                val left = 1f - anim.value // 1 at the start of the move, 0 at rest
                                var s = if (on) 1.12f else 1f
                                when (tab) {
                                    0 -> { // Home hops up
                                        translationY = left * 9.dp.toPx()
                                        s -= left * 0.3f
                                    }
                                    1 -> { // Search looks around in a circle and zooms in
                                        val turn = (1f - left) * 2f * Math.PI.toFloat()
                                        val reach = 4.dp.toPx() * left.coerceAtLeast(0f)
                                        translationX = kotlin.math.sin(turn) * reach
                                        translationY = -kotlin.math.cos(turn) * reach
                                        s += kotlin.math.sin(turn / 2f) * 0.2f
                                    }
                                    else -> translationY = -left * 10.dp.toPx() // Library drops onto the shelf
                                }
                                // and squashes as it lands
                                val squash = if (tab == 3) left * 0.3f else 0f
                                scaleX = s * (1f + squash)
                                scaleY = s * (1f - squash)
                            },
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            label,
                            color = c,
                            fontSize = 11.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(barH)
                .clip(CircleShape)
                .background(if (dark) Color.White else Charcoal)
                .popClickable(onClick = onCreate),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = "Create",
                tint = if (dark) Charcoal else Color.White,
                modifier = Modifier.size(26.dp).graphicsLayer { rotationZ = plusRot },
            )
        }
    }
}

@Composable
private fun CreateCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val dark = isDarkUi()
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .barSurface(RoundedCornerShape(24.dp))
            .rippleClickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(if (dark) Color(0xFF40424C) else Color(0xFFDADADA)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (dark) Color.White else colors.onSurface,
            )
            Text(
                subtitle,
                fontSize = 13.sp,
                color = if (dark) Color(0xFFB9BAC4) else colors.onSurfaceVariant,
            )
        }
    }
}

/** The + button: start a playlist or import one from YouTube. */
@Composable
fun CreateSheet(onDismiss: () -> Unit, onOpenPlaylist: (String) -> Unit) {
    val ctx = LocalContext.current
    var naming by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importingSpotify by remember { mutableStateOf(false) }
    MinimalSheet(onDismiss) {
        Text(
            "Create",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 6.dp),
        )
        SheetRow(SheetOp(Icons.Rounded.QueueMusic, "New playlist") { naming = true })
        SheetRow(SheetOp(Icons.Rounded.Link, "Import from YouTube") { importing = true })
        SheetRow(SheetOp(Icons.Rounded.LibraryMusic, "Import from Spotify") { importingSpotify = true })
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
    if (importingSpotify) {
        ImportSpotifyDialog(onDismiss = { importingSpotify = false }, onPlaylist = { id ->
            importingSpotify = false
            onOpenPlaylist(id)
        })
    }
}
