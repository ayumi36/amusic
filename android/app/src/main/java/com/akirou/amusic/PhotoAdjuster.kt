package com.akirou.amusic

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Full-screen photo adjuster: drag to move, pinch to zoom inside a square frame (circle guide).
 * Done crops the visible square, shrinks it to <=1024px, encodes lossy WebP and hands the bytes to [onDone].
 */
@Composable
fun PhotoAdjuster(uri: Uri, onCancel: () -> Unit, onDone: (ByteArray) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val sideDp = LocalConfiguration.current.screenWidthDp.dp
    val sidePx = with(density) { sideDp.toPx() }

    var bmp by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var off by remember(uri) { mutableStateOf(Offset.Zero) }
    var working by remember { mutableStateOf(false) }

    BackHandler(onBack = onCancel)
    LaunchedEffect(uri) {
        val b = runCatching { withContext(Dispatchers.IO) { Auth.loadBitmap(ctx, uri) } }.getOrNull()
        if (b == null) {
            Toast.makeText(ctx, "Could not open this image", Toast.LENGTH_LONG).show()
            onCancel()
        } else {
            bmp = b
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            // swallow taps so nothing underneath reacts
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel, enabled = !working) { Text("Cancel", color = Color.White, fontSize = 16.sp) }
            Spacer(Modifier.weight(1f))
            Text("Adjust photo", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (bmp != null && !working) MaterialTheme.colorScheme.primary else Color.Gray)
                    .clickable(enabled = bmp != null && !working) {
                        val b = bmp ?: return@clickable
                        working = true
                        val sc = sidePx / minOf(b.width, b.height) * zoom
                        val left = (sidePx - b.width * sc) / 2f + off.x
                        val top = (sidePx - b.height * sc) / 2f + off.y
                        val cx = (-left / sc).roundToInt()
                        val cy = (-top / sc).roundToInt()
                        val size = (sidePx / sc).roundToInt()
                        scope.launch {
                            val bytes = withContext(Dispatchers.Default) { Auth.cropToWebp(b, cx, cy, size) }
                            onDone(bytes)
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                if (working) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text("Done", color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.weight(1f))
        val b = bmp
        if (b == null) {
            Box(Modifier.fillMaxWidth().height(sideDp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        } else {
            val img = remember(b) { b.asImageBitmap() }
            val base = sidePx / minOf(b.width, b.height) // scale at which the shorter side exactly fills the frame
            fun clamp(o: Offset, z: Float): Offset {
                val sc = base * z
                val mx = ((b.width * sc - sidePx) / 2f).coerceAtLeast(0f)
                val my = ((b.height * sc - sidePx) / 2f).coerceAtLeast(0f)
                return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
            }
            Canvas(
                Modifier
                    .size(sideDp)
                    .clipToBounds()
                    .pointerInput(b) {
                        detectTransformGestures { _, pan, gz, _ ->
                            val nz = (zoom * gz).coerceIn(1f, 6f)
                            zoom = nz
                            off = clamp(off + pan, nz)
                        }
                    },
            ) {
                val sc = base * zoom
                val dw = b.width * sc
                val dh = b.height * sc
                drawImage(
                    img,
                    dstOffset = IntOffset(((size.width - dw) / 2f + off.x).roundToInt(), ((size.height - dh) / 2f + off.y).roundToInt()),
                    dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                    filterQuality = FilterQuality.High,
                )
                // dim everything outside the circle guide
                val circle = Path().apply { addOval(Rect(0f, 0f, size.width, size.height)) }
                clipPath(circle, clipOp = ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.6f)) }
                drawCircle(Color.White.copy(alpha = 0.85f), radius = size.width / 2f - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "Drag to move, pinch to zoom",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 14.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 24.dp),
        )
    }
}
