package com.akirou.amusic

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Two cards over whatever is on screen (a game, say): the playing cover with its bars, and a
 * search below. Tap a song to play it now, or + to play it next. Tapping outside, back, or
 * the top card closes it.
 */
class IslandSearch(private val ctx: Context, private val player: Player) {
    private var window: View? = null
    private var manager: WindowManager? = null
    private var header: LinearLayout? = null
    private var scope = MainScope()
    private var job: Job? = null
    var onClose: (() -> Unit)? = null
    val isOpen get() = window != null

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun card() = round(0xFF000000.toInt(), 28).apply { setStroke(dp(1), 0x22FFFFFF) }

    private fun text(value: CharSequence, size: Float, color: Int) = TextView(ctx).apply {
        text = value
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    /** Fills the top card with the playing song's cover and bars. */
    fun now(cover: View, bars: View) {
        val top = header ?: return
        top.removeAllViews()
        top.addView(cover)
        top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(bars, LinearLayout.LayoutParams(dp(24), dp(20)).apply { marginEnd = dp(6) })
    }

    fun dismiss() {
        scope.cancel()
        val view = window ?: return
        window = null
        header = null
        ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
        runCatching { manager?.removeView(view) }
        onClose?.invoke()
    }

    /** [host] is the accessibility service when it is on, so the panel can sit over everything. */
    fun show(host: Context) {
        dismiss()
        scope = MainScope()
        val metrics = ctx.resources.displayMetrics
        val landscape = metrics.widthPixels > metrics.heightPixels
        val results = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(host).apply {
            addView(results)
            visibility = View.GONE
            isVerticalScrollBarEnabled = false
        }
        val status = text("Tap a song to play, + to play next", 12f, 0xFF888888.toInt()).apply {
            maxLines = 3
            setPadding(dp(10), dp(10), dp(10), dp(4))
        }
        val field = EditText(host).apply {
            hint = "Search songs"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF888888.toInt())
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            // no full screen keyboard in landscape games
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = round(0xFF1C1C1E.toInt(), 22)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
            compoundDrawableTintList = ColorStateList.valueOf(0xFF888888.toInt())
            compoundDrawablePadding = dp(8)
        }

        fun clear() {
            results.removeAllViews()
            scroll.visibility = View.GONE
        }

        fun search(query: String, wait: Long) {
            job?.cancel()
            if (query.isBlank()) {
                clear()
                status.text = "Tap a song to play, + to play next"
                return
            }
            job = scope.launch {
                delay(wait)
                status.text = "Searching…"
                var error = ""
                val found = try {
                    NewPipeResolver.searchSongs(query)
                } catch (e: CancellationException) {
                    throw e // newer typing replaced this search: not an error
                } catch (e: Exception) {
                    error = "${e.javaClass.simpleName} ${e.message.orEmpty().take(120)}"
                    null
                }
                clear()
                status.text = when {
                    found == null -> "Could not search: $error"
                    found.isEmpty() -> "Nothing found"
                    else -> "Tap a song to play, + to play next"
                }
                found.orEmpty().take(15).forEach { r ->
                    fun add(now: Boolean) {
                        status.text = "Loading ${r.title}…"
                        // not tied to the search job, so typing again does not drop the pick
                        scope.launch {
                            val song = runCatching { NewPipeResolver.resolveAudio(r.key, r.subtitle) }.getOrNull()
                            if (song == null) {
                                status.text = "Could not load ${r.title}"
                                return@launch
                            }
                            queue(song, now)
                            status.text = if (now) "Playing ${song.title}" else "Playing next: ${song.title}"
                        }
                    }
                    val row = LinearLayout(host).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(6), dp(6), dp(2), dp(6))
                        setOnClickListener { add(true) }
                    }
                    val art = ImageView(host).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = round(0xFF1C1C1E.toInt(), 10)
                        clipToOutline = true
                    }
                    if (r.art.isNotEmpty()) {
                        scope.launch {
                            runCatching { Covers.fromUrl(ctx, r.art, 120) }.getOrNull()?.let { art.setImageBitmap(it) }
                        }
                    }
                    row.addView(art, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
                    val names = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
                    names.addView(text(r.title, 14f, Color.WHITE))
                    names.addView(text(r.subtitle, 12f, 0xFF999999.toInt()))
                    row.addView(names, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    val plus = text("+", 20f, Color.WHITE).apply {
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                        background = round(0xFF222222.toInt(), 18)
                        contentDescription = "Play next"
                        setOnClickListener { add(false) }
                    }
                    row.addView(plus, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(8) })
                    results.addView(row)
                }
                if (results.childCount > 0) scroll.visibility = View.VISIBLE
            }
        }

        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = search(s?.toString().orEmpty(), 600)
        })
        field.setOnEditorActionListener { _, _, _ ->
            search(field.text.toString(), 0)
            ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
            true
        }

        val panel = object : LinearLayout(host) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setOnTouchListener { _, e ->
                val outside = e.actionMasked == MotionEvent.ACTION_OUTSIDE
                if (outside) dismiss()
                outside
            }
        }
        val top = LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = card()
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minimumHeight = dp(64)
            setOnClickListener { dismiss() }
        }
        val body = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = card()
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }
        body.addView(field)
        body.addView(status)
        // short enough to stay clear of the keyboard, in landscape too
        val tall = if (landscape) metrics.heightPixels / 5 else minOf(dp(280), metrics.heightPixels * 3 / 10)
        body.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tall))
        panel.addView(top)
        panel.addView(
            body,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) },
        )

        val params = WindowManager.LayoutParams(
            minOf(metrics.widthPixels - dp(24), dp(420)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (host is IslandService) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // focusable for the keyboard; touches outside still reach the game
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(8)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        val wm = host.getSystemService(WindowManager::class.java)
        runCatching {
            wm.addView(panel, params)
            window = panel
            header = top
            manager = wm
            field.requestFocus()
            field.postDelayed({
                ctx.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
            }, 200)
        }
    }

    private fun queue(song: Song, now: Boolean) {
        val item = MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(song.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .setArtworkUri(if (song.art.isNotEmpty()) android.net.Uri.parse(song.art) else null)
                    .setDurationMs(song.durationMs.takeIf { it > 0L })
                    .setExtras(Bundle().apply { putString("vid", song.vid) })
                    .build(),
            )
            .build()
        val at = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
        player.addMediaItem(at, item)
        if (now || player.mediaItemCount == 1) {
            player.seekTo(at, 0L)
            player.prepare()
            player.play()
        }
    }
}
