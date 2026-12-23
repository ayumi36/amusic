package com.akirou.amusic

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.HapticFeedbackConstants
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.sin
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Floating Island settings. The service and the app share one process, so [onChange] updates the island live. */
object IslandPref {
    const val PILL = 0
    const val NOTCH = 1
    const val DROP = 2

    var onChange: (() -> Unit)? = null

    /** True while the settings page is open, so the island shows even with nothing playing. */
    var preview = false
        set(value) {
            field = value
            onChange?.invoke()
        }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic_island", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", false)
    // water drop is no longer offered, so anyone who had it gets the notch
    fun shape(ctx: Context) = prefs(ctx).getInt("shape", NOTCH).let { if (it == DROP) NOTCH else it }
    fun width(ctx: Context) = prefs(ctx).getInt("width", 110) // dp
    fun landscape(ctx: Context) = ctx.resources.displayMetrics.let { it.widthPixels > it.heightPixels }

    // games get their own spot (lx, ly), placed by dragging; until then they follow the portrait one
    private fun spot(ctx: Context, key: String, fallback: Int) = prefs(ctx).let {
        if (landscape(ctx) && it.contains("l$key")) it.getInt("l$key", fallback) else it.getInt(key, fallback)
    }
    fun x(ctx: Context) = spot(ctx, "x", 0) // dp from the centre
    fun y(ctx: Context) = spot(ctx, "y", -1) // dp from the top, -1 = the very top
    fun moving(ctx: Context) = prefs(ctx).getInt("move", 0) == 1

    /** Puts the game island back at the top centre. */
    fun recentre(ctx: Context) = moveTo(ctx, 0, -1)

    fun moveTo(ctx: Context, x: Int, y: Int) {
        prefs(ctx).edit().putInt("lx", x).putInt("ly", y).apply()
        onChange?.invoke()
    }

    fun height(ctx: Context) = prefs(ctx).getInt("height", 34) // dp, collapsed
    fun round(ctx: Context) = prefs(ctx).getInt("round", 100) // % of the shape's usual radius
    fun edges(ctx: Context) = prefs(ctx).getInt("edges", 0) == 1 // expanded reaches the small island's furthest spots
    fun maxWidth(ctx: Context) = if (edges(ctx)) 100 else prefs(ctx).getInt("maxw", 90) // % of screen, expanded

    /** How far left or right of centre the small island can go before it meets the screen edge, in dp. */
    fun room(ctx: Context): Int {
        val metrics = ctx.resources.displayMetrics
        val flare = if (shape(ctx) == NOTCH && y(ctx) <= 0) 14 else 0
        val free = metrics.widthPixels / metrics.density - width(ctx) - flare * 2
        return kotlin.math.ceil(free / 2f).toInt().coerceAtLeast(1)
    }

    fun reset(ctx: Context) {
        prefs(ctx).edit().remove("width").remove("height").remove("x").remove("y").remove("round").remove("maxw").remove("edges").remove("lx").remove("ly").remove("move").apply()
        onChange?.invoke()
    }

    fun setEnabled(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean("on", v).apply()
        onChange?.invoke()
    }

    fun set(ctx: Context, key: String, v: Int) {
        prefs(ctx).edit().putInt(key, v).apply()
        onChange?.invoke()
    }

    fun statusBarDp(ctx: Context): Int {
        val res = ctx.resources
        val id = res.getIdentifier("status_bar_height", "dimen", "android")
        val px = if (id > 0) res.getDimensionPixelSize(id) else 0
        return (px / res.displayMetrics.density).toInt()
    }
}

/** Equalizer bars that dance while a song plays. Decorative: it does not read the audio. */
private class Bars(ctx: Context, tint: Int, private val playing: Boolean) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
    private val speeds = floatArrayOf(7.3f, 9.7f, 6.1f, 8.5f)
    private val shown = FloatArray(4) { 0.2f }
    private val fall = FloatArray(4) // speed of each falling bar
    private var last = 0L

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // the cover colour, fading to white at the tips
        paint.shader = android.graphics.LinearGradient(
            0f, h / 2f, 0f, 0f, paint.color,
            Color.rgb((Color.red(paint.color) + 255) / 2, (Color.green(paint.color) + 255) / 2, (Color.blue(paint.color) + 255) / 2),
            android.graphics.Shader.TileMode.MIRROR,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width / 7f
        val now = SystemClock.uptimeMillis()
        val step = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceAtMost(0.05f)
        last = now
        val t = (now % 1_000_000) / 1000f
        // follow the music; fall back to a gentle wave if there are no readings
        val live = if (playing) AudioLevels.now() else null
        for (i in 0..3) {
            val target = when {
                !playing -> 0.2f
                live != null -> 0.2f + 0.8f * live[i]
                else -> 0.25f + 0.75f * abs(sin(t * speeds[i] + i))
            }
            if (target >= shown[i]) {
                // jump up almost at once
                shown[i] += (target - shown[i]) * (step * 35f).coerceAtMost(1f)
                fall[i] = 0f
            } else {
                // drop like something with weight
                fall[i] += 14f * step
                shown[i] = maxOf(target, shown[i] - fall[i] * step)
            }
            val h = maxOf(height * shown[i], w)
            canvas.drawRoundRect(i * 2 * w, (height - h) / 2, i * 2 * w + w, (height + h) / 2, w / 2, w / 2, paint)
        }
        if (playing) postInvalidateOnAnimation()
    }
}

/** Song progress; tap or drag and release to seek. */
private class Progress(ctx: Context, private val player: Player, private val tint: Int, private val used: () -> Unit) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private var drag = -1f // finger position while scrubbing

    private fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    override fun onDraw(canvas: Canvas) {
        val total = player.duration.coerceAtLeast(0)
        val done = when {
            drag >= 0 -> drag
            total > 0 -> (player.currentPosition.toFloat() / total).coerceIn(0f, 1f)
            else -> 0f
        }
        val edge = 7 * d
        val span = width - edge * 2
        val mid = 10 * d
        val half = (if (drag >= 0) 4f else 2.5f) * d
        paint.color = 0x33FFFFFF
        canvas.drawRoundRect(edge, mid - half, edge + span, mid + half, half, half, paint)
        paint.color = tint
        canvas.drawRoundRect(edge, mid - half, edge + span * done, mid + half, half, half, paint)
        canvas.drawCircle(edge + span * done, mid, (if (drag >= 0) 7f else 5f) * d, paint)
        paint.color = 0xFF999999.toInt()
        paint.textSize = 11 * d
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(clock(if (drag >= 0) (total * drag).toLong() else player.currentPosition), edge, height - 3 * d, paint)
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(clock(total), width - edge, height - 3 * d, paint)
        postInvalidateDelayed(if (player.isPlaying) 100 else 500)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        used()
        val at = ((event.x - 7 * d) / (width - 14 * d)).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> drag = at
            MotionEvent.ACTION_UP -> {
                if (player.duration > 0) player.seekTo((player.duration * at).toLong())
                drag = -1f
            }
            MotionEvent.ACTION_CANCEL -> drag = -1f
        }
        invalidate()
        return true
    }
}

