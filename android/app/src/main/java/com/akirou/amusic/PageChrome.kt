package com.akirou.amusic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The header of every plain sub-page: round back button, small title and, when [onQuery] is given,
 * a round search button on the right that grows into a full-width pill.
 */
@Composable
fun PageHeader(title: String, onBack: () -> Unit, query: String = "", onQuery: ((String) -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val close = {
        focus.clearFocus()
        onQuery?.invoke("")
        open = false
    }
    BackHandler(enabled = open) { close() }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(42.dp)) {
        val width by animateDpAsState(
            if (open) maxWidth else 42.dp,
            spring(dampingRatio = 0.85f, stiffness = 420f),
            label = "searchPill",
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(colors.surfaceVariant).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ChevronLeft, "Back", tint = colors.onSurface) }
            Text(
                title,
                Modifier.weight(1f).padding(start = 12.dp, end = if (onQuery != null) 54.dp else 0.dp),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onQuery != null) {
            Row(
                Modifier.align(Alignment.CenterEnd).width(width).height(42.dp)
                    .clip(RoundedCornerShape(21.dp)).background(colors.surfaceVariant)
                    .clickable(enabled = !open) { open = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Search, "Search", Modifier.size(20.dp), tint = colors.onSurface)
                }
                if (open) {
                    val requester = remember { FocusRequester() }
                    LaunchedEffect(Unit) { requester.requestFocus() }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text("Search", color = colors.onSurfaceVariant, fontSize = 15.sp, maxLines = 1)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = onQuery,
                            singleLine = true,
                            textStyle = TextStyle(color = colors.onSurface, fontSize = 15.sp),
                            cursorBrush = SolidColor(colors.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(requester),
                        )
                    }
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).clickable { close() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "Close search", Modifier.size(20.dp), tint = colors.onSurfaceVariant) }
                }
            }
        }
    }
}

/** "Artist \u2022 3:14" under a song title; just the artist when the length is unknown. */
fun artistMeta(artist: String, durationSec: Long): String =
    listOf(artist, if (durationSec > 0) fmt(durationSec * 1000L) else "").filter { it.isNotBlank() }.joinToString(" \u2022 ")

/** Loading mark for a tapped song: three dots that light up one after another. */
@Composable
fun DotsLoader(modifier: Modifier = Modifier, color: Color = Accent, dot: Dp = 6.dp) {
    val phase by rememberInfiniteTransition(label = "dots").animateFloat(
        0f, 3f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "dotsPhase",
    )
    Canvas(modifier.size(dot * 4f, dot)) {
        val r = size.height / 2f
        for (i in 0 until 3) {
            val gap = kotlin.math.abs(phase - i)
            val lit = (1f - minOf(gap, 3f - gap)).coerceAtLeast(0f)
            drawCircle(color.copy(alpha = 0.3f + 0.7f * lit), r * (0.75f + 0.25f * lit), Offset(r + i * r * 3f, r))
        }
    }
}

/** Small rounded 3-dots dropdown with short rows. */
@Composable
fun CompactMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    MaterialTheme(shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(14.dp))) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier.background(colors.surfaceVariant),
            content = content,
        )
    }
}

@Composable
fun CompactMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(38.dp).clickable(onClick = onClick).padding(start = 14.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 14.sp, color = colors.onSurface, maxLines = 1)
    }
}
