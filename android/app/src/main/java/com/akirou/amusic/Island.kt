package com.akirou.amusic

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.sin
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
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
    fun shape(ctx: Context) = prefs(ctx).getInt("shape", NOTCH)
    fun width(ctx: Context) = prefs(ctx).getInt("width", 110) // dp
    fun x(ctx: Context) = prefs(ctx).getInt("x", 0) // dp from the centre
    fun y(ctx: Context) = prefs(ctx).getInt("y", -1) // dp from the top, -1 = the very top

    fun height(ctx: Context) = prefs(ctx).getInt("height", 34) // dp, collapsed
    fun round(ctx: Context) = prefs(ctx).getInt("round", 100) // % of the shape's usual radius
    fun maxWidth(ctx: Context) = prefs(ctx).getInt("maxw", 90) // % of screen, expanded

    fun reset(ctx: Context) {
        prefs(ctx).edit().remove("width").remove("height").remove("x").remove("y").remove("round").remove("maxw").apply()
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

    override fun onDraw(canvas: Canvas) {
        val w = width / 7f
        val t = (SystemClock.uptimeMillis() % 1_000_000) / 1000f
        for (i in 0..3) {
            val h = height * if (playing) 0.25f + 0.75f * abs(sin(t * speeds[i] + i)) else 0.25f
            canvas.drawRoundRect(i * 2 * w, (height - h) / 2, i * 2 * w + w, (height + h) / 2, w / 2, w / 2, paint)
        }
        if (playing) postInvalidateOnAnimation()
    }
}

/** Song progress; tap or drag and release to seek. */
private class Progress(ctx: Context, private val player: Player, private val tint: Int, private val used: () -> Unit) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val line = height / 6f
        val top = (height - line) / 2
        val done = if (player.duration > 0) (player.currentPosition.toFloat() / player.duration).coerceIn(0f, 1f) else 0f
        paint.color = 0x40FFFFFF
        canvas.drawRoundRect(0f, top, width.toFloat(), top + line, line, line, paint)
        paint.color = tint
        canvas.drawRoundRect(0f, top, width * done, top + line, line, line, paint)
        postInvalidateDelayed(500)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        used()
        if (event.action == MotionEvent.ACTION_UP && player.duration > 0) {
            player.seekTo((player.duration * (event.x / width).coerceIn(0f, 1f)).toLong())
            invalidate()
        }
        return true
    }
}

/** The overlay itself: a small pill near the top that opens into a mini player when tapped. */
class FloatingIsland(private val ctx: Context, private val player: Player) {
    private var host: Context = ctx // the accessibility service when it is on, so the window can cover the status bar
    private var wm = ctx.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private var root: FrameLayout? = null // the overlay window
    private var body: FrameLayout? = null // the black shape that morphs inside it
    private var morph: ValueAnimator? = null
    private var shownExpanded = false
    private var corners = 0f to 0f // top, bottom radius on screen
    private var fade = 1f // content alpha while morphing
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

    init {
        player.addListener(listener)
        IslandPref.onChange = { main.post { update() } }
        update()
    }

