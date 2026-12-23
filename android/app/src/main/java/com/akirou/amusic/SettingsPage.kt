package com.akirou.amusic

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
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

/** Round back button, then the page name in large type. */
@Composable
private fun TitleBar(title: String, onBack: () -> Unit) {
    PageHeader("", onBack)
    Text(
        title,
        Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 4.dp),
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    )
}

@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
        TitleBar(title, onBack)
        content()
    }
}

@Composable
private fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        content = content,
    )
}

/** A quiet caption over a rounded group of rows. */
@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        Modifier.padding(start = 24.dp, top = 22.dp, bottom = 10.dp),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Group(content = content)
}

@Composable
private fun RowDivider() {
    Box(
        Modifier.padding(start = 72.dp, end = 18.dp).fillMaxWidth().height(1.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
    )
}

@Composable
private fun Chevron(angle: Float = 0f) {
    Icon(
        Icons.Rounded.ChevronRight,
        null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.size(22.dp).rotate(angle),
    )
}

/** Icon in a soft tile, title and second line, then whatever sits at the end. */
@Composable
private fun SettingRow(
    title: String,
    onClick: (() -> Unit)?,
    icon: ImageVector,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = { if (onClick != null) Chevron() },
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.rippleClickable(onClick = onClick) else Modifier)
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(colors.onSurface.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(21.dp), tint = colors.onSurface) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant)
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

/** Title with its value in a chip, then a thick track with a bar thumb. */
@Composable
private fun Adjust(title: String, value: Int, range: IntRange, unit: String, set: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val white = colors.onSurface
    val latest by rememberUpdatedState(set)
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                "$value$unit",
                Modifier.clip(CircleShape).background(white.copy(alpha = 0.08f)).padding(horizontal = 10.dp, vertical = 3.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            Modifier.fillMaxWidth().height(32.dp)
                .semantics {
                    contentDescription = title
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat())
                    setProgress { latest(it.roundToInt().coerceIn(range)); true }
                }
                .pointerInput(range) {
                    detectTapGestures { p ->
                        val f = (p.x / size.width).coerceIn(0f, 1f)
                        latest(range.first + (f * (range.last - range.first)).roundToInt())
                    }
                }
                .pointerInput(range) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val f = (change.position.x / size.width).coerceIn(0f, 1f)
                        latest(range.first + (f * (range.last - range.first)).roundToInt())
                    }
                },
        ) {
            val span = (range.last - range.first).coerceAtLeast(1)
            val f = ((value - range.first).toFloat() / span).coerceIn(0f, 1f)
            val cy = size.height / 2
            val edge = 5.dp.toPx()
            val x = edge + f * (size.width - edge * 2)
            val line = 10.dp.toPx()
            drawLine(white.copy(alpha = 0.14f), Offset(edge, cy), Offset(size.width - edge, cy), line, StrokeCap.Round)
            drawLine(white.copy(alpha = 0.85f), Offset(edge, cy), Offset(x, cy), line, StrokeCap.Round)
            val w = 5.dp.toPx()
            val h = 26.dp.toPx()
            drawRoundRect(white, Offset(x - w / 2, cy - h / 2), Size(w, h), CornerRadius(w / 2, w / 2))
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    // every tap inside settings ripples instead of shrinking
    CompositionLocalProvider(LocalIndication provides PressRipple) { SettingsHome(onBack) }
}

@Composable
private fun SettingsHome(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var island by rememberSaveable { mutableStateOf(false) }
    if (island) {
        BackHandler { island = false }
        IslandPage { island = false }
        return
    }
    val pkg = Uri.fromParts("package", ctx.packageName, null)
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty() }
    Page("Settings", onBack) {
        Section("Player") {
            SettingRow("Floating Island", { island = true }, Icons.Outlined.Smartphone, "Now playing, over any app")
        }
        Section("System") {
            SettingRow("Notifications", {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
                )
            }, Icons.Outlined.Notifications, "Playback controls and alerts")
            RowDivider()
            SettingRow("App permissions", {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            }, Icons.Outlined.Security, "Manage what Amusic can access")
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
    var styles by remember { mutableStateOf(false) }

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
    fun pick(id: Int) {
        styles = false
        shape = id
        IslandPref.set(ctx, "shape", id)
    }

    if (customise) {
        BackHandler { customise = false }
        CustomisePage { customise = false }
        return
    }

    Page("Floating Island", onBack) {
        Section("General") {
            SettingRow("Show Floating Island", { toggle(!on) }, Icons.Outlined.Layers, "Play a song to use it") {
                SpinSwitch(on, "Show Floating Island") { toggle(it) }
            }
            RowDivider()
            SettingRow(
                "Show over status bar",
                { openAccessibility() },
                Icons.Outlined.VerticalAlignTop,
                if (overBar) "Uses Accessibility access" else "Needs Accessibility access",
            ) {
                SpinSwitch(overBar, "Show over status bar") { openAccessibility() }
            }
        }
        if (!on) return@Page

        Section("Appearance") {
            SettingRow("Style", { styles = true }, Icons.Outlined.Palette, if (shape == IslandPref.PILL) "Pill" else "Notch") {
                Box {
                    Chevron(90f)
                    AppMenu(styles, { styles = false }) {
                        AppMenuItem("Pill", { pick(IslandPref.PILL) }, subtitle = "A floating capsule", selected = shape == IslandPref.PILL)
                        AppMenuItem("Notch", { pick(IslandPref.NOTCH) }, subtitle = "Flares into the top edge", selected = shape == IslandPref.NOTCH)
                    }
                }
            }
            RowDivider()
            SettingRow("Customise", { customise = true }, Icons.Outlined.Tune, "Size, corners and position")
        }
    }
}

