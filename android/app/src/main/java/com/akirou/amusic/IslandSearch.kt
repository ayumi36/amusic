package com.akirou.amusic

import android.content.Context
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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A small search panel over whatever is on screen (a game, say): tap a song to play it now,
 * or + to play it next. Tapping outside or pressing back closes it.
 */
class IslandSearch(private val ctx: Context, private val player: Player) {
    private var window: View? = null
    private var manager: WindowManager? = null
    private var scope = MainScope()
    private var job: Job? = null
    var onClose: (() -> Unit)? = null
    val isOpen get() = window != null

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun text(value: CharSequence, size: Float, color: Int) = TextView(ctx).apply {
        text = value
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    fun dismiss() {
        scope.cancel()
        val view = window ?: return
        window = null
        ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
        runCatching { manager?.removeView(view) }
        onClose?.invoke()
    }

    /** [host] is the accessibility service when it is on, so the panel can sit over everything. */
    fun show(host: Context) {
        dismiss()
        scope = MainScope()
        val results = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        val status = text("Search a song", 13f, 0xFF999999.toInt()).apply { setPadding(dp(6), dp(10), dp(6), dp(4)) }
        val field = EditText(host).apply {
            hint = "Search songs"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF888888.toInt())
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            // no full screen keyboard in landscape games
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = round(0xFF1F1F1F.toInt(), 22)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }

        fun search(query: String, wait: Long) {
            job?.cancel()
            if (query.isBlank()) {
                results.removeAllViews()
                status.text = "Search a song"
                return
            }
            job = scope.launch {
                delay(wait)
                status.text = "Searching…"
                val found = runCatching { NewPipeResolver.searchSongs(query) }.getOrNull()
                results.removeAllViews()
                status.text = when {
                    found == null -> "Could not search. Check your internet."
                    found.isEmpty() -> "Nothing found"
                    else -> "Tap to play, + to play next"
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
                        setPadding(dp(6), dp(7), 0, dp(7))
                        setOnClickListener { add(true) }
                    }
                    val names = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
                    names.addView(text(r.title, 14f, Color.WHITE))
                    names.addView(text(r.subtitle, 12f, 0xFF999999.toInt()))
                    row.addView(names, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    val plus = text("+", 22f, Color.WHITE).apply {
                        gravity = Gravity.CENTER
                        contentDescription = "Play next"
                        setOnClickListener { add(false) }
                    }
                    row.addView(plus, LinearLayout.LayoutParams(dp(44), dp(40)))
                    results.addView(row)
                }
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
            background = round(Color.BLACK, 28)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnTouchListener { _, e ->
                val outside = e.actionMasked == MotionEvent.ACTION_OUTSIDE
                if (outside) dismiss()
                outside
            }
        }
        val metrics = ctx.resources.displayMetrics
        panel.addView(field)
        panel.addView(status)
        // short enough to stay clear of the keyboard, in landscape too
        panel.addView(
            ScrollView(host).apply { addView(results) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, minOf(dp(280), metrics.heightPixels * 3 / 10)),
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