    fun release() {
        IslandPref.onChange = null
        player.removeListener(listener)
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

    private fun hide() {
        stopMorph()
        val window = root ?: return
        val box = body
        root = null
        body = null
        val manager = wm
        val remove = Runnable { runCatching { manager.removeView(window) } }
        if (box == null) {
            remove.run()
            return
        }
        box.pivotX = box.width / 2f
        box.pivotY = 0f
        box.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(160).withEndAction(remove).start()
    }

    private fun update() {
        val next: Context = IslandService.instance ?: ctx
        if (next !== host) {
            // a window has to be removed by the manager that added it, so rebuild on a switch
            stopMorph()
            root?.let { runCatching { wm.removeViewImmediate(it) } }
            root = null
            body = null
            host = next
            wm = next.getSystemService(WindowManager::class.java)
        }
        val wanted = IslandPref.enabled(ctx) && (IslandService.instance != null || Settings.canDrawOverlays(ctx)) &&
            (IslandPref.preview || expanded || (player.playWhenReady && player.mediaItemCount > 0))
        if (!wanted) {
            hide()
            return
        }
        loadArt()
        val width = when {
            expanded -> ctx.resources.displayMetrics.widthPixels * IslandPref.maxWidth(ctx) / 100
            IslandPref.shape(ctx) == IslandPref.DROP -> dp(44)
            else -> dp(IslandPref.width(ctx))
        }
        // content is laid out at its final size, so nothing reflows while the shape morphs
        val content = LinearLayout(ctx)
        if (expanded) fillExpanded(content) else fillCollapsed(content)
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
            newWindow.addView(newBox, FrameLayout.LayoutParams(width, height, top))
            runCatching {
                wm.addView(newWindow, params(width, WindowManager.LayoutParams.WRAP_CONTENT))
                root = newWindow
                body = newBox
                shownExpanded = expanded
                fade = 1f
                newBox.alpha = 0f
                newBox.scaleX = 0.6f
                newBox.scaleY = 0.6f
                newBox.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
            }
            return
        }
        box.removeAllViews()
        content.alpha = fade
        box.addView(content, FrameLayout.LayoutParams(width, height, top))
        if (expanded != shownExpanded) {
            shownExpanded = expanded
            morphTo(window, box, width, height)
        } else if (morph == null) {
            settle(window, box, width, height)
        }
    }

    private fun settle(window: View, box: FrameLayout, width: Int, height: Int) {
        fade = 1f
        box.getChildAt(0)?.alpha = 1f
        box.layoutParams = box.layoutParams.apply {
            this.width = width
            this.height = height
        }
        corners = radii()
        box.background = shape(corners)
        runCatching { wm.updateViewLayout(window, params(width, WindowManager.LayoutParams.WRAP_CONTENT)) }
    }

    private fun morphTo(window: View, box: FrameLayout, width: Int, height: Int) {
        stopMorph()
        val fromWidth = box.layoutParams.width
        val fromHeight = box.layoutParams.height
        val from = corners
        val to = radii()
        // grow the window once (with room for the bounce) instead of resizing it every frame
        runCatching {
            wm.updateViewLayout(
                window,
                params((maxOf(fromWidth, width) * 1.1f).toInt(), (maxOf(fromHeight, height) * 1.1f).toInt()),
            )
        }
        fade = 0f
        box.getChildAt(0)?.alpha = 0f
        val curve = if (expanded) OvershootInterpolator(0.9f) else PathInterpolator(0.2f, 0f, 0f, 1f)
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = if (expanded) 420L else 320L
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener {
            val time = it.animatedFraction
            val t = curve.getInterpolation(time)
            box.layoutParams = box.layoutParams.apply {
                this.width = mix(fromWidth.toFloat(), width.toFloat(), t).toInt()
                this.height = mix(fromHeight.toFloat(), height.toFloat(), t).toInt()
            }
            corners = mix(from.first, to.first, t).coerceAtLeast(0f) to mix(from.second, to.second, t).coerceAtLeast(0f)
            box.background = shape(corners)
            fade = ((time - 0.3f) / 0.5f).coerceIn(0f, 1f)
            box.getChildAt(0)?.alpha = fade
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
        p.x = dp(IslandPref.x(ctx))
        val y = IslandPref.y(ctx)
        p.y = dp(if (y < 0) 0 else y) // very top by default
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return p
    }

    private fun radii(): Pair<Float, Float> {
        val k = IslandPref.round(ctx) / 100f
        return when (IslandPref.shape(ctx)) {
            IslandPref.NOTCH -> 0f to dp(18) * k
            IslandPref.DROP -> dp(6) * k to dp(40) * k
            else -> (dp(if (expanded) 28 else maxOf(20, IslandPref.height(ctx) / 2)) * k).let { it to it }
        }
    }

    /** A bright colour taken from the cover, white for grey or missing art. */
    private fun tint(): Int = runCatching {
        val hsv = FloatArray(3)
        Color.colorToHSV(Bitmap.createScaledBitmap(art!!, 1, 1, true).getPixel(0, 0), hsv)
        if (hsv[1] < 0.1f) Color.WHITE else Color.HSVToColor(floatArrayOf(hsv[0], maxOf(hsv[1], 0.45f), maxOf(hsv[2], 0.9f)))
    }.getOrDefault(Color.WHITE)

    private fun shape(radius: Pair<Float, Float>) = GradientDrawable().apply {
        setColor(Color.BLACK)
        val (top, bottom) = radius
        cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
    }

    private fun cover(size: Int) = ImageView(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        scaleType = ImageView.ScaleType.CENTER_CROP
        val a = art
        if (a != null) setImageBitmap(a) else setImageResource(R.drawable.amusic_icon)
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, view.width / 2f)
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
        view.setPadding(dp(8), dp(5), dp(10), dp(5))
        view.addView(cover((IslandPref.height(ctx) - 10).coerceIn(18, 40)))
        if (IslandPref.shape(ctx) == IslandPref.DROP) {
            view.gravity = Gravity.CENTER
            view.setPadding(dp(8), dp(8), dp(8), dp(12))
        } else {
            view.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            view.addView(Bars(ctx, tint(), player.isPlaying), LinearLayout.LayoutParams(dp(18), dp(14)))
        }
        view.setOnClickListener {
            expanded = true
            update()
            keepOpen()
        }
        // swipe left for the next song, right for the previous one
        var downX = 0f
        view.setOnTouchListener { v, e ->
            if (e.action == MotionEvent.ACTION_DOWN) downX = e.rawX
            if (e.action == MotionEvent.ACTION_UP) {
                val dx = e.rawX - downX
                if (abs(dx) < dp(30)) v.performClick() else if (dx < 0) player.seekToNext() else player.seekToPrevious()
            }
            true
        }
    }

