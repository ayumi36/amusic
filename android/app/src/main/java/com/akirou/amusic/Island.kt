package com.akirou.amusic

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
    fun shape(ctx: Context) = prefs(ctx).getInt("shape", PILL)
    fun width(ctx: Context) = prefs(ctx).getInt("width", 110) // dp
    fun x(ctx: Context) = prefs(ctx).getInt("x", 0) // dp from the centre
    fun y(ctx: Context) = prefs(ctx).getInt("y", -1) // dp from the top, -1 = just under the status bar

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

/** The overlay itself: a small pill near the top that opens into a mini player when tapped. */
class FloatingIsland(private val ctx: Context, private val player: Player) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private var root: LinearLayout? = null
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

    private fun hide() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }

    private fun update() {
        val wanted = IslandPref.enabled(ctx) && Settings.canDrawOverlays(ctx) &&
            (IslandPref.preview || expanded || (player.playWhenReady && player.mediaItemCount > 0))
        if (!wanted) {
            hide()
            return
        }
        loadArt()
        val view = root ?: LinearLayout(ctx)
        view.removeAllViews()
        view.background = shape()
        if (expanded) fillExpanded(view) else fillCollapsed(view)
        val params = params()
        runCatching {
            if (root == null) {
                wm.addView(view, params)
                root = view
            } else {
                wm.updateViewLayout(view, params)
            }
        }
    }

    private fun params(): WindowManager.LayoutParams {
        val kind = IslandPref.shape(ctx)
        val width = when {
            expanded -> dp(320)
            kind == IslandPref.DROP -> dp(44)
            else -> dp(IslandPref.width(ctx))
        }
        val p = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        p.x = dp(IslandPref.x(ctx))
        val y = IslandPref.y(ctx)
        p.y = dp(if (y < 0) IslandPref.statusBarDp(ctx) else y)
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return p
    }

    private fun shape() = GradientDrawable().apply {
        setColor(Color.BLACK)
        val full = dp(40).toFloat()
        val (top, bottom) = when {
            IslandPref.shape(ctx) == IslandPref.NOTCH -> 0f to dp(18).toFloat()
            IslandPref.shape(ctx) == IslandPref.DROP -> dp(6).toFloat() to full
            else -> dp(if (expanded) 28 else 40).toFloat().let { it to it }
        }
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
        view.addView(cover(24))
        if (IslandPref.shape(ctx) == IslandPref.DROP) {
            view.gravity = Gravity.CENTER
            view.setPadding(dp(8), dp(8), dp(8), dp(12))
        } else {
            view.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            view.addView(label("\u266B", 14f, 0xFF8B7CFF.toInt()))
        }
        view.setOnClickListener {
            expanded = true
            update()
            keepOpen()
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