private enum class Icon { PREVIOUS, PLAY, PAUSE, NEXT, SHUFFLE, REPEAT, REPEAT_ONE, QUEUE, MOVE, CENTRE }

/** Control icons drawn on a 24 unit grid, with an optional round background. */
private class Glyph(ctx: Context, private val icon: Icon, private val color: Int, private val disc: Int = 0) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width, height).toFloat()
        if (disc != 0) {
            paint.style = Paint.Style.FILL
            paint.color = disc
            canvas.drawCircle(width / 2f, height / 2f, side / 2, paint)
        }
        val s = side * (if (disc != 0) 0.55f else 0.55f) / 24f
        canvas.translate(width / 2f - 12 * s, height / 2f - 12 * s)
        canvas.scale(s, s)
        paint.color = color
        paint.style = Paint.Style.FILL
        fun tri(x0: Float, x1: Float) = canvas.drawPath(
            Path().apply {
                moveTo(x0, 4f)
                lineTo(x1, 12f)
                lineTo(x0, 20f)
                close()
            },
            paint,
        )
        fun bar(x: Float, w: Float) = canvas.drawRoundRect(x, 4f, x + w, 20f, 1.5f, 1.5f, paint)
        fun line(vararg p: Float) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            val path = Path().apply { moveTo(p[0], p[1]) }
            for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1])
            canvas.drawPath(path, paint)
        }
        when (icon) {
            Icon.CENTRE -> {
                // a target: ring, centre dot and four ticks
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.2f
                canvas.drawCircle(12f, 12f, 6.5f, paint)
                line(12f, 2f, 12f, 5f)
                line(12f, 19f, 12f, 22f)
                line(2f, 12f, 5f, 12f)
                line(19f, 12f, 22f, 12f)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(12f, 12f, 2f, paint)
            }
            Icon.MOVE -> {
                line(12f, 3f, 12f, 21f)
                line(3f, 12f, 21f, 12f)
                line(9f, 6f, 12f, 3f, 15f, 6f)
                line(9f, 18f, 12f, 21f, 15f, 18f)
                line(6f, 9f, 3f, 12f, 6f, 15f)
                line(18f, 9f, 21f, 12f, 18f, 15f)
            }
            Icon.PLAY -> tri(7f, 21f)
            Icon.QUEUE -> {
                line(3f, 6f, 19f, 6f)
                line(3f, 12f, 19f, 12f)
                line(3f, 18f, 10f, 18f)
                line(17f, 15f, 17f, 21f)
                line(14f, 18f, 20f, 18f)
            }
            Icon.PAUSE -> {
                bar(5f, 5f)
                bar(14f, 5f)
            }
            Icon.NEXT -> {
                tri(4f, 16f)
                bar(17f, 3f)
            }
            Icon.PREVIOUS -> {
                tri(20f, 8f)
                bar(4f, 3f)
            }
            Icon.SHUFFLE -> {
                line(3f, 6f, 8f, 6f, 16f, 18f, 21f, 18f)
                line(3f, 18f, 8f, 18f, 16f, 6f, 21f, 6f)
                line(18f, 3f, 21f, 6f, 18f, 9f)
                line(18f, 15f, 21f, 18f, 18f, 21f)
            }
            Icon.REPEAT, Icon.REPEAT_ONE -> {
                line(4f, 12f, 4f, 7f, 20f, 7f)
                line(17f, 4f, 20f, 7f, 17f, 10f)
                line(20f, 12f, 20f, 17f, 4f, 17f)
                line(7f, 14f, 4f, 17f, 7f, 20f)
                if (icon == Icon.REPEAT_ONE) line(11f, 11f, 12.5f, 10f, 12.5f, 14f)
            }
        }
    }
}

