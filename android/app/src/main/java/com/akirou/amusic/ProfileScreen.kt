package com.akirou.amusic

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private val SignOutPink = Color(0xFFF06AA8)

/**
 * Profile page (not scrollable): DP hero below a solid status bar, Account / Security tabs,
 * sign out pinned to the footer. Display name is edited in a bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(onBack: () -> Unit, onSignedOut: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val busy = AccountPref.uploading
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    val photo = AccountPref.photo
    val name = AccountPref.name ?: ""
    val email = remember { Auth.email() }

    var pending by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !busy) pending = uri
    }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        // ---- hero (takes whatever height is left, so the page never needs to scroll)
        Box(Modifier.fillMaxWidth().weight(1f).clickable(enabled = !busy) { pick() }) {
            if (photo != null) {
                AsyncImage(
                    model = Auth.dpUrl(photo, 1024),
                    contentDescription = "Profile picture",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF4B3A7C), Color(0xFFA67DF3)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Person, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(96.dp))
                }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to colors.background),
                ),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeroButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Profile",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    style = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 8f)),
                )
                Spacer(Modifier.weight(1f))
                Box {
                    HeroButton(Icons.Rounded.MoreVert, "More") { menu = true }
                    DropdownMenu(
                        expanded = menu,
                        onDismissRequest = { menu = false },
                        shape = RoundedCornerShape(20.dp),
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        // glass: same frosted fill + light rim as the hero buttons
                        modifier = Modifier
                            .background(
                                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.10f))),
                                RoundedCornerShape(20.dp),
                            )
                            .border(
                                1.dp,
                                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.08f))),
                                RoundedCornerShape(20.dp),
                            ),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Change photo",
                                    color = Color.White,
                                    style = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 6f)),
                                )
                            },
                            onClick = { menu = false; pick() },
                        )
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text(name, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!email.isNullOrBlank()) {
                    Text(email, fontSize = 16.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // ---- tabs
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(30.dp))
                .background(colors.surfaceVariant.copy(alpha = 0.5f))
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(30.dp))
                .padding(6.dp),
        ) {
            listOf("Account" to Icons.Rounded.Person, "Security" to Icons.Rounded.Settings).forEachIndexed { i, (label, icon) ->
                val sel = tab == i
                Row(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(if (sel) colors.primaryContainer else Color.Transparent)
                        .clickable { tab = i },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, tint = if (sel) colors.onPrimaryContainer else colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        label,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sel) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        // fixed height so the hero does not jump when switching tabs
        Box(Modifier.fillMaxWidth().height(152.dp)) {
        if (tab == 0) {
            InfoCard {
                InfoRow(Icons.Rounded.Person, "Display Name", name) { draft = name; editName = true }
            }
        } else {
            InfoCard {
                InfoRow(Icons.Rounded.Lock, "Sign-in method", Auth.signInMethod(), chevron = false) {}
                HorizontalDivider(Modifier.padding(start = 66.dp), color = colors.outlineVariant)
                InfoRow(Icons.Rounded.Lock, "Reset Password", null) {
                    val addr = email
                    if (addr.isNullOrBlank() || !Auth.usesPassword()) {
                        Toast.makeText(ctx, "This account signs in with Google, no password to reset", Toast.LENGTH_LONG).show()
                    } else {
                        scope.launch {
                            try {
                                Auth.sendReset(addr)
                                Toast.makeText(ctx, "Reset link sent to $addr", Toast.LENGTH_LONG).show()
                            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Toast.makeText(ctx, Auth.message(e) ?: "Could not send reset link", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
        }
        }

        // ---- sign out (footer)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .border(1.5.dp, SignOutPink, RoundedCornerShape(28.dp))
                .clickable {
                    Auth.signOut()
                    AccountPref.set(ctx, null)
                    AccountPref.savePhoto(ctx, null)
                    onSignedOut()
                },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, null, tint = SignOutPink, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Text("Sign out", color = SignOutPink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
    }
    pending?.let { u ->
        PhotoAdjuster(
            uri = u,
            onCancel = { pending = null },
            onDone = { bytes -> pending = null; AccountPref.changePhoto(ctx, bytes) },
        )
    }
    }

    if (editName) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        fun close(after: () -> Unit = {}) {
            scope.launch { sheetState.hide() }.invokeOnCompletion { editName = false; after() }
        }
        ModalBottomSheet(onDismissRequest = { editName = false }, sheetState = sheetState) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding()) {
                Text("Display name", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { close() }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Cancel") }
                    Button(
                        onClick = {
                            val n = draft.trim()
                            close {
                                if (n.isNotEmpty() && n != name) {
                                    scope.launch {
                                        try {
                                            Auth.updateName(n)
                                            AccountPref.set(ctx, Auth.currentName())
                                        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Toast.makeText(ctx, e.message ?: "Could not save name", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }
                        },
                        enabled = draft.trim().isNotEmpty(),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("Save") }
                }
            }
        }
    }
}

@Composable
private fun HeroButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    // glassy: frosted translucent fill + soft light rim
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.10f))))
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.08f))), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Color.White) }
}

@Composable
private fun InfoCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.4f))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(22.dp)),
        content = content,
    )
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, sub: String?, chevron: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (sub != null) {
                Text(sub, fontSize = 14.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (chevron) Icon(Icons.Rounded.ChevronRight, null, tint = colors.onSurfaceVariant)
    }
}
