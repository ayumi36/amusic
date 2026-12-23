package com.akirou.amusic

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Same look as the sidebar: a small caption over a rounded group of rows. */
@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(
        title.uppercase(),
        Modifier.padding(start = 28.dp, top = 14.dp, bottom = 6.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        color = colors.onSurfaceVariant,
    )
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.6f)),
        content = content,
    )
}

@Composable
private fun RowDivider() {
    Box(
        Modifier.padding(start = 54.dp, end = 16.dp).fillMaxWidth().height(1.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
    )
}

@Composable
private fun Chevron(angle: Float = 0f, size: Int = 20) {
    Icon(
        Icons.Rounded.ChevronRight,
        null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(size.dp).rotate(angle),
    )
}

/** Plain white icon, title, optional second line, then whatever sits at the end. */
@Composable
private fun SettingRow(
    title: String,
    onClick: (() -> Unit)?,
    icon: ImageVector? = null,
    subtitle: String? = null,
    leading: @Composable () -> Unit = {
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
    },
    trailing: @Composable () -> Unit = { if (onClick != null) Chevron() },
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            if (subtitle != null) {
                Text(subtitle, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

/** A switch whose thumb spins: × when off, ✓ when on. The only accent colour on these pages. */
@Composable
private fun SpinSwitch(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val t by animateFloatAsState(if (on) 1f else 0f, tween(350), label = "spin")
    Box(
        Modifier.size(52.dp, 30.dp).clip(CircleShape)
            .background(if (on) Accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f))
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.offset(x = 3.dp + 22.dp * t).size(24.dp).rotate(360f * t).clip(CircleShape).background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (t > 0.5f) Icons.Rounded.Check else Icons.Rounded.Close,
                null,
                tint = Color.Black,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** Title and value on one line, then a thin white line with a round thumb. */
@Composable
private fun Adjust(title: String, value: Int, range: IntRange, unit: String, set: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val white = colors.onSurface
    val latest by rememberUpdatedState(set)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row {
            Text(title, Modifier.weight(1f), fontSize = 14.sp)
            Text("$value$unit", fontSize = 13.sp, color = colors.onSurfaceVariant)
        }
        Canvas(
            Modifier.fillMaxWidth().height(32.dp)
                .semantics {
                    contentDescription = title
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat())
                    setProgress { latest(it.roundToInt().coerceIn(range)); true }
                }
                .pointerInput(range) {
                    detectTapGestures { p ->
                        val r = 7.dp.toPx()
                        val f = ((p.x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                        latest(range.first + (f * (range.last - range.first)).roundToInt())
                    }
                }
                .pointerInput(range) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val r = 7.dp.toPx()
                        val f = ((change.position.x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                        latest(range.first + (f * (range.last - range.first)).roundToInt())
                    }
                },
        ) {
            val r = 7.dp.toPx()
            val f = ((value - range.first).toFloat() / (range.last - range.first)).coerceIn(0f, 1f)
            val cy = size.height / 2
            val thumb = Offset(r + f * (size.width - 2 * r), cy)
            val line = 2.dp.toPx()
            drawLine(white.copy(alpha = 0.2f), Offset(r, cy), Offset(size.width - r, cy), line, StrokeCap.Round)
            drawLine(white, Offset(r, cy), thumb, line, StrokeCap.Round)
            drawCircle(white, r, thumb)
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var island by rememberSaveable { mutableStateOf(false) }
    if (island) {
        BackHandler { island = false }
        IslandPage { island = false }
        return
    }
    val pkg = Uri.fromParts("package", ctx.packageName, null)
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
        PageHeader("Settings", onBack)
        Section("Player") {
            SettingRow("Floating Island", { island = true }, Icons.Outlined.Smartphone)
        }
        Section("System") {
            SettingRow("Notifications", {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
                )
            }, Icons.Outlined.Notifications)
            RowDivider()
            SettingRow("App permissions", {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            }, Icons.Outlined.Security)
        }
        Section("About") {
            SettingRow("Version", null, Icons.Outlined.Info, trailing = {
                Text(version, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            })
        }
    }
}

@Composable
private fun IslandPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var overBar by remember { mutableStateOf(IslandService.instance != null) }
    var on by remember { mutableStateOf(IslandPref.enabled(ctx) && (overBar || Settings.canDrawOverlays(ctx))) }
    var shape by remember { mutableStateOf(IslandPref.shape(ctx)) }
    var customise by rememberSaveable { mutableStateOf(false) }

    // back from the system "display over other apps" page
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        on = Settings.canDrawOverlays(ctx)
        IslandPref.setEnabled(ctx, on)
    }
    // back from the system accessibility page
    val accessibility = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        overBar = IslandService.instance != null
        if (overBar) {
            on = true
            IslandPref.setEnabled(ctx, true)
        } else {
            on = IslandPref.enabled(ctx) && Settings.canDrawOverlays(ctx)
        }
    }
    DisposableEffect(Unit) {
        IslandPref.preview = true
        onDispose { IslandPref.preview = false }
    }

    fun toggle(value: Boolean) {
        if (value && !overBar && !Settings.canDrawOverlays(ctx)) {
            permission.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", ctx.packageName, null)),
            )
        } else {
            on = value
            IslandPref.setEnabled(ctx, value)
        }
    }
    fun openAccessibility() = accessibility.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    if (customise) {
        BackHandler { customise = false }
        CustomisePage { customise = false }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
        PageHeader("Floating Island", onBack)
        Section("General") {
            SettingRow("Show Floating Island", { toggle(!on) }, Icons.Outlined.Layers, "Play a song to use it") {
                SpinSwitch(on, "Show Floating Island") { toggle(it) }
            }
            RowDivider()
            SettingRow(
                "Show over status bar",
                { openAccessibility() },
                Icons.Outlined.VerticalAlignTop,
                if (overBar) null else "Needs Accessibility access",
            ) {
                SpinSwitch(overBar, "Show over status bar") { openAccessibility() }
            }
        }
        if (!on) return@Column

        Section("Appearance") {
            StyleRow(shape) {
                shape = it
                IslandPref.set(ctx, "shape", it)
            }
            RowDivider()
            SettingRow("Customise", { customise = true }, Icons.Outlined.Tune)
        }
    }
}

/** The Style row and its small floating card of choices. */
@Composable
private fun StyleRow(shape: Int, pick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = open
    val angle by animateFloatAsState(if (open) -90f else 90f, label = "chevron")
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    // under the row and against its right end; above it when there is no room below
    val position = remember(gap) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val x = (anchorBounds.right - popupContentSize.width).coerceAtLeast(0)
                val below = anchorBounds.bottom
                val y = if (below + popupContentSize.height <= windowSize.height - gap) below
                else (anchorBounds.top - popupContentSize.height).coerceAtLeast(0)
                return IntOffset(x, y)
            }
        }
    }
    Box {
        SettingRow(
            "Style",
            { open = !open },
            Icons.Outlined.Palette,
            if (shape == IslandPref.PILL) "Pill" else "Notch",
        ) { Chevron(angle) }
        if (shown.currentState || shown.targetState) {
            Popup(position, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                AnimatedVisibility(
                    shown,
                    enter = fadeIn() + scaleIn(initialScale = 0.9f, transformOrigin = TransformOrigin(1f, 0f)),
                    exit = fadeOut() + scaleOut(targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 0f)),
                ) {
                    Column(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp).width(260.dp)
                            .shadow(12.dp, RoundedCornerShape(24.dp))
                            .clip(RoundedCornerShape(24.dp))
                            .background(colors.surfaceVariant)
                            .padding(8.dp),
                    ) {
                        listOf(
                            Triple(IslandPref.PILL, "Pill", "A floating capsule"),
                            Triple(IslandPref.NOTCH, "Notch", "Flares into the top edge"),
                        ).forEach { (id, name, about) ->
                            val picked = shape == id
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    .background(if (picked) colors.onSurface.copy(alpha = 0.1f) else Color.Transparent)
                                    .clickable {
                                        pick(id)
                                        open = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Text(about, fontSize = 12.sp, color = colors.onSurfaceVariant)
                                }
                                if (picked) Icon(Icons.Rounded.Check, null, tint = colors.onSurface, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomisePage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var width by remember { mutableStateOf(IslandPref.width(ctx)) }
    var x by remember { mutableStateOf(IslandPref.x(ctx)) }
    var y by remember { mutableStateOf(IslandPref.y(ctx).coerceAtLeast(0)) }
    var height by remember { mutableStateOf(IslandPref.height(ctx)) }
    var round by remember { mutableStateOf(IslandPref.round(ctx)) }
    var maxWidth by remember { mutableStateOf(IslandPref.maxWidth(ctx)) }
    var edges by remember { mutableStateOf(IslandPref.edges(ctx)) }
    fun save(key: String, v: Int) = IslandPref.set(ctx, key, v)
    fun matchEdges(value: Boolean) {
        edges = value
        save("edges", if (value) 1 else 0)
        maxWidth = IslandPref.maxWidth(ctx)
    }
    // the slider stops where the island meets the screen edge
    val room = remember(width, y) { IslandPref.room(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
        PageHeader("Customise", onBack)
        Section("Size") {
            Adjust("Width", width, 80..260, " dp") { width = it; save("width", it) }
            Adjust("Height", height, 28..56, " dp") { height = it; save("height", it) }
            Adjust("Expanded corner rounding", round, 0..200, "%") { round = it; save("round", it) }
            SettingRow("Expand to island edges", { matchEdges(!edges) }, Icons.Outlined.Layers, "As wide as the island can travel") {
                SpinSwitch(edges, "Expand to island edges") { matchEdges(it) }
            }
            if (!edges) Adjust("Expanded width", maxWidth, 70..100, "%") { maxWidth = it; save("maxw", it) }
        }
        Section("Position") {
            Adjust("Left / right", x.coerceIn(-room, room), -room..room, " dp") { x = it; save("x", it) }
            Adjust("From top", y, 0..120, " dp") { y = it; save("y", it) }
        }
        Text(
            "Reset to default",
            Modifier.align(Alignment.CenterHorizontally).padding(top = 18.dp).clip(CircleShape)
                .clickable {
                    // reset keeps the chosen style
                    val style = IslandPref.shape(ctx)
                    IslandPref.reset(ctx)
                    save("shape", style)
                    width = IslandPref.width(ctx)
                    height = IslandPref.height(ctx)
                    x = IslandPref.x(ctx)
                    y = 0
                    round = IslandPref.round(ctx)
                    maxWidth = IslandPref.maxWidth(ctx)
                    edges = false
                }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            fontWeight = FontWeight.SemiBold,
        )
    }
}