/** A battery that fills up to [level], with a soft light running along the charge. */
private class BatteryView(context: Context, private val level: Int, private val since: Long) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val green = 0xFF34C759.toInt()

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val age = android.os.SystemClock.uptimeMillis() - since
        val t = (age / 800f).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t) * (1f - t)
        val cap = 2.5f * d
        val body = width - cap
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * d
        paint.color = 0x73FFFFFF
        canvas.drawRoundRect(d * 0.6f, d * 0.6f, body - d * 0.6f, height - d * 0.6f, 4f * d, 4f * d, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(body + d * 0.8f, height * 0.32f, width.toFloat(), height * 0.68f, d, d, paint)
        val inset = 2.4f * d
        val end = inset + (body - inset * 2) * eased * level.coerceIn(0, 100) / 100f
        paint.color = green
        canvas.drawRoundRect(inset, inset, end, height - inset, 2.2f * d, 2.2f * d, paint)
        // the light: a pale band that crosses the filled part again and again
        val band = 8f * d
        val x = inset - band + ((age % 1400) / 1400f) * (end - inset + band * 2)
        paint.shader = android.graphics.LinearGradient(
            x, 0f, x + band, 0f,
            intArrayOf(0x00FFFFFF, 0x99FFFFFF.toInt(), 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(inset, inset, end, height - inset, 2.2f * d, 2.2f * d, paint)
        postInvalidateOnAnimation()
    }
}

/** The black island. A negative top radius flares the top corners out into the screen edge. */
internal class IslandShape(private val top: Float, private val bottom: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val flare = (-top).coerceAtLeast(0f)
        if (flare <= 0f) {
            // true arcs, so a pill has fully round ends and the opening dot is a real circle
            val t = top.coerceIn(0f, minOf(w, h) / 2)
            val b = bottom.coerceIn(0f, minOf(w / 2, h - t).coerceAtLeast(0f))
            val path = Path().apply { addRoundRect(0f, 0f, w, h, floatArrayOf(t, t, t, t, b, b, b, b), Path.Direction.CW) }
            canvas.drawPath(path, paint)
            return
        }
        // at high rounding the flare and the bottom corners share the height, but both keep getting wider
        val drop = minOf(flare, h * 0.6f) // how far down the flare reaches
        val by = bottom.coerceIn(0f, (h - drop).coerceAtLeast(0f))
        val bx = bottom.coerceIn(0f, ((w - flare * 2) / 2).coerceAtLeast(0f))
        val l = flare
        val r = w - flare
        val path = Path()
        path.moveTo(0f, 0f)
        path.lineTo(w, 0f)
        path.cubicTo(w - flare * 0.55f, 0f, r, drop * 0.45f, r, drop)
        path.lineTo(r, h - by)
        path.cubicTo(r, h - by * 0.45f, r - bx * 0.45f, h, r - bx, h)
        path.lineTo(l + bx, h)
        path.cubicTo(l + bx * 0.45f, h, l, h - by * 0.45f, l, h - by)
        path.lineTo(l, drop)
        path.cubicTo(l, drop * 0.45f, flare * 0.55f, 0f, 0f, 0f)
        path.close()
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** The overlay itself: a small pill near the top that opens into a mini player when tapped. */
class FloatingIsland(private val ctx: Context, private val player: Player) {
    private var host: Context = ctx // the accessibility service when it is on, so the window can cover the status bar
    private var wm = ctx.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private var root: FrameLayout? = null // the overlay window
    // With the accessibility service the drawn window never resizes (resizing made the island jump sideways):
    // it ignores touches, and this invisible window the size of the island passes them on.
    private var touch: View? = null
    private var drawn = "" // what is on screen, so unrelated player events don't rebuild the views
    private var body: FrameLayout? = null // the black shape that morphs inside it
    private var morph: ValueAnimator? = null
    private var shownMode = 0 // 0 small, 1 charging, 2 expanded
    private var charge: Int? = null // battery %, for a few seconds after plugging in
    private var dismissed: String? = null // swiped away until the next song
    private var chargedAt = 0L // when it was plugged in, so a redraw doesn't restart the fill
    private val uncharge = Runnable {
        charge = null
        update()
    }
    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            charge = ctx.getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            chargedAt = SystemClock.uptimeMillis()
            main.removeCallbacks(uncharge)
            main.postDelayed(uncharge, 3000)
            update()
        }
    }
    private var corners = 0f to 0f // top, bottom radius on screen
    private var fade = 1f // content alpha while morphing
    private val velocity = FloatArray(10) // of the morph springs
    private var flyer: ImageView? = null
    private var flying = false
    private var flySize = 1
    private val search by lazy {
        IslandSearch(ctx, player).apply {
            onClose = { back() }
            pill = { smallIsland() }
            accent = { tint() }
        }
    }
    private val flyAt = floatArrayOf(0f, 0f, 1f, 0.5f) // centre x, centre y, size, roundness
    private var expanded = false
    private var art: Bitmap? = null
    private var artKey: String? = null
    private var artJob: Job? = null
    private val collapse = Runnable {
        expanded = false
        update()
    }
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = update()
    }
    private var lastTap = 0L
    private var holdPaused = false // paused by a double tap: stay, so another one can resume
    private val singleTap = Runnable {
        expanded = true
        update()
        keepOpen()
    }
    private var wasLandscape = IslandPref.landscape(ctx)
    private val rotation = object : android.content.ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
            main.post {
                val now = IslandPref.landscape(ctx)
                if (now != wasLandscape) {
                    wasLandscape = now
                    if (search.isOpen) search.dismiss(instant = true)
                    update()
                }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {}
    }

    init {
        player.addListener(listener)
        ctx.registerReceiver(power, IntentFilter(Intent.ACTION_POWER_CONNECTED))
        IslandPref.onChange = { main.post { update() } }
        ctx.registerComponentCallbacks(rotation)
        update()
    }

    fun release() {
        IslandPref.onChange = null
        search.onClose = null
        search.dismiss(instant = true)
        player.removeListener(listener)
        runCatching { ctx.unregisterReceiver(power) }
        ctx.unregisterComponentCallbacks(rotation)
        main.removeCallbacks(singleTap)
        main.removeCallbacks(uncharge)
        main.removeCallbacks(collapse)
        scope.cancel()
        hide()
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun stopMorph() {
        val running = morph
        morph = null
        running?.cancel()
    }

    /** [instant] skips the shrink, for when the queue panel has already taken the island's place. */
    private fun hide(instant: Boolean = false) {
        stopMorph()
        val window = root ?: return
        val box = body
        root = null
        body = null
        drawn = ""
        val manager = wm
        touch?.let { runCatching { manager.removeViewImmediate(it) } }
        touch = null
        val remove = Runnable { runCatching { manager.removeView(window) } }
        if (box == null || instant) {
            remove.run()
            return
        }
        // the reverse of popping in: both sides close into a circle, which then shrinks away
        val fromWidth = box.layoutParams.width
        val fromHeight = box.layoutParams.height
        val dot = minOf(fromWidth, fromHeight, dp(IslandPref.height(ctx)))
        val from = corners
        box.animate().cancel()
        box.getChildAt(0)?.animate()?.alpha(0f)?.setDuration(110)?.start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                fun mix(a: Float, b: Float) = a + (b - a) * t
                box.layoutParams = box.layoutParams.apply {
                    this.width = mix(fromWidth.toFloat(), dot.toFloat()).toInt()
                    this.height = mix(fromHeight.toFloat(), dot.toFloat()).toInt()
                }
                box.background = shape(mix(from.first, dot / 2f) to mix(from.second, dot / 2f))
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    box.pivotX = dot / 2f
                    box.pivotY = dot / 2f
                    box.animate().alpha(0f).scaleX(0f).scaleY(0f).setDuration(200)
                        .setInterpolator(android.view.animation.AnticipateInterpolator(1.5f)).withEndAction(remove).start()
                }
            })
            start()
        }
    }

    private fun update() {
        val next: Context = IslandService.instance ?: ctx
        if (next !== host) {
            // a window has to be removed by the manager that added it, so rebuild on a switch
            stopMorph()
            root?.let { runCatching { wm.removeViewImmediate(it) } }
            touch?.let { runCatching { wm.removeViewImmediate(it) } }
            touch = null
            drawn = ""
            root = null
            body = null
            host = next
            wm = next.getSystemService(WindowManager::class.java)
        }
        if (!player.playWhenReady) dismissed = null // pausing and playing again brings it back
        if (player.playWhenReady) holdPaused = false
        // the queue panel stands in for the island while it is open, with the same top row
        if (search.isOpen) {
            loadArt()
            search.now(topRow())
            search.refresh()
            hide(instant = true)
            return
        }
        val wanted = IslandPref.enabled(ctx) && (IslandService.instance != null || Settings.canDrawOverlays(ctx)) &&
            (IslandPref.preview || expanded || charge != null || holdPaused ||
                (player.playWhenReady && player.mediaItemCount > 0 && dismissed != player.currentMediaItem?.mediaId))
        if (!wanted) {
            hide()
            return
        }
        loadArt()
        val meta = player.mediaMetadata
        val state = listOf(
            expanded, charge, player.currentMediaItem?.mediaId, meta.title, meta.artist, System.identityHashCode(art),
            player.playWhenReady, player.isPlaying, player.shuffleModeEnabled, player.repeatMode,
            IslandPref.shape(ctx), IslandPref.width(ctx), IslandPref.height(ctx), IslandPref.round(ctx),
            IslandPref.maxWidth(ctx), IslandPref.x(ctx), IslandPref.y(ctx), ctx.resources.displayMetrics.widthPixels,
            IslandPref.moving(ctx),
        ).joinToString("|")
        if (root != null && state == drawn) return
        drawn = state
        val flare = (-radii().first).coerceAtLeast(0f).toInt()
        val screen = screenWidth()
        val width = when {
            expanded && IslandPref.landscape(ctx) -> minOf(dp(360), screen - flare * 2) // compact, to leave the game visible
            expanded -> minOf(screen * IslandPref.maxWidth(ctx) / 100, screen - flare * 2)
            charge != null -> dp(IslandPref.width(ctx) + 90).coerceAtMost(screen - flare * 2)
            IslandPref.shape(ctx) == IslandPref.DROP -> dp(44)
            else -> dp(IslandPref.width(ctx))
        }
        // content is laid out at its final size, so nothing reflows while the shape morphs
        val content = LinearLayout(ctx)
        val mode = if (expanded) 2 else if (charge != null) 1 else 0
        if (expanded) fillExpanded(content) else if (charge != null) fillCharging(content) else fillCollapsed(content)
        content.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            if (!expanded && IslandPref.shape(ctx) != IslandPref.DROP) {
                View.MeasureSpec.makeMeasureSpec(dp(IslandPref.height(ctx)), View.MeasureSpec.EXACTLY)
            } else {
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            },
        )
        val height = content.measuredHeight
        val top = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        val window = root
        val box = body
        if (window == null || box == null) {
            val newBox = FrameLayout(ctx)
            corners = radii()
            newBox.background = shape(corners)
            newBox.addView(content, FrameLayout.LayoutParams(width, height, top))
            val newWindow = FrameLayout(ctx)
            newWindow.addView(newBox, FrameLayout.LayoutParams(width + flare * 2, height, top))
            runCatching {
                if (host is IslandService) {
                    wm.addView(newWindow, canvasParams())
                    newBox.translationX = offsetX(width + flare * 2).toFloat()
                    newBox.translationY = topGap().toFloat()
                    val pad = View(ctx)
                    pad.setOnTouchListener { _, e ->
                        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                            close()
                            true
                        } else {
                            forward(e)
                        }
                    }
                    wm.addView(pad, params(width + flare * 2, height))
                    touch = pad
                } else {
                    newWindow.setOnTouchListener { _, e ->
                        val outside = e.actionMasked == MotionEvent.ACTION_OUTSIDE
                        if (outside) close()
                        outside
                    }
                    wm.addView(newWindow, params(width + flare * 2, WindowManager.LayoutParams.WRAP_CONTENT))
                }
                root = newWindow
                body = newBox
                newBox.pivotX = (width + flare * 2) / 2f
                newBox.pivotY = 0f
                shownMode = mode
                fade = 1f
                if (seamless) {
                    // taking over from the queue panel: already there, so no pop
                    velocity.fill(0f)
                    flying = false
                } else {
                    newBox.alpha = 0f
                    newBox.scaleX = 0f
                    newBox.scaleY = 0f
                    newBox.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(OvershootInterpolator(1f)).start()
                }
                if (seamless) {
                    // the queue morphed into exactly this shape, so only the contents fade in
                    content.alpha = 0f
                    content.animate().alpha(1f).setDuration(180).start()
                } else if (!expanded) {
                    // pops in as a circle, then stretches into the island
                    val dot = height
                    newBox.layoutParams = newBox.layoutParams.apply {
                        this.width = dot
                        this.height = dot
                    }
                    corners = dot / 2f to dot / 2f
                    newBox.background = shape(corners)
                    velocity.fill(0f) // nothing carries over from a closed island
                    flying = false
                    morphTo(newWindow, newBox, width + flare * 2, height, 220L)
                }
            }
            return
        }
        // where the cover is now, before the old views go
        val from = if (mode != shownMode) coverSpot(box) else null
        box.removeAllViews()
        content.alpha = fade
        box.addView(content, FrameLayout.LayoutParams(width, height, top))
        if (mode != shownMode) {
            shownMode = mode
            morphTo(window, box, width + flare * 2, height, from = from)
        } else if (morph == null) {
            settle(window, box, width + flare * 2, height)
        } else {
            flyer = null
            if (flying) fly(box)
        }
    }

    private fun forward(event: MotionEvent): Boolean {
        val window = root ?: return false
        val at = IntArray(2)
        window.getLocationOnScreen(at)
        val copy = MotionEvent.obtain(event)
        copy.setLocation(event.rawX - at[0], event.rawY - at[1])
        window.dispatchTouchEvent(copy)
        copy.recycle()
        return true
    }

    private fun canvasParams() = params(WindowManager.LayoutParams.MATCH_PARENT, dp(440)).apply {
        flags = (flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()) or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        // the canvas stays put; the island moves inside it
        x = 0
        y = 0
    }

    private fun screenWidth() = ctx.resources.displayMetrics.widthPixels

    /** The chosen left/right offset, kept on screen, so a full width island is centred. */
    private fun offsetX(width: Int): Int {
        // upright, the open player sits in the middle; in games the compact card opens by the island
        if (expanded && !IslandPref.landscape(ctx)) return 0
        val room = ((screenWidth() - width) / 2).coerceAtLeast(0)
        return dp(IslandPref.x(ctx)).coerceIn(-room, room)
    }

    /** Distance from the top. By default a pill floats just off the edge. */
    private fun topGap(): Int {
        val y = IslandPref.y(ctx)
        if (expanded && IslandPref.landscape(ctx)) {
            val lowest = (ctx.resources.displayMetrics.heightPixels - dp(136)).coerceAtLeast(0)
            return dp(y.coerceAtLeast(6)).coerceAtMost(lowest)
        }
        if (y >= 0) return dp(y)
        val fills = expanded && IslandPref.maxWidth(ctx) >= 100
        return if (IslandPref.shape(ctx) == IslandPref.PILL && !fills) dp(4) else 0
    }

    /** Sizes whatever takes the touches. */
    private fun place(window: View, width: Int, height: Int) {
        val pad = touch
        runCatching {
            if (pad != null) {
                wm.updateViewLayout(window, canvasParams())
                wm.updateViewLayout(pad, params(width, height))
            } else {
                wm.updateViewLayout(window, params(width, height))
            }
        }
    }

    /** Where a view's cover sits: centre x from the middle, centre y from the top, size, roundness. */
    private fun spot(content: View): FloatArray? {
        val cover = content.findViewWithTag<View>("cover") ?: return null
        var x = cover.width / 2f
        var y = cover.height / 2f
        var view: View = cover
        while (view !== content) {
            x += view.left
            y += view.top
            view = view.parent as? View ?: return null
        }
        return floatArrayOf(x - content.width / 2f, y, cover.width.toFloat(), if (cover.width > dp(48)) 16f / 58f else 0.5f)
    }

    private fun coverSpot(box: FrameLayout): FloatArray? =
        if (flying && morph != null) flyAt.copyOf() else box.getChildAt(0)?.let { spot(it) }

    /** A copy of the cover that glides between the small and the big island while the real one hides. */
    private fun fly(box: FrameLayout) {
        box.getChildAt(0)?.findViewWithTag<View>("cover")?.visibility = View.INVISIBLE
        val view = flyer ?: cover(1).also { new ->
            new.tag = null
            new.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, v.width, v.height, v.width * flyAt[3])
            }
            flyer = new
            box.addView(new, FrameLayout.LayoutParams(flySize, flySize, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        view.translationX = flyAt[0]
        view.translationY = flyAt[1] - flySize / 2f
        view.scaleX = flyAt[2] / flySize
        view.scaleY = view.scaleX
        view.invalidateOutline()
    }

    private fun settle(window: View, box: FrameLayout, width: Int, height: Int) {
        fade = 1f
        flying = false
        flyer?.let { box.removeView(it) }
        flyer = null
        velocity.fill(0f)
        box.getChildAt(0)?.findViewWithTag<View>("cover")?.visibility = View.VISIBLE
        box.getChildAt(0)?.translationY = 0f
        box.getChildAt(0)?.alpha = 1f
        box.layoutParams = box.layoutParams.apply {
            this.width = width
            this.height = height
        }
        corners = radii()
        box.background = shape(corners)
        if (touch != null) {
            box.translationX = offsetX(width).toFloat()
            box.translationY = topGap().toFloat()
        }
        place(window, width, if (touch != null) height else WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun morphTo(window: View, box: FrameLayout, width: Int, height: Int, delay: Long = 0L, from: FloatArray? = null) {
        stopMorph() // the velocities stay, so turning round mid-way carries the momentum
        val fromWidth = box.layoutParams.width
        val fromHeight = box.layoutParams.height
        val to = radii()
        // grow the window once (with room for the bounce) instead of resizing it every frame
        val screen = screenWidth()
        place(window, minOf((maxOf(fromWidth, width) * 1.15f).toInt(), screen), (maxOf(fromHeight, height) * 1.15f).toInt())
        fade = 0f
        box.getChildAt(0)?.alpha = 0f

        val content = box.getChildAt(0)
        var end: FloatArray? = null
        if (from != null && content != null) {
            val size = content.layoutParams
            content.measure(
                View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY),
            )
            content.layout(0, 0, size.width, size.height)
            end = spot(content)
        }
        flying = from != null && end != null
        flyer = null
        if (flying) {
            from!!.copyInto(flyAt)
            flySize = end!![2].toInt()
            fly(box)
        }

        // every moving value is one spring: width, height, two radii, position, then the cover
        val value = floatArrayOf(
            fromWidth.toFloat(), fromHeight.toFloat(), corners.first, corners.second,
            box.translationX, box.translationY, flyAt[0], flyAt[1], flyAt[2], flyAt[3],
        )
        val goal = floatArrayOf(
            width.toFloat(), height.toFloat(), to.first, to.second,
            offsetX(width).toFloat(), topGap().toFloat(),
            end?.get(0) ?: flyAt[0], end?.get(1) ?: flyAt[1], end?.get(2) ?: flyAt[2], end?.get(3) ?: flyAt[3],
        )
        // stiffness and damping: eases in from rest and overshoots only a few percent
        val grows = width >= fromWidth
        val stiffness = if (grows) 460f else 580f
        val damping = if (grows) 32f else 39f
        var last = -1L
        var elapsed = 0f

        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = 1500L // a ceiling: it stops as soon as the springs rest
        animator.startDelay = delay
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener {
            val now = SystemClock.uptimeMillis()
            var step = if (last < 0) 0.016f else ((now - last) / 1000f).coerceAtMost(0.05f)
            last = now
            elapsed += step
            while (step > 0f) {
                val h = minOf(step, 0.004f)
                for (i in value.indices) {
                    velocity[i] += (stiffness * (goal[i] - value[i]) - damping * velocity[i]) * h
                    value[i] += velocity[i] * h
                }
                step -= h
            }
            box.layoutParams = box.layoutParams.apply {
                this.width = value[0].toInt().coerceIn(1, screen)
                this.height = value[1].toInt().coerceAtLeast(1)
            }
            corners = value[2] to value[3].coerceAtLeast(0f)
            box.background = shape(corners)
            if (touch != null) {
                box.translationX = value[4]
                box.translationY = value[5]
            }
            if (flying) {
                value.copyInto(flyAt, 0, 6, 10)
                fly(box)
            }
            fade = ((elapsed - 0.12f) / 0.22f).coerceIn(0f, 1f)
            box.getChildAt(0)?.alpha = fade
            box.getChildAt(0)?.translationY = (1f - fade) * -dp(8)
            val resting = value.indices.all { i -> kotlin.math.abs(goal[i] - value[i]) < 0.6f && kotlin.math.abs(velocity[i]) < 15f }
            if (resting && fade >= 1f) {
                main.post {
                    if (morph === animator) {
                        morph = null
                        animator.cancel()
                        settle(window, box, width, height)
                    }
                }
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (morph !== animation) return
                morph = null
                settle(window, box, width, height)
            }
        })
        morph = animator
        animator.start()
    }

    private fun params(width: Int, height: Int): WindowManager.LayoutParams {
        val p = WindowManager.LayoutParams(
            width,
            height,
            if (host is IslandService) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        p.x = if (width > 0) offsetX(width) else 0
        p.y = topGap()
        // while open, hear about taps elsewhere so they can close it
        if (expanded) p.flags = p.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return p
    }

    private fun radii(): Pair<Float, Float> {
        val k = IslandPref.round(ctx) / 100f
        // the rounding setting shapes the expanded player only; the small island never changes with it
        val open = dp(32) * k
        val wide = screenWidth() * IslandPref.maxWidth(ctx) / 100
        val land = IslandPref.landscape(ctx)
        if (land && expanded) return dp(28).toFloat() to dp(28).toFloat()
        // a notch dragged away from the edge becomes a pill
        if (IslandPref.shape(ctx) == IslandPref.NOTCH && !(land && IslandPref.y(ctx) > 0)) {
            val room = if (expanded) ((screenWidth() - wide) / 2).coerceAtLeast(0) else dp(14)
            val flare = if (IslandPref.y(ctx) <= 0) minOf(dp(14), room) else 0
            return -flare.toFloat() to if (expanded) open else dp(18).toFloat()
        }
        if (!expanded) return (dp(IslandPref.height(ctx)) / 2f).let { it to it }
        // square top corners when it covers the whole top edge
        val flush = topGap() == 0 && wide >= screenWidth()
        return (if (flush) 0f else open) to open
    }

    /** A bright colour taken from the cover, white for grey or missing art. */
    private fun tint(): Int = runCatching {
        val hsv = FloatArray(3)
        Color.colorToHSV(Bitmap.createScaledBitmap(art!!, 1, 1, true).getPixel(0, 0), hsv)
        if (hsv[1] < 0.1f) Color.WHITE else Color.HSVToColor(floatArrayOf(hsv[0], maxOf(hsv[1], 0.45f), maxOf(hsv[2], 0.9f)))
    }.getOrDefault(Color.WHITE)

    private fun shape(radius: Pair<Float, Float>) = IslandShape(radius.first, radius.second).apply {
        if (expanded && IslandPref.landscape(ctx)) alpha = 217 // 85%: the game shows through a little
    }

    private fun cover(size: Int, radius: Int = size / 2) = ImageView(ctx).apply {
        tag = "cover"
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        scaleType = ImageView.ScaleType.CENTER_CROP
        val a = art
        if (a != null) setImageBitmap(a) else setImageResource(R.drawable.amusic_icon)
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, dp(radius).toFloat())
        }
        clipToOutline = true
    }

    private fun label(text: CharSequence, size: Float, color: Int) = TextView(ctx).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun fillCollapsed(view: LinearLayout) {
        view.orientation = LinearLayout.HORIZONTAL
        view.gravity = Gravity.CENTER_VERTICAL
        val pill = IslandPref.shape(ctx) == IslandPref.PILL
        view.setPadding(dp(if (pill) 5 else 8), dp(5), dp(if (pill) 12 else 10), dp(5))
        view.addView(cover((IslandPref.height(ctx) - 10).coerceIn(18, 40)))
        if (IslandPref.shape(ctx) == IslandPref.DROP) {
            view.gravity = Gravity.CENTER
            view.setPadding(dp(8), dp(8), dp(8), dp(12))
        } else {
            view.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            view.addView(Bars(ctx, tint(), player.isPlaying), LinearLayout.LayoutParams(dp(18), dp(14)))
        }
        // tap to open, double tap to play or pause; hold to swell and open; swipe sideways to skip, up to put it away
        if (IslandPref.landscape(ctx) && IslandPref.moving(ctx)) {
            view.setOnClickListener { singleTap.run() }
            grab(view)
            return
        }
        view.setOnClickListener {
            expanded = true
            update()
            keepOpen()
        }
        var downX = 0f
        var downY = 0f
        var held = false
        val open = Runnable {
            body?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(300)?.start()
            view.performClick()
        }
        val peek = Runnable {
            held = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            body?.let {
                it.pivotX = it.width / 2f
                it.animate().scaleX(1.1f).scaleY(1.1f).setDuration(200).setInterpolator(OvershootInterpolator(2f)).start()
            }
            main.postDelayed(open, 220)
        }
        view.setOnTouchListener { v, e ->
            val dx = e.rawX - downX
            val dy = e.rawY - downY
            val base = if (touch != null) topGap().toFloat() else 0f
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    held = false
                    main.postDelayed(peek, 350)
                }
                MotionEvent.ACTION_MOVE -> if (!held) {
                    if (abs(dx) > dp(10) || abs(dy) > dp(10)) main.removeCallbacks(peek)
                    if (morph == null) body?.translationY = base + minOf(dy, 0f) * 0.5f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(peek)
                    if (!held && e.actionMasked == MotionEvent.ACTION_UP) {
                        if (dy < -dp(24) && abs(dy) > abs(dx)) {
                            dismissed = player.currentMediaItem?.mediaId
                            charge = null
                            holdPaused = false
                            update()
                        } else {
                            body?.let { jelly(it, base) }
                            if (abs(dx) >= dp(30)) {
                                if (dx < 0) player.seekToNext() else player.seekToPrevious()
                            } else if (abs(dy) < dp(10)) {
                                val now = SystemClock.uptimeMillis()
                                if (!IslandPref.landscape(ctx)) {
                                    // no double tap upright, so nothing to wait for
                                    singleTap.run()
                                } else if (now - lastTap < 200) {
                                    lastTap = 0L
                                    main.removeCallbacks(singleTap)
                                    if (player.playWhenReady) {
                                        holdPaused = true
                                        player.pause()
                                    } else {
                                        player.play()
                                    }
                                } else {
                                    lastTap = now
                                    main.postDelayed(singleTap, 260)
                                }
                            }
                        }
                    } else if (!held) {
                        body?.let { jelly(it, base) }
                    }
                }
            }
            true
        }
    }

    /** Move mode: drag the small island anywhere on the game and let go to leave it there. */
    private fun grab(view: View) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var endX = 0
        var endY = 0
        var moved = false
        view.setOnTouchListener { v, e ->
            val box = body ?: return@setOnTouchListener true
            val dx = e.rawX - downX
            val dy = e.rawY - downY
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = offsetX(box.width)
                    startY = topGap()
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && (abs(dx) > dp(6) || abs(dy) > dp(6))) moved = true
                    if (moved && morph == null) {
                        val side = ((screenWidth() - box.width) / 2).coerceAtLeast(0)
                        val lowest = (ctx.resources.displayMetrics.heightPixels - box.height).coerceAtLeast(0)
                        endX = (startX + dx).toInt().coerceIn(-side, side)
                        endY = (startY + dy).toInt().coerceIn(0, lowest)
                        runCatching {
                            val pad = touch
                            if (pad != null) {
                                box.translationX = endX.toFloat()
                                box.translationY = endY.toFloat()
                                wm.updateViewLayout(pad, params(box.width, box.height).apply { x = endX; y = endY })
                            } else {
                                wm.updateViewLayout(root, params(box.width, WindowManager.LayoutParams.WRAP_CONTENT).apply { x = endX; y = endY })
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val density = ctx.resources.displayMetrics.density
                    if (moved) {
                        IslandPref.moveTo(ctx, Math.round(endX / density), Math.round(endY / density))
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        v.performClick()
                    }
                }
            }
            true
        }
    }

    private fun jelly(box: View, base: Float) {
        box.animate().translationY(base).scaleX(1f).scaleY(1f).setDuration(320)
            .setInterpolator(OvershootInterpolator(2f)).start()
    }

    private fun close() {
        if (!expanded) return
        main.removeCallbacks(collapse)
        collapse.run()
    }

    private fun fillCharging(view: LinearLayout) {
        view.orientation = LinearLayout.HORIZONTAL
        view.gravity = Gravity.CENTER_VERTICAL
        view.setPadding(dp(16), 0, dp(16), 0)
        val medium = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        view.addView(label("Charging", 13f, Color.WHITE).apply { typeface = medium }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        view.addView(label("$charge%", 13f, 0xFF34C759.toInt()).apply { typeface = medium })
        view.addView(BatteryView(ctx, charge ?: 0, chargedAt), LinearLayout.LayoutParams(dp(28), dp(14)).apply { marginStart = dp(8) })
    }

    private fun keepOpen() {
        main.removeCallbacks(collapse)
        main.postDelayed(collapse, if (IslandPref.landscape(ctx)) 3000 else 5000)
    }

    private fun fillExpanded(view: LinearLayout) {
        view.orientation = LinearLayout.VERTICAL
        // start below the status bar, with room to breathe at the bottom
        val land = IslandPref.landscape(ctx)
        val clear = dp(IslandPref.statusBarDp(ctx)) - topGap() + dp(10)
        if (land) view.setPadding(dp(14), dp(12), dp(14), dp(10))
        else view.setPadding(dp(20), maxOf(dp(20), clear), dp(20), dp(22))
        // tap the background or swipe up to close; it follows the finger and wobbles back
        view.setOnClickListener { close() }
        var downY = 0f
        view.setOnTouchListener { v, e ->
            val dy = e.rawY - downY
            val base = if (touch != null) topGap().toFloat() else 0f
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    keepOpen()
                }
                MotionEvent.ACTION_MOVE -> body?.takeIf { morph == null }?.let {
                    val pull = minOf(dy, 0f) * 0.4f
                    it.pivotX = it.width / 2f
                    it.translationY = base + pull
                    it.scaleX = 1f + pull / dp(1500)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val up = e.actionMasked == MotionEvent.ACTION_UP
                    if (up && dy < -dp(50)) {
                        body?.animate()?.scaleX(1f)?.setDuration(200)?.start()
                        if (touch == null) body?.animate()?.translationY(0f)
                        close()
                    } else {
                        body?.let { jelly(it, base) }
                        if (up && abs(dy) < dp(10)) v.performClick()
                    }
                }
            }
            true
        }

        val top = topRow(if (land) 50 else 58)
        view.addView(top)
        if (!land) {
            view.addView(
                Progress(ctx, player, tint()) { keepOpen() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(12) },
            )
        }

        val buttons = LinearLayout(ctx).apply { gravity = Gravity.CENTER }
        fun glyph(icon: Icon, name: String, color: Int = Color.WHITE, disc: Int = 0, action: () -> Unit): Glyph {
            val glyph = Glyph(ctx, icon, color, disc)
            glyph.contentDescription = name
            glyph.setOnClickListener {
                action()
                keepOpen()
            }
            // shrink a little while pressed
            glyph.setOnTouchListener { v, e ->
                val scale = if (e.actionMasked == MotionEvent.ACTION_DOWN) 0.85f else 1f
                if (e.actionMasked != MotionEvent.ACTION_MOVE) {
                    v.animate().scaleX(scale).scaleY(scale).setDuration(if (scale < 1f) 90 else 320)
                        .setInterpolator(OvershootInterpolator(1.5f)).start()
                }
                false
            }
            return glyph
        }
        fun button(icon: Icon, name: String, size: Int, color: Int = Color.WHITE, disc: Int = 0, action: () -> Unit) {
            val glyph = glyph(icon, name, color, disc, action)
            val slot = FrameLayout(ctx)
            slot.addView(glyph, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
            buttons.addView(slot, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        val off = 0xFF777777.toInt()
        val openQueue = openQueue@{
            val box = body ?: return@openQueue
            val flare = (-radii().first).coerceAtLeast(0f).toInt()
            val screen = screenWidth()
            val width = minOf(screen * IslandPref.maxWidth(ctx) / 100, screen - flare * 2)
            // the split runs under the cover, with the same padding as beside it (16)
            val topHeight = view.paddingTop + top.height + dp(16)
            search.show(
                host,
                IslandSearch.Frame(
                    width, offsetX(width + flare * 2), topGap(),
                    radii().first.coerceAtLeast(0f), radii().second,
                    view.paddingTop, topHeight, (box.height - topHeight).coerceAtLeast(dp(80)),
                ),
            )
            main.removeCallbacks(collapse)
            collapse.run()
        }
        val playing = player.playWhenReady
        if (land) {
            // two short rows: cover, names and extras, then the controls beside the seek line
            top.removeViewAt(top.childCount - 1) // no room for the bars
            fun extra(g: Glyph) = top.addView(g, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(5) })
            extra(glyph(Icon.QUEUE, "Queue") { openQueue() })
            val repeat = player.repeatMode
            extra(
                glyph(
                    if (repeat == Player.REPEAT_MODE_ONE) Icon.REPEAT_ONE else Icon.REPEAT,
                    "Repeat",
                    if (repeat == Player.REPEAT_MODE_OFF) 0xFF777777.toInt() else tint(),
                ) {
                    player.repeatMode = when (player.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                },
            )
            val moving = IslandPref.moving(ctx)
            extra(
                glyph(Icon.MOVE, if (moving) "Lock position" else "Move island", if (moving) Color.BLACK else Color.WHITE, if (moving) Color.WHITE else 0) {
                    // turning it on folds the card away, ready to be dragged
                    if (!moving) expanded = false
                    IslandPref.set(ctx, "move", if (moving) 0 else 1)
                },
            )
            extra(glyph(Icon.CENTRE, "Reset position") { IslandPref.recentre(ctx) })
            val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
            fun control(g: Glyph, size: Int) = row.addView(g, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(4) })
            control(glyph(Icon.PREVIOUS, "Previous") { player.seekToPrevious() }, 36)
            control(
                glyph(if (playing) Icon.PAUSE else Icon.PLAY, if (playing) "Pause" else "Play", Color.BLACK, Color.WHITE) {
                    if (player.playWhenReady) player.pause() else player.play()
                },
                40,
            )
            control(glyph(Icon.NEXT, "Next") { player.seekToNext() }, 36)
            row.addView(Progress(ctx, player, tint()) { keepOpen() }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(4) })
            view.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(8) })
            return
        }
        button(Icon.QUEUE, "Queue", 40) { openQueue() }
        button(Icon.PREVIOUS, "Previous", 46) { player.seekToPrevious() }
        button(if (playing) Icon.PAUSE else Icon.PLAY, if (playing) "Pause" else "Play", 54, Color.BLACK, Color.WHITE) {
            if (player.playWhenReady) player.pause() else player.play()
        }
        button(Icon.NEXT, "Next", 46) { player.seekToNext() }
        val mode = player.repeatMode
        button(
            if (mode == Player.REPEAT_MODE_ONE) Icon.REPEAT_ONE else Icon.REPEAT,
            "Repeat",
            40,
            if (mode == Player.REPEAT_MODE_OFF) off else tint(),
        ) {
            player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
        view.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    private var seamless = false

    /** Where the small island will sit, for the queue panel to morph into. */
    private fun smallIsland(): IslandSearch.Pill {
        expanded = false
        val radius = radii()
        val width = dp(IslandPref.width(ctx)) + (-radius.first).coerceAtLeast(0f).toInt() * 2
        return IslandSearch.Pill(width, dp(IslandPref.height(ctx)), offsetX(width), topGap(), radius.first, radius.second)
    }

    /** The queue panel has morphed into the small island: put the real one in its place. */
    private fun back() {
        expanded = false
        seamless = !IslandPref.landscape(ctx) // the side queue slid away, so the island pops back in
        update()
        seamless = false
    }

    /** Cover, title, artist and bars: the top of the expanded island and of the queue panel. */
    private fun topRow(size: Int = 58): LinearLayout {
        val top = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        // tapping the cover or the title opens the app
        val open = View.OnClickListener {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            search.dismiss(instant = true)
            main.removeCallbacks(collapse)
            collapse.run()
        }
        top.addView(cover(size, 16).apply { setOnClickListener(open) })
        val meta = player.mediaMetadata
        val text = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(10), 0)
            setOnClickListener(open)
        }
        text.addView(label(meta.title ?: "Amusic", 17f, Color.WHITE).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD })
        text.addView(label(meta.artist?.toString()?.removeSuffix(" - Topic") ?: "", 13f, 0xFFAAAAAA.toInt()))
        top.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(Bars(ctx, tint(), player.isPlaying), LinearLayout.LayoutParams(dp(22), dp(18)))
        return top
    }

    private fun loadArt() {
        val meta = player.mediaMetadata
        val uri: Uri? = meta.artworkUri
        val key = "${player.currentMediaItem?.mediaId}|$uri|${meta.artworkData?.size}"
        if (key == artKey) return
        artKey = key
        art = null
        artJob?.cancel()
        // the same lookup the app uses: files without their own cover get one matched online
        val item = player.currentMediaItem
        val song = item?.mediaId?.toLongOrNull()?.let { id ->
            Song(
                id = id,
                title = meta.title?.toString().orEmpty(),
                artist = meta.artist?.toString().orEmpty(),
                album = meta.albumTitle?.toString().orEmpty(),
                albumId = -1L,
                durationMs = 0L,
                uri = item?.localConfiguration?.uri
                    ?: Uri.parse("content://media/external/audio/media/$id"),
                dateAdded = 0L,
            )
        }
        artJob = scope.launch {
            val data = meta.artworkData
            val loaded = runCatching {
                when {
                    data != null -> BitmapFactory.decodeByteArray(data, 0, data.size)
                    uri?.scheme?.startsWith("http") == true -> Covers.fromUrl(ctx, uri.toString(), 160)
                    song != null -> Covers.load(ctx, song, 160)
                    uri == null -> null
                    else -> withContext(Dispatchers.IO) { ctx.contentResolver.loadThumbnail(uri, Size(160, 160), null) }
                }
            }.getOrNull()
            if (loaded != null) {
                art = loaded
                update()
            }
        }
    }
}
