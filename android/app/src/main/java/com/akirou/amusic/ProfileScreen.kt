package com.akirou.amusic

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SignOutPink = Color(0xFFF06AA8)

// blackish glass: dark translucent fill + thin light rim (shared by the buttons, the menu and the sheet)
private val GlassFill = Brush.linearGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.25f)))
private val GlassRim = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f)))

/**
 * Profile page (not scrollable): square DP below a solid status bar, Account / Security tabs,
 * sign out pinned to the footer. Display name is edited in a bottom sheet.
 * The photo is changed only from the "Change photo" menu item.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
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
        // ---- hero: square, not clickable (use the Change photo menu)
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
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
                    Brush.verticalGradient(0.6f to Color.Transparent, 1f to colors.background),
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
                        shape = RoundedCornerShape(18.dp),
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .background(GlassFill, RoundedCornerShape(18.dp))
                            .border(1.dp, GlassRim, RoundedCornerShape(18.dp)),
                    ) {
                        DropdownMenuItem(
                            text = { Text("Change photo", color = Color.White, fontSize = 14.sp) },
                            onClick = { menu = false; pick() },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp), // compact (default is 48dp)
                        )
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text(name, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!email.isNullOrBlank()) {
                    Text(email, fontSize = 15.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        // fixed height so nothing jumps when switching tabs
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
        Spacer(Modifier.weight(1f))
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
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        fun close(after: () -> Unit = {}) {
            scope.launch { sheetState.hide() }.invokeOnCompletion { editName = false; after() }
        }
        // open the keyboard together with the sheet
        LaunchedEffect(Unit) {
            delay(150)
            focus.requestFocus()
            keyboard?.show()
        }
        ModalBottomSheet(
            onDismissRequest = { editName = false },
            sheetState = sheetState,
            shape = sheetShape,
            containerColor = Color(0xFF0A0A0F).copy(alpha = 0.72f), // blackish glass
            scrimColor = Color.Black.copy(alpha = 0.25f),
            tonalElevation = 0.dp,
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.35f)) },
            modifier = Modifier.border(1.dp, GlassRim, sheetShape),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding()) {
                Text("Display name", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it },
                    singleLine = true,
                    placeholder = { Text("Your name") },
                    shape = CircleShape, // pill
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedContainerColor = Color.White.copy(alpha = 0.07f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.07f),
                        cursorColor = colors.primary,
                        focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                        unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    ),
                    modifier = Modifier.fillMaxWidth().height(56.dp).focusRequester(focus),
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { close() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("Cancel", color = Color.White) }
                    Button(
                        onClick = {
                            val n = field.text.trim()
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
                        enabled = field.text.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary, // lavender
                            contentColor = Color.White,
                            disabledContainerColor = colors.primary.copy(alpha = 0.35f),
                            disabledContentColor = Color.White.copy(alpha = 0.6f),
                        ),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("Save", color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun HeroButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    // blackish glass: dark translucent fill + light rim, so the icon stays readable on any photo
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(GlassFill)
            .border(1.dp, GlassRim, CircleShape)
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
