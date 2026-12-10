package com.akirou.amusic

import android.content.Context
import android.net.Uri
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwitchAccount
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** App theme choice: "light" (default), "dark" or "system". Saved in SharedPreferences. */
object ThemePref {
    var mode by mutableStateOf("light")
        private set

    fun load(ctx: Context) {
        mode = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE).getString("theme", "light") ?: "light"
    }

    fun set(ctx: Context, value: String) {
        mode = value
        ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE).edit().putString("theme", value).apply()
    }
}

/** Signed-in account name, or null when logged out. Call [set] from the login flow once auth is wired in. */
object AccountPref {
    /** Profile picture URL (not persisted; read from Firebase on start / after login). */
    var photo by mutableStateOf<String?>(null)

    var name by mutableStateOf<String?>(null)
        private set

    /** True while a new DP is uploading in the background (the new picture is already shown from the local file). */
    var uploading by mutableStateOf(false)
        private set

    // app-level scope: the upload keeps going if the user leaves the Profile page
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)
        name = p.getString("account_name", null)
        photo = p.getString("account_photo", null) // cached URL, shown instantly; Coil serves the bytes from its disk cache
    }

    /** Sets the DP URL and remembers it for the next launch (null clears it). */
    fun savePhoto(ctx: Context, value: String?) {
        photo = value
        val e = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE).edit()
        if (value == null) e.remove("account_photo") else e.putString("account_photo", value)
        e.apply()
    }

    /**
     * Shows the adjusted WebP right away from a local file, uploads it through the backend in the background,
     * pre-loads the ImageKit sizes into Coil's cache, then swaps to the URL. On failure the old DP comes back.
     */
    fun changePhoto(ctx: Context, bytes: ByteArray) {
        if (uploading) return
        val app = ctx.applicationContext
        val previous = photo
        val local = File(app.filesDir, "dp_${System.currentTimeMillis()}.webp")
        runCatching { local.writeBytes(bytes) }
        photo = Uri.fromFile(local).toString()
        uploading = true
        bg.launch {
            try {
                val url = Auth.uploadPhoto(bytes)
                for (px in intArrayOf(1024, 160)) {
                    runCatching { app.imageLoader.execute(ImageRequest.Builder(app).data(Auth.dpUrl(url, px)).build()) }
                }
                savePhoto(app, url)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                savePhoto(app, previous)
                Toast.makeText(app, e.message ?: "Upload failed", Toast.LENGTH_LONG).show()
            } finally {
                uploading = false
                app.filesDir.listFiles { f -> f.name.startsWith("dp_") }?.forEach { runCatching { it.delete() } }
            }
        }
    }

    fun set(ctx: Context, value: String?) {
        name = value
        val e = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE).edit()
        if (value == null) e.remove("account_name") else e.putString("account_name", value)
        e.apply()
    }
}

/**
 * Left sidebar opened from the avatar on Home.
 * Header: profile picture + name + ">" (or "No Profile" + "Login" when logged out), a small gap, then the rows.
 */