/** A small drawing of the top of the phone, showing the island as it is being set. */
@Composable
private fun Preview(expanded: Boolean, notch: Boolean, width: Int, height: Int, x: Int, y: Int, round: Int, maxWidth: Int) {
    val screen = LocalConfiguration.current.screenWidthDp.coerceAtLeast(1)
    Group {
        BoxWithConstraints(Modifier.fillMaxWidth().height(172.dp).background(Color.White.copy(alpha = 0.05f))) {
            val scale = this.maxWidth.value / screen
            val w = if (expanded) this.maxWidth * (maxWidth / 100f) else (width * scale).dp
            val h = if (expanded) 108.dp else (height * scale).dp
            val bottom = if (expanded) (32 * round / 100f).dp else h / 2
            val top = if (notch && y == 0) 0.dp else bottom
            Box(
                Modifier.align(Alignment.TopCenter)
                    .offset(x = if (expanded) 0.dp else (x * scale).dp, y = (y * scale).coerceAtMost(60f).dp)
                    .size(w, h)
                    .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
                    .background(Color.Black),
            )
        }
    }
}

@Composable
private fun Tabs(selected: Int, pick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Group(Modifier.padding(top = 12.dp, bottom = 12.dp)) {
        Row(Modifier.padding(5.dp)) {
            listOf("Island", "Expanded", "Position").forEachIndexed { i, name ->
                Box(
                    Modifier.weight(1f).height(42.dp).clip(CircleShape)
                        .background(if (selected == i) colors.onSurface.copy(alpha = 0.12f) else Color.Transparent)
                        .rippleClickable { pick(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        name,
                        fontSize = 14.sp,
                        fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected == i) colors.onSurface else colors.onSurfaceVariant,
                    )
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
    var tab by rememberSaveable { mutableStateOf(0) }
    fun save(key: String, v: Int) = IslandPref.set(ctx, key, v)
    fun matchEdges(value: Boolean) {
        edges = value
        save("edges", if (value) 1 else 0)
        maxWidth = IslandPref.maxWidth(ctx)
    }
    // the slider stops where the island meets the screen edge
    val room = remember(width, y) { IslandPref.room(ctx) }

    Page("Customise", onBack) {
        Spacer(Modifier.height(16.dp))
        Preview(tab == 1, IslandPref.shape(ctx) == IslandPref.NOTCH, width, height, x.coerceIn(-room, room), y, round, maxWidth)
        Tabs(tab) { tab = it }
        Group(Modifier.animateContentSize()) {
            Spacer(Modifier.height(4.dp))
            when (tab) {
                0 -> {
                    Adjust("Width", width, 80..260, " dp") { width = it; save("width", it) }
                    Adjust("Height", height, 28..56, " dp") { height = it; save("height", it) }
                }
                1 -> {
                    Adjust("Corner rounding", round, 0..200, "%") { round = it; save("round", it) }
                    SettingRow("Expand to island edges", { matchEdges(!edges) }, Icons.Outlined.Layers, "As wide as the island can travel") {
                        SpinSwitch(edges, "Expand to island edges") { matchEdges(it) }
                    }
                    if (!edges) Adjust("Width", maxWidth, 70..100, "%") { maxWidth = it; save("maxw", it) }
                }
                else -> {
                    Adjust("Left / right", x.coerceIn(-room, room), -room..room, " dp") { x = it; save("x", it) }
                    Adjust("From top", y, 0..120, " dp") { y = it; save("y", it) }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Group(Modifier.padding(top = 16.dp)) {
            Box(
                Modifier.fillMaxWidth().height(54.dp).rippleClickable {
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
                },
                contentAlignment = Alignment.Center,
            ) { Text("Reset to default", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}
