package com.akirou.amusic

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun SettingRow(title: String, subtitle: String, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader("Settings", onBack)
        SettingRow("Floating Island", "Now playing pill at the top of your screen", { island = true })
        SettingRow("Notifications", "Player and app notifications", {
            ctx.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
            )
        })
        SettingRow("App permissions", "Music access, battery and more", {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        })
        SettingRow("Version", version, {})
    }
}

@Composable
private fun RoundButton(glyph: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).border(1.5.dp, Accent, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

/** Title, then: step down, slider, value, step up. */
@Composable
private fun Adjust(title: String, value: Int, range: IntRange, unit: String, less: String, more: String, set: (Int) -> Unit) {
    Text(title, Modifier.padding(start = 20.dp, top = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(less) { set((value - 1).coerceIn(range)) }
        Slider(
            value = value.toFloat(),
            onValueChange = { set(it.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        Text("$value $unit", Modifier.width(60.dp), fontSize = 13.sp)
        RoundButton(more) { set((value + 1).coerceIn(range)) }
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 120.dp)) {
        PageHeader("Floating Island", onBack)
        SettingRow("Show Floating Island", "Needs \"Display over other apps\"", { toggle(!on) }) {
            Switch(checked = on, onCheckedChange = { toggle(it) })
        }
        SettingRow(
            "Show over status bar",
            if (overBar) "On" else "Turn on \"Amusic Floating Island\" in Accessibility",
            { accessibility.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
        ) {
            Switch(checked = overBar, onCheckedChange = { accessibility.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        }
        if (on) {
            Text("Shape", Modifier.padding(start = 20.dp, top = 12.dp), fontWeight = FontWeight.Bold)
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Pill", "Notch", "Water drop").forEachIndexed { i, name ->
                    Text(
                        name,
                        color = if (shape == i) Color.Black else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clip(CircleShape)
                            .background(if (shape == i) Accent else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                shape = i
                                IslandPref.set(ctx, "shape", i)
                            }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    )
                }
            }
            fun save(key: String, v: Int) = IslandPref.set(ctx, key, v)
            Adjust("Position horizontal", x, -200..200, "dp", "‹", "›") { x = it; save("x", it) }
            Adjust("Position vertical", y, 0..120, "dp", "⌃", "⌄") { y = it; save("y", it) }
            if (shape != IslandPref.DROP) {
                Adjust("Size horizontal", width, 80..260, "dp", "−", "+") { width = it; save("width", it) }
                Adjust("Size vertical", height, 28..56, "dp", "−", "+") { height = it; save("height", it) }
            }
            Adjust("Edge rounding", round, 0..100, "%", "−", "+") { round = it; save("round", it) }
            Adjust("Expanded popup width", maxWidth, 70..100, "%", "−", "+") { maxWidth = it; save("maxw", it) }
            SettingRow("Reset", "Size, position and rounding", {
                IslandPref.reset(ctx)
                width = IslandPref.width(ctx)
                height = IslandPref.height(ctx)
                x = IslandPref.x(ctx)
                y = 0
                round = IslandPref.round(ctx)
                maxWidth = IslandPref.maxWidth(ctx)
            })
            Text(
                "Play a song to use it. Over the status bar, some phones don't register taps, so move it lower if tapping does nothing.",
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
