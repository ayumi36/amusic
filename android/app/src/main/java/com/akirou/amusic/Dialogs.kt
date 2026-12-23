package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The one dialog card used everywhere instead of the stock AlertDialog: same solid glass surface as the
 * bottom bar, a round icon badge, a title with an optional hint line, then the content and two buttons.
 */
@Composable
internal fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    hint: String? = null,
    confirmEnabled: Boolean = true,
    confirmColor: Color? = null,
    dismissText: String = "Cancel",
    dismissEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val dark = isDarkUi()
    val accent = confirmColor ?: colors.primary
    Dialog(
        onDismissRequest = { if (dismissEnabled) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = dismissEnabled,
            dismissOnClickOutside = dismissEnabled,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            modifier
                .popIn()
                .padding(horizontal = 24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(if (dark) Color.Black else Color.White)
                .border(1.dp, colors.onSurface.copy(alpha = 0.14f), RoundedCornerShape(28.dp))
                .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFFE6E6EE)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, tint = colors.primary, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.size(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                    if (!hint.isNullOrBlank()) {
                        Text(hint, fontSize = 13.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            content()
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .rippleClickable(enabled = dismissEnabled, onClick = onDismiss)
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) {
                    Text(
                        dismissText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface.copy(alpha = if (dismissEnabled) 0.85f else 0.35f),
                    )
                }
                Spacer(Modifier.size(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = if (confirmEnabled) 1f else 0.30f))
                        .popClickable(enabled = confirmEnabled, onClick = onConfirm)
                        .padding(horizontal = 22.dp, vertical = 11.dp),
                ) {
                    Text(
                        confirmText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (confirmColor != null) Color.White else colors.onPrimary,
                    )
                }
            }
        }
    }
}

/**
 * The one text input used inside dialogs: a rounded field with an optional leading icon, a Paste button while
 * it is empty and a clear button once it has text. The border lights up while it has focus.
 */
@Composable
internal fun AppTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    autoFocus: Boolean = false,
    showPaste: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    onDone: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val shape = RoundedCornerShape(18.dp)
    val rim = if (focused) colors.primary.copy(alpha = 0.85f) else colors.onSurface.copy(alpha = 0.12f)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        singleLine = true,
        textStyle = TextStyle(color = colors.onSurface, fontSize = 15.sp),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused },
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.onSurface.copy(alpha = if (enabled) 0.07f else 0.04f))
                    .border(1.dp, rim, shape)
                    .padding(start = 14.dp, end = 6.dp)
                    .height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leadingIcon != null) {
                    Icon(leadingIcon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(10.dp))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, fontSize = 15.sp, color = colors.onSurfaceVariant.copy(alpha = 0.8f), maxLines = 1)
                    }
                    inner()
                }
                if (enabled && value.isNotEmpty()) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).popClickable { onChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "Clear", tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                } else if (enabled && showPaste) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .rippleClickable { clipboard.getText()?.text?.let { onChange(it.trim()) } }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text("Paste", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                    }
                }
            }
        },
    )
}
