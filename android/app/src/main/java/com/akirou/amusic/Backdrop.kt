package com.akirou.amusic

import android.annotation.SuppressLint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import java.util.Calendar

// ---------------------------------------------------------------------------------------------
// Real glass: the screen content is recorded into a GraphicsLayer (the "backdrop"). A glass surface
// draws that layer again, under itself, through a blur and (Android 13+) an AGSL lens shader that
// bends the content near the rim like Apple's Liquid Glass.
//   Android 13+  : blur + refraction + chromatic edge
//   Android 12   : blur only
//   Android 10-11: the plain translucent glass from Glass.kt
// Only the small glass areas are blurred (nav, mini player), so it stays cheap.
// ---------------------------------------------------------------------------------------------

class BackdropState(val layer: GraphicsLayer) {
    /** Where the recorded content starts, in window coordinates. */
    var origin by mutableStateOf(Offset.Zero)
}

val LocalBackdrop = compositionLocalOf<BackdropState?> { null }

/** Height of the floating bottom nav (bar + gap + system nav bar). Scrolling pages add it to their bottom padding. */
val LocalNavInset = compositionLocalOf { 0.dp }

@Composable
fun rememberBackdropState(): BackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropState(layer) }
}

/** Marks the content that glass surfaces should see through themselves. Draws the content as usual. */
fun Modifier.backdropSource(state: BackdropState?): Modifier =
    if (state == null || Build.VERSION.SDK_INT < 31) {
        this
    } else {
        this
            .onGloballyPositioned { state.origin = it.positionInRoot() }
            .drawWithContent {
                state.layer.record(this, layoutDirection, size.toIntSize()) { this@drawWithContent.drawContent() }
                drawLayer(state.layer)
            }
    }

private const val LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float strength;

float sdf(float2 p) {
    float2 q = abs(p) - size * 0.5 + float2(radius);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius;
}

half4 main(float2 coord) {
    float2 p = coord - size * 0.5;
    float d = sdf(p);
    float band = max(strength * 2.2, 1.0);
    float edge = clamp(1.0 + d / band, 0.0, 1.0);
    float bend = edge * edge;
    float2 g = float2(sdf(p + float2(1.0, 0.0)) - sdf(p - float2(1.0, 0.0)),
                      sdf(p + float2(0.0, 1.0)) - sdf(p - float2(0.0, 1.0)));
    float2 n = g / max(length(g), 0.0001);
    float2 off = -n * bend * strength;
    float2 lo = float2(1.0);
    float2 hi = size - float2(1.0);
    half4 base = content.eval(clamp(coord + off, lo, hi));
    half r = content.eval(clamp(coord + off * 1.14, lo, hi)).r;
    half b = content.eval(clamp(coord + off * 0.86, lo, hi)).b;
    return half4(r, base.g, b, base.a);
}
"""

private class FxCache {
    var w = -1
    var h = -1
}

@RequiresApi(31)
private fun buildGlassEffect(
    shader: RuntimeShader?,
    w: Float,
    h: Float,
    cornerPx: Float,
    blurPx: Float,
    refractPx: Float,
): androidx.compose.ui.graphics.RenderEffect {
    val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
    val fx = if (shader != null && Build.VERSION.SDK_INT >= 33) {
        shader.setFloatUniform("size", w, h)
        shader.setFloatUniform("radius", cornerPx)
        shader.setFloatUniform("strength", refractPx)
        RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), blur)
    } else {
        blur
    }
    return fx.asComposeRenderEffect()
}

/**
 * Liquid glass surface: blurred + refracted view of whatever is behind it, a faint tint and a thin light rim.
 * Needs a [LocalBackdrop] (the Shell provides one); without it, or on Android 10-11, it falls back to [glass].
 */
fun Modifier.liquid(corner: Dp, blur: Dp = 16.dp, refraction: Dp = 12.dp): Modifier =
    if (Build.VERSION.SDK_INT < 31) glass(RoundedCornerShape(corner)) else liquidGlass(corner, blur, refraction)

@SuppressLint("NewApi")
private fun Modifier.liquidGlass(corner: Dp, blur: Dp, refraction: Dp): Modifier = composed {
    val state = LocalBackdrop.current
    val shape = RoundedCornerShape(corner)
    val dark = isDarkUi()
    val bg = MaterialTheme.colorScheme.background
    val glassLayer = rememberGraphicsLayer()
    val cache = remember { FxCache() }
    val shader = remember {
        if (Build.VERSION.SDK_INT >= 33) {
            try { RuntimeShader(LENS_SHADER) } catch (t: Throwable) { null }
        } else {
            null
        }
    }
    var pos by remember { mutableStateOf(Offset.Zero) }

    if (state == null || Build.VERSION.SDK_INT < 31) {
        this.glass(shape)
    } else {
        val rim = if (dark) {
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.28f)))
        } else {
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f), Color(0x225B4B8A), Color.White.copy(alpha = 0.6f)))
        }
        this
            .onGloballyPositioned { pos = it.positionInRoot() }
            .clip(shape)
            .drawBehind {
                val wI = size.width.toInt()
                val hI = size.height.toInt()
                if (wI <= 0 || hI <= 0) return@drawBehind
                if (cache.w != wI || cache.h != hI) {
                    cache.w = wI
                    cache.h = hI
                    glassLayer.renderEffect = buildGlassEffect(
                        shader, size.width, size.height, corner.toPx(), blur.toPx(), refraction.toPx(),
                    )
                }
                glassLayer.record(this, layoutDirection, size.toIntSize()) {
                    drawRect(bg)
                    translate(state.origin.x - pos.x, state.origin.y - pos.y) { drawLayer(state.layer) }
                }
                drawLayer(glassLayer)
                // tint + a soft light from the top
                drawRect(if (dark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.30f))
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (dark) 0.10f else 0.35f),
                        0.45f to Color.White.copy(alpha = 0f),
                    ),
                )
            }
            .border(1.dp, rim, shape)
    }
}

/** The day-of-week picture the user added: res/drawable-nodpi/hero_1 (Sunday) ... hero_7 (Saturday). 0 = none added. */
@Composable
fun rememberHeroRes(): Int {
    val ctx = LocalContext.current
    return remember {
        val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) // 1 = Sunday
        var found = 0
        for (i in 0..6) {
            val n = (dow - 1 + i) % 7 + 1
            val id = ctx.resources.getIdentifier("hero_$n", "drawable", ctx.packageName)
            if (id != 0) {
                found = id
                break
            }
        }
        found
    }
}
