package com.akirou.amusic

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.sqrt

private val LoginBg = Color(0xFF0A090B)
private val PillDark = Color(0xFF28282B)
private val FieldBg = Color(0xFF1C1C1F)
private val Muted = Color(0xFF8E8E98)
private val Warm = Color(0xFFFFD9A8)

/** A star: x and y as fractions of the screen, radius in dp, brightness. */
private class Star(val x: Float, val y: Float, val r: Float, val a: Float)

/**
 * Login page (UI only). Auth is wired in through the callbacks.
 * The planet is drawn in code: a dark globe with a warm rim of light, a glow and a flare where the sun comes up, and stars.
 * First screen: Google and email buttons. "Continue with email" opens the email and password form.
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
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var signUp by remember { mutableStateOf(false) }
    var emailMode by remember { mutableStateOf(false) }
    // optional Blender render (res/drawable-nodpi/login_planet.webp); the code-drawn globe is used without it
    val planet = remember {
        val id = ctx.resources.getIdentifier("login_planet", "drawable", ctx.packageName)
        if (id != 0) BitmapFactory.decodeResource(ctx.resources, id)?.asImageBitmap() else null
    }
    BackHandler { if (emailMode) emailMode = false else onBack() }
    // opening sunrise: 0 = sun hidden behind the planet, 1 = up on the horizon
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(250)
        rise.animateTo(1f, tween(2400, easing = FastOutSlowInEasing))
    }
    var googleClicked by remember { mutableStateOf(false) }
    LaunchedEffect(loading) { if (!loading) googleClicked = false }

    fun submit() {
        if (loading) return
        focus.clearFocus()
        if (signUp) onSignUp(email.trim(), password) else onLogin(email.trim(), password)
    }

    val stars = remember {
        val rnd = kotlin.random.Random(11)
        List(120) { Star(rnd.nextFloat(), rnd.nextFloat() * 0.36f, 0.35f + rnd.nextFloat() * 0.9f, 0.25f + rnd.nextFloat() * 0.65f) }
    }
    val pulse by rememberInfiniteTransition(label = "sun").animateFloat(
        0.6f, 1f,
        infiniteRepeatable(tween(3600), RepeatMode.Reverse),
        label = "sunPulse",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(LoginBg)
            .drawBehind {
                val w = size.width
                val h = size.height
                val dp = 1.dp.toPx()
                // planet: a huge circle whose top edge crosses the screen as a gentle arc
                val radius = 1.7f * w
                val cx = 0.5f * w
                val cy = 0.31f * h + radius
                val sx = 0.72f * w
                val sy = cy - sqrt(radius * radius - (sx - cx) * (sx - cx))
                val sun = Offset(sx, sy)

                drawRect(Brush.verticalGradient(listOf(Color(0xFF020203), Color(0xFF0B0A0C))))
                stars.forEach { s ->
                    drawCircle(Color.White.copy(alpha = s.a), s.r * dp, Offset(s.x * w, s.y * h))
                }
                // soft round glow with a bell-shaped falloff, so it has no visible edge or rings
                val t = rise.value
                val sunNow = Offset(sx, sy + (1f - t) * 90f * dp)
                fun glow(color: Color, peak: Float, r: Float) {
                    val stops = Array(13) { i ->
                        val f = i / 12f
                        f to color.copy(alpha = if (i == 12) 0f else (peak * kotlin.math.exp(-7f * f * f)).coerceIn(0f, 1f))
                    }
                    drawCircle(Brush.radialGradient(*stops, center = sunNow, radius = r), radius = r, center = sunNow)
                }
                // atmosphere glow around the sun, breathing
                glow(Color(0xFFB8672A), 0.55f * pulse * t, 1.25f * w)
                glow(Warm, 0.55f * pulse * t, 0.65f * w)
                if (planet != null) {
                    // the render is 1080x900 with the top of the horizon 220 px down
                    // fade the top of the render in, otherwise its own glow ends in a straight edge
                    val top = 0.31f * h - w * 220f / 1080f
                    val ih = w * 900f / 1080f
                    drawIntoCanvas { canvas ->
                        canvas.saveLayer(Rect(0f, top, w, top + ih), Paint())
                        drawImage(planet, dstOffset = IntOffset(0, top.toInt()), dstSize = IntSize(w.toInt(), ih.toInt()))
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.Transparent, 0.5f to Color.Black.copy(alpha = 0.3f), 1f to Color.Black,
                                startY = top, endY = top + w * 215f / 1080f,
                            ),
                            topLeft = Offset(0f, top), size = Size(w, ih), blendMode = BlendMode.DstIn,
                        )
                        canvas.restore()
                    }
                } else {
                // the globe, brightest near the sun
                drawCircle(
                    Brush.radialGradient(
                        0f to Color(0xFF30231A), 0.4f to Color(0xFF14100D), 1f to Color(0xFF060506),
                        center = sun, radius = 1.4f * w,
                    ),
                    radius = radius, center = Offset(cx, cy),
                )
                // rim light: a few strokes, wide and faint to thin and bright
                listOf(12f to 0.10f, 6f to 0.16f, 3.2f to 0.30f, 1.4f to 1f).forEach { (wd, a) ->
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color(0xFFFFF3DC).copy(alpha = a),
                            0.35f to Color(0xFFE2A869).copy(alpha = a * 0.8f),
                            0.8f to Color(0xFF8A5A33).copy(alpha = a * 0.25f),
                            1f to Color.Transparent,
                            center = sun, radius = 0.95f * w,
                        ),
                        radius = radius, center = Offset(cx, cy), style = Stroke(wd * dp),
                    )
                }
                }
                // bloom over the horizon and the sun itself
                glow(Warm, 0.30f * pulse * t * t, 0.5f * w)
                // a short flare as the sun clears the horizon
                val flash = kotlin.math.sin(((t - 0.4f) / 0.6f).coerceIn(0f, 1f) * Math.PI.toFloat())
                glow(Color(0xFFFFE6C2), 0.5f * flash, 0.4f * w)
                // while rising, the planet hides the part of the sun below its edge
                val disc = Path().apply { addOval(Rect(Offset(cx, cy), radius)) }
                clipPath(disc, ClipOp.Difference) {
                    glow(Color(0xFFFFE6C2), 0.9f, 60f * dp)
                    glow(Color.White, 1f, 24f * dp)
                }
                val up = ((t - 0.7f) / 0.3f).coerceIn(0f, 1f)
                glow(Color(0xFFFFE6C2), 0.75f * up, 60f * dp)
                glow(Color.White, up, 20f * dp)
                // fade to the page colour so the buttons sit on calm black
                drawRect(
                    Brush.verticalGradient(
                        0.34f to Color.Transparent, 0.70f to LoginBg,
                        startY = 0f, endY = h,
                    ),
                )
            },
    ) {
        if (onSkip == null || emailMode) {
            IconButton(
                onClick = { if (emailMode) emailMode = false else onBack() },
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 8.dp, top = 8.dp),
            ) { Icon(Icons.Rounded.ChevronLeft, "Back", tint = Color.White) }
        } else {
            Text(
                "Skip for now",
                color = Color.White.copy(alpha = 0.7f),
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
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_stat_amusic), null, Modifier.size(36.dp))
                Spacer(Modifier.width(12.dp))
                Text("Amusic", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(if (emailMode) 40.dp else 160.dp))

            if (!error.isNullOrBlank()) {
                Text(error, color = Color(0xFFFF6B7A), fontSize = 13.sp, modifier = Modifier.padding(bottom = 12.dp), textAlign = TextAlign.Center)
            }

            Crossfade(emailMode, label = "loginMode") { inEmail ->
                if (!inEmail) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box {
                            LoginPill("Continue with Google", Color.White, Color.Black, enabled = !loading, leading = {
                                Image(painterResource(R.drawable.ic_google), null, Modifier.size(20.dp))
                            }) {
                                googleClicked = true
                                onGoogle()
                            }
                            if (loading && googleClicked) {
                                CircularProgressIndicator(
                                    Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).size(20.dp),
                                    color = Color.Black,
                                    strokeWidth = 3.dp,
                                )
                            }
                        }
                        LoginPill("Continue with email", PillDark, Color.White, enabled = !loading) { emailMode = true }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LoginField(
                            value = email,
                            onChange = { email = it },
                            placeholder = "Email address",
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        )
                        Spacer(Modifier.height(10.dp))
                        LoginField(
                            value = password,
                            onChange = { password = it },
                            placeholder = "Password",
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
                                color = Muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .padding(top = 10.dp, end = 8.dp)
                                    .dimClickable(enabled = !loading) { onForgot(email.trim()) },
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        LoginPill(if (signUp) "Create account" else "Log in", Color.White, Color.Black, enabled = !loading, loading = loading) { submit() }
                        Text(
                            if (signUp) "Already have an account? Log in" else "New here? Create account",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 16.dp).dimClickable(enabled = !loading) { signUp = !signUp },
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Text("Privacy policy", color = Muted, fontSize = 13.sp, modifier = Modifier.dimClickable { onPrivacy() })
                Text("Terms of service", color = Muted, fontSize = 13.sp, modifier = Modifier.dimClickable { onTerms() })
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun LoginPill(
    label: String,
    bg: Color,
    fg: Color,
    enabled: Boolean = true,
    loading: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(27.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            DotsLoader(color = fg)
        } else {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(10.dp))
            }
            Text(label, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun LoginField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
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
        shape = RoundedCornerShape(27.dp),
        singleLine = true,
        placeholder = { Text(placeholder) },
        trailingIcon = trailing,
        visualTransformation = visual,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = FieldBg,
            unfocusedContainerColor = FieldBg,
            focusedBorderColor = Color.White.copy(alpha = 0.5f),
            unfocusedBorderColor = Color.Transparent,
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = Color.White,
            focusedPlaceholderColor = Muted,
            unfocusedPlaceholderColor = Muted,
            focusedTrailingIconColor = Muted,
            unfocusedTrailingIconColor = Muted,
        ),
    )
}