    private fun keepOpen() {
        main.removeCallbacks(collapse)
        main.postDelayed(collapse, 5000)
    }

    private fun fillExpanded(view: LinearLayout) {
        view.orientation = LinearLayout.VERTICAL
        view.setPadding(dp(16), dp(14), dp(16), dp(8))
        view.setOnClickListener {
            main.removeCallbacks(collapse)
            collapse.run()
        }

        val top = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(cover(48).apply {
            // tapping the cover opens the app
            setOnClickListener {
                ctx.startActivity(
                    Intent(ctx, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
                main.removeCallbacks(collapse)
                collapse.run()
            }
        })
        val meta = player.mediaMetadata
        val text = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        text.addView(label(meta.title ?: "Amusic", 15f, Color.WHITE))
        text.addView(label(meta.artist ?: "", 12f, 0xFFAAAAAA.toInt()))
        top.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        view.addView(top)
        view.addView(
            Progress(ctx, player, tint()) { keepOpen() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(22)).apply { topMargin = dp(6) },
        )

        val buttons = LinearLayout(ctx).apply { gravity = Gravity.CENTER }
        fun button(icon: Int, name: String, action: () -> Unit) = ImageView(ctx).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            contentDescription = name
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setOnClickListener {
                action()
                keepOpen()
            }
        }
        buttons.addView(button(android.R.drawable.ic_media_previous, "Previous") { player.seekToPrevious() })
        val playing = player.playWhenReady
        buttons.addView(
            button(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (playing) "Pause" else "Play") {
                if (player.playWhenReady) player.pause() else player.play()
            },
        )
        buttons.addView(button(android.R.drawable.ic_media_next, "Next") { player.seekToNext() })
        view.addView(buttons)
    }

    private fun loadArt() {
        val meta = player.mediaMetadata
        val uri: Uri? = meta.artworkUri
        val key = "${player.currentMediaItem?.mediaId}|$uri|${meta.artworkData?.size}"
        if (key == artKey) return
        artKey = key
        art = null
        artJob?.cancel()
        artJob = scope.launch {
            val data = meta.artworkData
            val loaded = runCatching {
                when {
                    data != null -> BitmapFactory.decodeByteArray(data, 0, data.size)
                    uri == null -> null
                    uri.scheme?.startsWith("http") == true -> Covers.fromUrl(ctx, uri.toString(), 160)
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