@Composable
fun SideMenu(
    visible: Boolean,
    onClose: () -> Unit,
    onLogin: () -> Unit,
    onProfile: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onFollowing: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSettings: () -> Unit,
    onHelp: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val none = remember { MutableInteractionSource() }
    val name = AccountPref.name

    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(interactionSource = none, indication = null, onClick = onClose),
        )
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally { -it },
        exit = slideOutHorizontally { -it },
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.82f)
                .clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp))
                .background(colors.surface)
                .statusBarsPadding()
                .navigationBarsPadding()
                // swallow taps so they do not reach the scrim underneath
                .clickable(interactionSource = none, indication = null) {},
        ) {
            // profile card
            Box(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF3B2F5E), Color(0xFF6B54A8), Color(0xFF9B7FE0))))
                    .clickable(interactionSource = none, indication = null, onClick = if (name == null) onLogin else onProfile),
            ) {
                // soft decorative circles
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 44.dp, y = (-44).dp).size(140.dp)
                        .clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
                )
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(x = 20.dp, y = 40.dp).size(90.dp)
                        .clip(CircleShape).background(Color.White.copy(alpha = 0.06f)),
                )
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(68.dp)
                                .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val photo = AccountPref.photo
                            if (name != null && photo != null) {
                                AsyncImage(
                                    model = Auth.dpUrl(photo, 160),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.Person, null, tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                name ?: "No Profile",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (name == null) "Sign in to sync your music" else "${Cloud.following.size} following",
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.8f),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (name == null) Color.White else Color.White.copy(alpha = 0.2f))
                            .clickable(onClick = if (name == null) onLogin else onProfile)
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    ) {
                        Text(
                            if (name == null) "Login" else "View profile",
                            color = if (name == null) Color(0xFF4B3A7C) else Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                SideSection(
                    "Your music",
                    listOf(
                        SideItem(Icons.Rounded.Download, "Download", null, onDownloads),
                        SideItem(Icons.Rounded.History, "History", null, onHistory),
                        SideItem(Icons.Rounded.Group, "Following", Cloud.following.size.takeIf { it > 0 }?.toString(), onFollowing),
                    ),
                )
                SideSection("Account", listOf(SideItem(Icons.Rounded.SwitchAccount, "Switch Acc", null, onSwitchAccount)))
                SideSection(
                    "App",
                    listOf(
                        SideItem(Icons.Rounded.Settings, "Settings", null, onSettings),
                        SideItem(Icons.AutoMirrored.Rounded.HelpOutline, "Help & Feedback", null, onHelp),
                    ),
                )
            }
        }
    }
}

private data class SideItem(val icon: ImageVector, val label: String, val badge: String?, val onClick: () -> Unit)

/** A small caption and a rounded group of rows with thin dividers. */
@Composable
private fun SideSection(title: String, items: List<SideItem>) {
    val colors = MaterialTheme.colorScheme
    Text(
        title.uppercase(),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 28.dp, top = 14.dp, bottom = 6.dp),
    )
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.6f)),
    ) {
        items.forEachIndexed { i, item ->
            if (i > 0) {
                Box(
                    Modifier.padding(start = 64.dp, end = 16.dp).fillMaxWidth().height(1.dp)
                        .background(colors.onSurface.copy(alpha = 0.07f)),
                )
            }
            Row(
                Modifier.fillMaxWidth().clickable(onClick = item.onClick).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(colors.onSurface.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(item.icon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(14.dp))
                Text(item.label, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (item.badge != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(colors.onSurface.copy(alpha = 0.10f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) { Text(item.badge, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant) }
                    Spacer(Modifier.width(6.dp))
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Artists the user follows (opened from the sidebar). Tap a row for the artist page, tap "Following" to unfollow. */
@Composable
fun FollowingScreen(onBack: () -> Unit, goArtist: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val list = Cloud.following.values.reversed()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Following", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        if (list.isEmpty()) {
            Text(
                "You are not following anyone yet. Tap Follow on an artist page.",
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp)) {
                itemsIndexed(list, key = { _, a -> a.id }) { _, a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { goArtist(a.name) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(56.dp).clip(CircleShape).background(colors.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (a.image.isNotBlank()) {
                                AsyncImage(
                                    model = a.image,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.Person, null, tint = colors.onPrimaryContainer)
                            }
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(a.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Artist", fontSize = 13.sp, color = colors.onSurfaceVariant)
                        }
                        OutlinedButton(
                            onClick = { Cloud.toggleFollow(a) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp),
                        ) { Text("Following", fontSize = 13.sp) }
                    }
                }
            }
        }
    }
}

fun comingSoon(ctx: Context, what: String) {
    Toast.makeText(ctx, "$what is coming soon", Toast.LENGTH_SHORT).show()
}

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val items = remember { Feed.history(ctx) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("History", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        if (items.isEmpty()) {
            Text(
                "Nothing played yet",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        } else {
            LazyColumn {
                itemsIndexed(items) { _, entry ->
                    Text(
                        entry,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 15.sp,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "Theme",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
        )
        listOf("light" to "Light", "dark" to "Dark", "system" to "System default").forEach { (id, label) ->
            Row(
                Modifier.fillMaxWidth().clickable { ThemePref.set(ctx, id) }.padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = ThemePref.mode == id, onClick = { ThemePref.set(ctx, id) })
                Text(label, fontSize = 16.sp)
            }
        }
    }
}
