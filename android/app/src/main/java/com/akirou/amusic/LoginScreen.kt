package com.akirou.amusic

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Email
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt

private val LoginBg = Color(0xFF080A11)
private val PillDark = Color(0xFF28282B)
private val FieldBg = Color(0xFF1C1C1F)
private val Muted = Color(0xFF8E8E98)
private val Warm = Color(0xFFFFD9A8)
private val Ember = Color(0xFFB8672A)

private const val STEP_START = 0
private const val STEP_EMAIL = 1
private const val STEP_CODE = 2

/** A star: x and y as fractions of the screen, radius in dp, brightness. */
private class Star(val x: Float, val y: Float, val r: Float, val a: Float)

/** Lets the sunrise wait until the logo splash on top of it is gone. */
object Intro {
    var splashDone by mutableStateOf(false)
}

/**
 * Login page: Google, or an email address followed by the 6-digit code mailed to it.
 * The globe is a Blender render (tools/render_planet.py, made in CI); the sun is drawn behind it in code.
 * On the code step the camera moves in: the planet rises and turns, and the sun travels to the middle.
 */
@Composable
fun LoginScreen(
    initialEmail: String = "",
    loading: Boolean = false,
    error: String? = null,
    onCode: (email: String, code: String) -> Unit = { _, _ -> },
    onGoogle: () -> Unit = {},
    onTerms: () -> Unit = {},
    onPrivacy: () -> Unit = {},
    onBack: () -> Unit = {},
    firstLaunch: Boolean = false,
    /** Set for the opening animation of a signed-in user: no buttons, called when the sunrise is over. */
    onIntroEnd: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(STEP_START) }
    var email by remember { mutableStateOf(initialEmail) }
    var code by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableStateOf(0) }
    var googleClicked by remember { mutableStateOf(false) }
    // a wrong-code message goes away as soon as the code is edited, and can show again after the next try
    var hideError by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) {
            hideError = false
        } else {
            googleClicked = false
        }
    }
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait-- } }

    val planet = remember {
        val id = ctx.resources.getIdentifier("login_globe", "drawable", ctx.packageName)
        if (id != 0) BitmapFactory.decodeResource(ctx.resources, id)?.asImageBitmap() else null
    }

    fun back() {
        sendError = null
        when (step) {
            STEP_CODE -> { code = ""; step = STEP_EMAIL }
            STEP_EMAIL -> step = STEP_START
            else -> onBack()
        }
    }
    BackHandler { back() }

    fun send() {
        if (sending || loading) return
        val address = email.trim()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
            sendError = "Enter a valid email address"
            return
        }
        sending = true
        sendError = null
        scope.launch {
            try {
                Auth.sendCode(address)
                code = ""
                wait = 60
                step = STEP_CODE
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                sendError = Auth.message(e)
            } finally {
                sending = false
            }
        }
    }

    fun verify() {
        if (loading || code.length != 6) return
        focus.clearFocus()
        onCode(email.trim(), code)
    }

    // opening sunrise: the sun sits on the horizon and only its light grows, 0 = dark, 1 = full
    val rise = remember { Animatable(0f) }
    val splashDone = Intro.splashDone
    // plays once each time the page is opened; minimizing and coming back does not restart it
    LaunchedEffect(splashDone) {
        if (!splashDone) return@LaunchedEffect
        rise.snapTo(0f)
        delay(250)
        rise.animateTo(1f, tween(if (onIntroEnd == null) 3600 else 2600, easing = FastOutSlowInEasing))
        if (onIntroEnd != null) {
            delay(400)
            onIntroEnd()
        }
    }
    // camera move for the code step
    val camera = remember { Animatable(0f) }
    LaunchedEffect(step == STEP_CODE) {
        camera.animateTo(if (step == STEP_CODE) 1f else 0f, tween(1800, easing = CubicBezierEasing(0.65f, 0f, 0.2f, 1f)))
    }

    // on the email step the keyboard is up: the horizon moves to the middle of the space above the form
    val emailShift by androidx.compose.animation.core.animateFloatAsState(
        if (step == STEP_EMAIL) 1f else 0f, tween(700), label = "emailShift",
    )

    val stars = remember {
        val rnd = kotlin.random.Random(11)
        List(120) { Star(rnd.nextFloat(), rnd.nextFloat() * 0.36f, 0.35f + rnd.nextFloat() * 0.9f, 0.25f + rnd.nextFloat() * 0.65f) }
    }
    // the galaxy: a diagonal band in the upper right, dense in the middle and thinning outwards
    val galaxy = remember {
        val rnd = java.util.Random(5)
        List(950) {
            val along = rnd.nextFloat()
            val off = rnd.nextGaussian().toFloat() * 0.055f
            Star(
                0.42f + 0.60f * along + off * 0.7f,
                0.25f - 0.25f * along + off * 0.35f,
                0.2f + rnd.nextFloat() * rnd.nextFloat() * 0.9f,
                0.15f + rnd.nextFloat() * 0.6f,
            )
        }
    }
    // soft clouds of the band: x = position along it, y = sideways shift, r = size, a = kind (0 blue, 1 violet, 2 warm core, 3 dark dust)
    val nebula = remember {
        val rnd = java.util.Random(23)
        val haze = List(30) { Star(rnd.nextFloat(), rnd.nextGaussian().toFloat() * 0.035f, 0.07f + rnd.nextFloat() * 0.09f, (it % 2).toFloat()) }
        // warm knots stay in the middle of the band, well away from the sun
        val core = List(12) { Star(0.32f + rnd.nextFloat() * 0.34f, rnd.nextGaussian().toFloat() * 0.022f, 0.025f + rnd.nextFloat() * 0.04f, 2f) }
        val dust = List(16) { Star(0.22f + rnd.nextFloat() * 0.70f, 0.008f + rnd.nextGaussian().toFloat() * 0.012f, 0.018f + rnd.nextFloat() * 0.03f, 3f) }
        haze + core + dust
    }
    // no endless pulse: it redrew the whole sky on every frame
    val pulse = 0.92f

    Box(
        Modifier
            .fillMaxSize()
            .background(LoginBg)
            // a tap skips the opening animation, and nothing underneath gets touched
            .then(
                if (onIntroEnd != null) {
                    Modifier.clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { onIntroEnd() }
                } else {
                    Modifier
                },
            ),
    ) {
        // the sky has its own cached layer, so buttons, typing and the cursor never repaint it
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawBehind {
                val w = size.width
                val h = size.height
                val dp = 1.dp.toPx()
                val p = camera.value
                val t = rise.value
                val zoom = 1f + 0.45f * p
                val top = (0.31f - 0.10f * emailShift - 0.075f * p) * h
                val radius = 1.7f * w * zoom
                val center = Offset(0.5f * w, top + radius)
                val sx = (0.72f - 0.22f * p) * w
                val horizon = center.y - sqrt(radius * radius - (sx - center.x) * (sx - center.x))
                val sun = Offset(sx, horizon - 1f * dp)
                // first a sharp point on the edge, then the corona, then the wide sky glow
                val spark = (t * 2.5f).coerceAtMost(1f)
                val wide = t * t
                // everything inside this circle is solid ground
                val limb = Path().apply { addOval(Rect(center, radius - 1f * dp)) }

                fun glow(color: Color, peak: Float, r: Float, at: Offset = sun, blend: BlendMode = BlendMode.SrcOver) {
                    val stops = Array(13) { i ->
                        val f = i / 12f
                        f to color.copy(alpha = if (i == 12) 0f else (peak * kotlin.math.exp(-7f * f * f)).coerceIn(0f, 1f))
                    }
                    drawCircle(Brush.radialGradient(*stops, center = at, radius = r), radius = r, center = at, blendMode = blend)
                }

                drawRect(Brush.verticalGradient(listOf(Color(0xFF04050B), LoginBg)))
                nebula.forEach { n ->
                    val at = Offset((0.45f + 0.55f * n.x + n.y) * w, (0.24f - 0.23f * n.x + n.y * 0.5f - 0.04f * p) * h)
                    val tint = when (n.a.toInt()) {
                        0 -> Color(0xFF4A66B8)
                        1 -> Color(0xFF7A62AE)
                        2 -> Color(0xFFE0A877)
                        else -> Color(0xFF05050C)
                    }
                    // the lower end of the band thins out, so nothing muddy hangs beside the sun
                    val fade = ((n.x - 0.08f) * 2.5f).coerceIn(0f, 1f)
                    val strength = when (n.a.toInt()) {
                        2 -> 0.26f
                        3 -> 0.55f
                        else -> 0.17f
                    }
                    val r = n.r * w
                    drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = strength * fade), Color.Transparent), center = at, radius = r), r, at)
                }
                galaxy.forEachIndexed { i, s ->
                    val along = (s.x - 0.42f) / 0.60f
                    val tint = when {
                        i % 4 == 0 && along > 0.25f && along < 0.7f -> Color(0xFFFFD2A0)
                        i % 3 == 0 -> Color(0xFFA9BEFF)
                        i % 7 == 0 -> Color(0xFFD3B4FF)
                        else -> Color(0xFFF1EDF8)
                    }
                    val fade = (0.25f + along * 2f).coerceIn(0.15f, 1f)
                    drawCircle(tint.copy(alpha = (s.a * fade).coerceIn(0f, 1f)), s.r * dp, Offset(s.x * w, (s.y - 0.04f * p) * h))
                }
                // one shooting star, fading towards its tail
                val head = Offset(0.13f * w, 0.155f * h)
                val tail = Offset(0.34f * w, 0.102f * h)
                drawLine(Brush.linearGradient(listOf(Color(0xFFFFF4E2), Color.Transparent), head, tail), head, tail, 2.8f * dp, StrokeCap.Round)
                drawCircle(Color.White, 1.8f * dp, head)
                stars.forEach { s ->
                    drawCircle(Color.White.copy(alpha = s.a), s.r * dp, Offset(s.x * w, (s.y - 0.04f * p * s.r) * h))
                }
                // everything here is behind the planet
                // a soft dome around the sun, then a flat band of light that follows the horizon
                glow(Color(0xFFB8481C), 0.14f * pulse * wide, (0.20f + 0.35f * t) * w)
                glow(Color(0xFFFF8A2A), 0.22f * pulse * wide, (0.10f + 0.23f * t) * w)
                glow(Color(0xFFFFD36B), 0.32f * pulse * t, (0.05f + 0.15f * t) * w)

                // opaque body under the picture, so no sky or glow shows through the planet
                drawCircle(Color(0xFF100C0A), radius = radius - 1f * dp, center = center)
                if (planet != null) {
                    // render: 1.5w wide, horizon 60/1080 w below its top edge
                    val iw = 1.5f * w * zoom
                    val ih = iw * 1200f / 1620f
                    rotate(-9f * p, pivot = center) {
                        drawImage(
                            planet,
                            dstOffset = IntOffset((center.x - iw / 2f).toInt(), (top - w * zoom * 60f / 1080f).toInt()),
                            dstSize = IntSize(iw.toInt(), ih.toInt()),
                        )
                    }
                }

                // rim light: many faint arcs in small width steps look soft and cost far less than a blur
                val rim = Brush.radialGradient(
                    0f to Color(0xFFFFF1C8),
                    0.3f to Color(0xFFFFC257).copy(alpha = 0.85f),
                    0.65f to Color(0xFFE8782C).copy(alpha = 0.55f),
                    1f to Color(0xFFA8522A).copy(alpha = 0.3f),
                    center = sun, radius = (0.12f + 0.98f * t) * w,
                )
                // many fine steps so the edge glows smoothly, without visible stripes
                val steps = 28
                repeat(steps) { i ->
                    val f = i / (steps - 1f)
                    val wd = 1.5f + 24f * (1f - f) * (1f - f)
                    val a = if (i == steps - 1) 0.9f else 0.01f + 0.13f * f * f * f * f
                    drawArc(
                        rim, startAngle = 245f, sweepAngle = 50f, useCenter = false,
                        topLeft = Offset(center.x - radius, center.y - radius),
                        size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                        alpha = a * t, style = Stroke(wd * dp),
                    )
                }
                // a little light scatters onto the ground, the sun itself never paints over the planet
                glow(Color(0xFFD9601E), 0.13f * pulse * wide, 0.42f * w, blend = BlendMode.Screen)
                glow(Color(0xFFFF9A33), 0.18f * pulse * t, 0.20f * w, blend = BlendMode.Screen)
                clipPath(limb, ClipOp.Difference) {
                    glow(Color(0xFFFFD873), 0.70f * spark, (30f + 80f * t) * dp, blend = BlendMode.Screen)
                    glow(Color(0xFFFFF6DC), 1.0f * spark, (10f + 38f * t) * dp, blend = BlendMode.Screen)
                }
                // the small bloom a camera sees where the light breaks over the edge
                glow(Color(0xFFFFF1C8), 0.9f * spark, (8f + 22f * t) * dp, blend = BlendMode.Screen)
                // fade to the page colour so the buttons sit on calm black
                drawRect(Brush.verticalGradient(0.34f to Color.Transparent, 0.70f to LoginBg, startY = 0f, endY = h))
                },
        )
        // no back arrow on the first screen at first launch: login is required
        if (!firstLaunch || step != STEP_START) {
            IconButton(
                onClick = { back() },
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 8.dp, top = 8.dp),
            ) { Icon(Icons.Rounded.ChevronLeft, "Back", tint = Color.White) }
        }

        val logoGap by animateDpAsState(if (step == STEP_START) 128.dp else 20.dp, tween(700), label = "logoGap")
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
            Spacer(Modifier.height(14.dp))
            Text("MUSIC FOR EVERY MOOD", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, letterSpacing = 5.sp, maxLines = 1)
            Spacer(Modifier.height(logoGap))

            // email and code errors sit under their own input; only the first page needs one up here
            val shown = if (step == STEP_START) sendError ?: error else null
            if (!shown.isNullOrBlank()) {
                Text(shown, color = Color(0xFFFF6B7A), fontSize = 13.sp, modifier = Modifier.padding(bottom = 12.dp), textAlign = TextAlign.Center)
            }

            if (onIntroEnd == null) AnimatedContent(
                step,
                transitionSpec = {
                    (fadeIn(tween(320, delayMillis = 90)) + slideInVertically(tween(420)) { it / 8 }) togetherWith fadeOut(tween(90))
                },
                modifier = Modifier.animateContentSize(),
                label = "loginStep",
            ) { s ->
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (s) {
                        STEP_START -> {
                            Box {
                                LoginPill("Continue with Google", Color.White, Color.Black, enabled = !loading, leading = {
                                    Image(painterResource(R.drawable.g_logo), null, Modifier.size(20.dp))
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
                            LoginPill("Continue with email", PillDark, Color.White, enabled = !loading) { step = STEP_EMAIL }
                        }
                        STEP_EMAIL -> {
                            EmailField(email, sendError != null, { email = it; sendError = null }) { send() }
                            InlineError(sendError)
                            LoginPill("Done", Color.White, Color.Black, enabled = !sending, loading = sending) { send() }
                        }
                        else -> {
                            Text(
                                "Enter the code sent to\n${email.trim()}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 15.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            val codeError = sendError ?: error.takeIf { !hideError }
                            CodeField(code, codeError != null) {
                                code = it
                                hideError = true
                                sendError = null
                                if (it.length == 6) verify()
                            }
                            InlineError(codeError)
                            Spacer(Modifier.height(6.dp))
                            LoginPill("Log in", Color.White, Color.Black, enabled = !loading && code.length == 6, loading = loading) { verify() }
                            Text(
                                if (wait > 0) "Resend code in ${wait}s" else "Resend code",
                                color = if (wait > 0) Muted else Color.White,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(top = 6.dp).dimClickable(enabled = wait == 0 && !sending && !loading) { send() },
                            )
                        }
                    }
                }
            }

            // only on the first step: with the keyboard up the button sits right above it
            if (onIntroEnd != null) {
                Spacer(Modifier.height(230.dp))
            } else if (step == STEP_START) {
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    LegalLink(Icons.Outlined.GppGood, "Privacy policy", onPrivacy)
                    Box(Modifier.width(1.dp).height(16.dp).background(Color.White.copy(alpha = 0.18f)))
                    LegalLink(Icons.Outlined.Description, "Terms of service", onTerms)
                }
                Spacer(Modifier.height(40.dp))
            } else {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun LegalLink(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.dimClickable { onClick() }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = Muted, modifier = Modifier.size(18.dp))
        Text(label, color = Muted, fontSize = 13.sp)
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
private fun EmailField(value: String, isError: Boolean, onChange: (String) -> Unit, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(200); runCatching { focus.requestFocus() } }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        shape = RoundedCornerShape(27.dp),
        singleLine = true,
        isError = isError,
        placeholder = { Text("Enter email") },
        // the icon keeps the text clear of the rounded edge
        leadingIcon = { Icon(Icons.Outlined.Email, null, tint = Muted, modifier = Modifier.padding(start = 8.dp).size(20.dp)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = FieldBg,
            unfocusedContainerColor = FieldBg,
            focusedBorderColor = Color.White.copy(alpha = 0.5f),
            unfocusedBorderColor = Color.Transparent,
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = Color.White,
            errorContainerColor = FieldBg,
            errorBorderColor = ErrorRed,
            errorTextColor = Color.White,
            errorCursorColor = ErrorRed,
            errorPlaceholderColor = Muted,
            focusedPlaceholderColor = Muted,
            unfocusedPlaceholderColor = Muted,
        ),
    )
}

/** Six boxes over one hidden text field, so paste and keyboard autofill work. */
@Composable
private fun CodeField(value: String, isError: Boolean, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(900); runCatching { focus.requestFocus() } }
    BasicTextField(
        value = value,
        onValueChange = { new ->
            val digits = new.filter { it.isDigit() }.take(6)
            if (digits != value) onChange(digits)
        },
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        decorationBox = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(6) { i ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(FieldBg)
                            .border(
                                1.dp,
                                if (isError) ErrorRed else if (i == value.length) Warm.copy(alpha = 0.7f) else Color.Transparent,
                                RoundedCornerShape(16.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(value.getOrNull(i)?.toString().orEmpty(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
    )
}
