package com.akirou.amusic

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A titled group of rows on one rounded card. */
@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        Modifier.padding(start = 28.dp, top = 18.dp, bottom = 8.dp),
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = Accent,
    )
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.07f))
            .padding(vertical = 4.dp),
        content = content,
    )
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit = {
        if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    },
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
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
            SettingRow(Icons.Rounded.Smartphone, "Floating Island", "Now playing at the top of your screen", { island = true })
        }
        Section("System") {
            SettingRow(Icons.Rounded.Notifications, "Notifications", "Player and app notifications", {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
                )
            })
            SettingRow(Icons.Rounded.Security, "App permissions", "Music access, battery and more", {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            })
        }
        Section("About") {
            SettingRow(Icons.Rounded.Info, "Version", version, null)
        }
    }
}

@Composable
private fun StepButton(glyph: String, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

/** Title and value on one line, then: step down, slider, step up. */
@Composable
private fun Adjust(title: String, value: Int, range: IntRange, unit: String, set: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("$value$unit", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("−") { set((value - 1).coerceIn(range)) }
            Slider(
                value = value.toFloat(),
                onValueChange = { set(it.toInt()) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            StepButton("+") { set((value + 1).coerceIn(range)) }
        }
    }
}

@Composable
private fun IslandPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var overBar by remember { mutableStateOf(IslandService.instance != null) }
    var on by remember { mutableStateOf(IslandPref.enabled(ctx) && (overBar || Settings.canDrawOverlays(ctx))) }
    var shape by remember { mutableStateOf(IslandPref.shape(ctx)) }
    var width by remember { mutableStateOf(IslandPref.width(ctx)) }
    var x by remember { mutableStateOf(IslandPref.x(ctx)) }
    var y by remember { mutableStateOf(IslandPref.y(ctx).coerceAtLeast(0)) }
    var height by remember { mutableStateOf(IslandPref.height(ctx)) }
    var round by remember { mutableStateOf(IslandPref.round(ctx)) }
    var maxWidth by remember { mutableStateOf(IslandPref.maxWidth(ctx)) }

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
    fun save(key: String, v: Int) = IslandPref.set(ctx, key, v)
    val switchColors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.White)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
        PageHeader("Floating Island", onBack)
        Section("General") {
            SettingRow(Icons.Rounded.Layers, "Show Floating Island", "Play a song to use it", { toggle(!on) }) {
                Switch(checked = on, onCheckedChange = { toggle(it) }, colors = switchColors)
            }
            SettingRow(
                Icons.Rounded.VerticalAlignTop,
                "Show over status bar",
                if (overBar) "On" else "Needs Accessibility access",
                { openAccessibility() },
            ) {
                Switch(checked = overBar, onCheckedChange = { openAccessibility() }, colors = switchColors)
            }
        }
        if (!on) return@Column

        Section("Style") {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Pill", "Notch", "Water drop").forEachIndexed { i, name ->
                    Text(
                        name,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        color = if (shape == i) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).clip(CircleShape)
                            .background(if (shape == i) Accent else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f))
                            .clickable {
                                shape = i
                                save("shape", i)
                            }
                            .padding(vertical = 10.dp),
                    )
                }
            }
            Adjust("Edge rounding", round, 0..200, "%") { round = it; save("round", it) }
        }
        Section("Size") {
            if (shape != IslandPref.DROP) {
                Adjust("Width", width, 80..260, " dp") { width = it; save("width", it) }
                Adjust("Height", height, 28..56, " dp") { height = it; save("height", it) }
            }
            Adjust("Expanded width", maxWidth, 70..100, "%") { maxWidth = it; save("maxw", it) }
        }
        Section("Position") {
            Adjust("Left / right", x, -200..200, " dp") { x = it; save("x", it) }
            Adjust("From top", y, 0..120, " dp") { y = it; save("y", it) }
        }
        Text(
            "Reset to default",
            Modifier.align(Alignment.CenterHorizontally).padding(top = 18.dp).clip(CircleShape)
                .clickable {
                    IslandPref.reset(ctx)
                    width = IslandPref.width(ctx)
                    height = IslandPref.height(ctx)
                    x = IslandPref.x(ctx)
                    y = 0
                    round = IslandPref.round(ctx)
                    maxWidth = IslandPref.maxWidth(ctx)
                }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            color = Accent,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "If tapping the island does nothing over the status bar, move it a bit lower.",
            Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
