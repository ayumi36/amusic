package com.akirou.amusic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LoginBg = Color(0xFF000000)
private val FieldBg = Color(0xFF141416)
private val FieldBorder = Color(0xFF2A2A2F)
private val Muted = Color(0xFF8E8E98)
private val Violet = Color(0xFFA67DF3)
private val Blue = Color(0xFF8B62E0)

/**
 * Login page (UI only). Auth is wired in through the callbacks.
 * Put the logo at android/app/src/main/res/drawable/amusic_logo.(png|webp); until it exists a music note is shown.
 */
@Composable
fun LoginScreen(
    loading: Boolean = false,
    error: String? = null,
    onLogin: (email: String, password: String) -> Unit = { _, _ -> },
    onSignUp: (email: String, password: String) -> Unit = { _, _ -> },
    onGoogle: () -> Unit = {},
    onForgot: (email: String) -> Unit = {},
    onTerms: () -> Unit = {},
    onPrivacy: () -> Unit = {},
    onBack: () -> Unit = {},
    onSkip: (() -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var signUp by remember { mutableStateOf(false) }
    val logoRes = remember { ctx.resources.getIdentifier("amusic_icon", "drawable", ctx.packageName) }

    fun submit() {
        if (loading) return
        focus.clearFocus()
        if (signUp) onSignUp(email.trim(), password) else onLogin(email.trim(), password)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(LoginBg)
            .drawBehind {
                val w = size.width
                val h = size.height
                fun blob(color: Color, center: Offset, r: Float, a: Float) = drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = a), color.copy(alpha = a * 0.35f)), center, r),
                    radius = r,
                    center = center,
                )
                // top-left
                blob(Violet, Offset(-0.05f * w, -0.04f * w), 0.62f * w, 0.5f)
                blob(Blue, Offset(0.22f * w, -0.16f * w), 0.42f * w, 0.32f)
                // bottom-right
                blob(Blue, Offset(1.04f * w, h + 0.02f * w), 0.58f * w, 0.5f)
                blob(Violet, Offset(0.8f * w, h + 0.12f * w), 0.38f * w, 0.32f)
            },
    ) {
        if (onSkip == null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 8.dp, top = 8.dp),
            ) { Icon(Icons.Rounded.ChevronLeft, "Back", tint = Color.White) }
        } else {
            Text(
                "Skip for now",
                color = Muted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 12.dp, top = 12.dp)
                    .clip(RoundedCornerShape(50))
                    .dimClickable(enabled = !loading) { onSkip() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (logoRes != 0) {
                Image(painterResource(logoRes), null, Modifier.size(64.dp))
            } else {
                Box(Modifier.size(64.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Violet, Blue))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(34.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Amusic", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)

            Spacer(Modifier.height(48.dp))
            Text(if (signUp) "Create Account" else "Welcome Back!", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)

            Spacer(Modifier.height(28.dp))
            LoginField(
                value = email,
                onChange = { email = it },
                placeholder = "Email Address",
                icon = { Icon(Icons.Rounded.Email, null) },
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            )
            Spacer(Modifier.height(14.dp))
            LoginField(
                value = password,
                onChange = { password = it },
                placeholder = "Password",
                icon = { Icon(Icons.Rounded.Lock, null) },
                trailing = {
                    IconButton(onClick = { showPass = !showPass }) {
                        Icon(if (showPass) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, "Show password")
                    }
                },
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
                visual = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                onDone = { submit() },
            )
            if (!signUp) {
                Text(
                    "Forgot password?",
                    color = Violet,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(top = 10.dp, end = 8.dp)
                        .dimClickable(enabled = !loading) { onForgot(email.trim()) },
                )
            }
            if (!error.isNullOrBlank()) {
                Text(error, color = Color(0xFFFF6B7A), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp), textAlign = TextAlign.Center)
            }

            Spacer(Modifier.height(22.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.horizontalGradient(listOf(Violet, Blue)))
                    .clickable(enabled = !loading) { submit() },
                contentAlignment = Alignment.Center,
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
                else Text(if (signUp) "Sign Up" else "Login", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(1.dp).background(FieldBorder))
                Text("or", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp))
                Box(Modifier.weight(1f).height(1.dp).background(FieldBorder))
            }

            Spacer(Modifier.height(24.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(FieldBg)
                    .border(1.dp, FieldBorder, RoundedCornerShape(28.dp))
                    .clickable(enabled = !loading) { onGoogle() },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    Text("G", color = Color(0xFF4285F4), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Text("Continue with Google", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(20.dp))
            Text(
                if (signUp) "Already have an account? Login" else "New here? Create account",
                color = Violet,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.dimClickable(enabled = !loading) { signUp = !signUp },
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("By continuing, you agree to our", color = Muted, fontSize = 13.sp)
            Row {
                Text("Terms of Service", color = Violet, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.dimClickable { onTerms() })
                Text(" and ", color = Muted, fontSize = 13.sp)
                Text("Privacy Policy", color = Violet, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.dimClickable { onPrivacy() })
            }
        }
    }
}

@Composable
private fun LoginField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    icon: @Composable () -> Unit,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    visual: VisualTransformation = VisualTransformation.None,
    onDone: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        singleLine = true,
        placeholder = { Text(placeholder) },
        leadingIcon = icon,
        trailingIcon = trailing,
        visualTransformation = visual,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = FieldBg,
            unfocusedContainerColor = FieldBg,
            focusedBorderColor = Violet,
            unfocusedBorderColor = FieldBorder,
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = Violet,
            focusedPlaceholderColor = Muted,
            unfocusedPlaceholderColor = Muted,
            focusedLeadingIconColor = Muted,
            unfocusedLeadingIconColor = Muted,
            focusedTrailingIconColor = Muted,
            unfocusedTrailingIconColor = Muted,
        ),
    )
}
