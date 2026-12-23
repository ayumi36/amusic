package com.akirou.amusic

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The expanded island split in two: its top stays as it was, and the lower part drips off and
 * becomes the queue (tap to play, "−" to remove, drag the handle to reorder). "+" turns the
 * queue's header into a search pill. Tapping outside or back closes it.
 */
class IslandSearch(private val ctx: Context, private val player: Player) {
    /** Where the expanded island was, in pixels, so the split starts exactly on top of it. */
    class Frame(
        val width: Int, val x: Int, val y: Int,
        val topRadius: Float, val radius: Float,
        val topPad: Int, val topHeight: Int, val bottomHeight: Int,
    )

    private var window: LiquidBox? = null
    private var shell: View? = null // the side panel slides inside this still window, so closing doesn't flicker
    private var manager: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null
    private var header: LinearLayout? = null
    private var bar: LinearLayout? = null
    private var list: LinearLayout? = null
    private var scroll: ScrollView? = null
    private var scope = MainScope()
    private var job: Job? = null
    private var anim: ValueAnimator? = null
    private var searching = false
    private var closing = false
    private var dragging = false
    private var side = false // in games the queue is a panel on the right edge
    private var shown = "" // the queue on screen, so unrelated player events don't rebuild it
    private val covers = LruCache<String, android.graphics.Bitmap>(80)
    private var listHeight = 0
    var onClose: (() -> Unit)? = null
    var accent: () -> Int = { Color.WHITE } // the cover's colour, for the playing song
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

    private fun chip(value: String, name: String, action: () -> Unit) = text(value, 20f, Color.WHITE).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        background = round(0xFF222222.toInt(), 18)
        contentDescription = name
        setOnClickListener { action() }
    }

    /** The island's own top row, so the upper card looks exactly as before. */
    fun now(row: View) {
        val top = header ?: return
        top.removeAllViews()
        top.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /** Both cards morph together into the small island, then hand back to it. [instant] skips that. */
    fun dismiss(instant: Boolean = false) {
        val view = window
        val target = if (!instant && view != null && !side) pill?.invoke() else null
        if (!instant && view != null && side) {
            if (closing) return
            closing = true
            job?.cancel()
            ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
            setFocusable(false)
            view.animate().translationX(view.width.toFloat()).alpha(0f).setDuration(220)
                .withEndAction { if (window === view) finish(handOver = false) }.start()
            return
        }
        if (view != null && target != null) {
            if (closing) return
            closing = true
            anim?.cancel()
            job?.cancel()
            ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
            setFocusable(false) // the game gets focus back at once
            view.target = target
            val run = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 420L
                interpolator = android.view.animation.PathInterpolator(0.3f, 0f, 0.1f, 1f)
                addUpdateListener { view.morphTo(it.animatedValue as Float) }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: android.animation.Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (!cancelled) finish(handOver = true)
                    }
                })
            }
            anim = run
            run.start()
            return
        }
        finish(handOver = false)
    }

    /** [handOver] keeps the morphed shape up until the real island has been drawn over it. */
    private fun finish(handOver: Boolean) {
        val running = anim
        anim = null
        running?.cancel()
        scope.cancel()
        val view = window ?: return
        val owner = manager
        window = null
        header = null
        bar = null
        list = null
        scroll = null
        closing = false
        dragging = false
        searching = false
        ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
        val root = shell ?: view
        shell = null
        val remove = Runnable { runCatching { owner?.removeView(root) } }
        onClose?.invoke()
        // the same black shape lies underneath, so this fade can't be seen
        if (handOver) view.animate().alpha(0f).setStartDelay(80).setDuration(120).withEndAction(remove).start() else remove.run()
    }

    /** The small island as it will be: size, offset from the screen centre and top, corner radii. */
    class Pill(val width: Int, val height: Int, val x: Int, val y: Int, val top: Float, val bottom: Float)

    var pill: (() -> Pill)? = null

    /** [host] is the accessibility service when it is on, so the panel can sit over everything. */
    fun show(host: Context, frame: Frame) {
        dismiss(instant = true)
        scope = MainScope()
        shown = ""
        val metrics = ctx.resources.displayMetrics
        side = metrics.widthPixels > metrics.heightPixels
        if (side) return showSide(host, frame)
        // whatever room is left under the top card, without going behind the keyboard
        listHeight = minOf(dp(290), maxOf(dp(96), metrics.heightPixels * 6 / 10 - frame.topHeight - dp(70)))

        val box = LiquidBox(host, frame)
        val top = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), frame.topPad, dp(16), 0)
        }
        val head = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
        val rows = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        val scroller = ScrollView(host).apply {
            addView(rows)
            isVerticalScrollBarEnabled = false
        }
        val panel = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
            clipToPadding = true
        }
        panel.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))
        panel.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listHeight))
        box.addView(top, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, frame.topHeight))
        // laid out at its final size once: the split only moves and clips, so nothing is resized per frame
        box.addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(16) + dp(44) + listHeight))
        box.setPadding(0, 0, 0, dp(16)) // room for the gap and its bounce

        val p = WindowManager.LayoutParams(
            frame.width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (host is IslandService) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // no focus until searching, so the game keeps it; touches outside still reach the game
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                // a window added by hand is drawn in software without this, which stutters
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = frame.x
            y = frame.y
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val wm = host.getSystemService(WindowManager::class.java)
        runCatching {
            wm.addView(box, p)
            window = box
            manager = wm
            params = p
            header = top
            bar = head
            list = rows
            scroll = scroller
            showQueue()
            drip(box, panel, frame)
        }
    }

    /** Landscape has height for neither the split nor a long list under it: slide in from the right. */
    private fun showSide(host: Context, frame: Frame) {
        val metrics = ctx.resources.displayMetrics
        val width = minOf(dp(300), metrics.widthPixels / 2)
        val height = metrics.heightPixels - dp(16)
        listHeight = height - dp(60)
        val box = LiquidBox(host, frame)
        val head = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
        val rows = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        val scroller = ScrollView(host).apply {
            addView(rows)
            isVerticalScrollBarEnabled = false
        }
        box.setPadding(dp(10), dp(6), dp(10), dp(10))
        box.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))
        box.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listHeight))
        val p = WindowManager.LayoutParams(
            width,
            height,
            if (host is IslandService) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.RIGHT
            x = dp(8)
            y = dp(8)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        val wm = host.getSystemService(WindowManager::class.java)
        val still = android.widget.FrameLayout(host)
        still.addView(box, android.widget.FrameLayout.LayoutParams(width, height))
        still.setOnTouchListener { _, e ->
            val outside = e.actionMasked == MotionEvent.ACTION_OUTSIDE
            if (outside) dismiss()
            outside
        }
        p.windowAnimations = 0
        runCatching {
            wm.addView(still, p)
            shell = still
            window = box
            manager = wm
            params = p
            header = LinearLayout(host) // the song stays on the island's side, not in this panel
            bar = head
            list = rows
            scroll = scroller
            showQueue()
            box.translationX = width.toFloat()
            box.animate().translationX(0f).setDuration(280)
                .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
        }
    }

    private fun drip(box: LiquidBox, panel: LinearLayout, frame: Frame) {
        val full = dp(16) + dp(44) + listHeight
        fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
        fun smooth(t: Float) = t * t * (3 - 2 * t)
        val clip = android.graphics.Rect()
        fun frameAt(t: Float) {
            box.progress = t
            // a damped spring: stretches a little past, then settles
            val pull = part(t, 0f, 0.9f)
            val spring = 1f - kotlin.math.exp(-5f * pull) * kotlin.math.cos(7f * pull)
            val rest = 1f - part(t, 0.12f, 1f)
            val height = frame.bottomHeight + (full - frame.bottomHeight) * (1f - rest * rest * rest)
            panel.translationY = dp(10) * spring
            clip.set(0, 0, frame.width, height.toInt())
            panel.clipBounds = clip
            box.lowHeight = height
            panel.alpha = smooth(part(t, 0.25f, 0.8f))
            box.invalidate()
        }
        panel.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        frameAt(0f)
        val run = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560L
            interpolator = LinearInterpolator()
            addUpdateListener { frameAt(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    panel.setLayerType(View.LAYER_TYPE_NONE, null)
                }
            })
        }
        anim = run
        // start after the rows are laid out, so the first frames are not spent on that
        box.post { if (window === box) run.start() }
    }

    /** Redraws the queue if it changed. */
    fun refresh() {
        if (window != null && !closing && !searching && !dragging) fillQueue()
    }

    private fun showQueue() {
        val head = bar ?: return
        val view = window ?: return
        searching = false
        job?.cancel()
        ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
        setFocusable(false)
        header?.visibility = View.VISIBLE
        head.removeAllViews()
        val count = player.mediaItemCount
        val title = LinearLayout(head.context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
            addView(text("Queue", 16f, Color.WHITE).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD })
            addView(text(if (count == 1) "1 song" else "$count songs", 11f, 0xFF8E8E93.toInt()))
        }
        head.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(chip("+", "Add songs") { showSearch() }, LinearLayout.LayoutParams(dp(32), dp(32)))
        head.addView(chip("\u00D7", "Close queue") { dismiss() }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(8) })
        shown = ""
        fillQueue()
    }

    private fun setFocusable(on: Boolean) {
        val p = params ?: return
        val view = window ?: return
        p.flags = if (on) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        runCatching { manager?.updateViewLayout(shell ?: view, p) }
    }

    private fun art(item: MediaItem?, url: String = ""): ImageView {
        val image = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = round(0xFF1C1C1E.toInt(), 12)
            clipToOutline = true
        }
        val key = item?.mediaId ?: url
        covers.get(key)?.let {
            image.setImageBitmap(it)
            return image
        }
        val meta = item?.mediaMetadata
        val uri = meta?.artworkUri ?: url.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
        scope.launch {
            val loaded = runCatching {
                val data = meta?.artworkData
                val id = item?.mediaId?.toLongOrNull()
                when {
                    data != null -> BitmapFactory.decodeByteArray(data, 0, data.size)
                    uri?.scheme?.startsWith("http") == true -> Covers.fromUrl(ctx, uri.toString(), 120)
                    id != null -> Covers.load(
                        ctx,
                        Song(
                            id = id,
                            title = meta?.title?.toString().orEmpty(),
                            artist = meta?.artist?.toString().orEmpty(),
                            album = meta?.albumTitle?.toString().orEmpty(),
                            albumId = -1L,
                            durationMs = 0L,
                            uri = item?.localConfiguration?.uri ?: Uri.parse("content://media/external/audio/media/$id"),
                            dateAdded = 0L,
                        ),
                        120,
                    )
                    uri == null -> null
                    else -> withContext(Dispatchers.IO) { ctx.contentResolver.loadThumbnail(uri, Size(120, 120), null) }
                }
            }.getOrNull()
            if (loaded != null) {
                covers.put(key, loaded)
                image.setImageBitmap(loaded)
            }
        }
        return image
    }

    private fun names(title: CharSequence, subtitle: CharSequence, color: Int) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(title, 13.5f, color))
        addView(text(subtitle, 11.5f, 0xFF8E8E93.toInt()))
    }

    private fun row(cover: View, names: View) = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, 0, 0)
        addView(cover, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(12) })
        addView(names, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun fillQueue() {
        val rows = list ?: return
        val count = player.mediaItemCount
        val current = player.currentMediaItemIndex
        // a long library queue would be too many views: start just before the current song
        val first = maxOf(0, current - 2)
        val last = minOf(count, first + 60)
        val color = accent()
        val state = (first until last).joinToString("|") { player.getMediaItemAt(it).mediaId } + "@$current/$count/$color/${player.isPlaying}"
        if (state == shown) return
        shown = state
        rows.removeAllViews()
        if (count == 0) {
            rows.addView(text("Queue is empty. Tap + to add songs.", 13f, 0xFF888888.toInt()).apply { setPadding(dp(8), dp(12), 0, 0) })
            return
        }
        for (i in first until last) {
            val item = player.getMediaItemAt(i)
            val meta = item.mediaMetadata
            val row = row(
                art(item),
                names(
                    meta.title ?: "Unknown",
                    meta.artist?.toString()?.removeSuffix(" - Topic") ?: "",
                    if (i == current) color else Color.WHITE,
                ),
            )
            if (i == current) {
                // tinted with the cover's colour, with the same little bars as in the app
                row.background = round((color and 0x00FFFFFF) or 0x26000000, 14)
                row.addView(RowBars(row.context, color, player.isPlaying), LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginStart = dp(8) })
            }
            row.setOnClickListener {
                player.seekTo(i, 0L)
                player.play()
            }
            row.addView(
                text("\u00D7", 19f, 0xFF8E8E93.toInt()).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "Remove"
                    setOnClickListener {
                        player.removeMediaItem(i)
                        refresh()
                    }
                },
                LinearLayout.LayoutParams(dp(30), dp(48)).apply { marginStart = dp(4) },
            )
            val handle = text("\u2261", 19f, 0xFF636366.toInt()).apply {
                gravity = Gravity.CENTER
                contentDescription = "Drag to reorder"
            }
            drag(handle, row, rows, i - first, first)
            row.addView(handle, LinearLayout.LayoutParams(dp(32), dp(48)))
            rows.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)))
        }
    }

    /** Pull a row up or down by its handle; the others make way. */
    private fun drag(handle: View, row: View, rows: LinearLayout, at: Int, first: Int) {
        var downY = 0f
        var downScroll = 0
        var to = at
        handle.setOnTouchListener { v, e ->
            val scroller = scroll ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    downY = e.rawY
                    downScroll = scroller.scrollY
                    to = at
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    row.translationZ = dp(4).toFloat()
                    row.background = round(0xFF222222.toInt(), 18)
                }
                MotionEvent.ACTION_MOVE -> {
                    val spot = IntArray(2)
                    scroller.getLocationOnScreen(spot)
                    if (e.rawY < spot[1] + dp(30)) scroller.scrollBy(0, -dp(8))
                    if (e.rawY > spot[1] + scroller.height - dp(30)) scroller.scrollBy(0, dp(8))
                    val height = row.height.coerceAtLeast(1)
                    val dy = (e.rawY - downY + scroller.scrollY - downScroll)
                        .coerceIn((-at * height).toFloat(), ((rows.childCount - 1 - at) * height).toFloat())
                    row.translationY = dy
                    val next = at + Math.round(dy / height)
                    if (next != to) {
                        to = next
                        for (j in 0 until rows.childCount) {
                            if (j == at) continue
                            val shift = when {
                                j in (at + 1)..to -> -height
                                j in to until at -> height
                                else -> 0
                            }
                            rows.getChildAt(j).animate().translationY(shift.toFloat()).setDuration(140).start()
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    val from = first + at
                    val dest = first + to
                    if (e.actionMasked == MotionEvent.ACTION_UP && from != dest && from < player.mediaItemCount && dest < player.mediaItemCount) {
                        player.moveMediaItem(from, dest)
                    }
                    shown = "" // puts every row back in its place
                    rows.post { refresh() }
                }
            }
            true
        }
    }

    private fun showSearch() {
        val head = bar ?: return
        val rows = list ?: return
        searching = true
        setFocusable(true)
        val metrics = ctx.resources.displayMetrics
        // landscape has no room for the top card and the keyboard together
        if (metrics.widthPixels > metrics.heightPixels) header?.visibility = View.INVISIBLE
        rows.removeAllViews()
        head.removeAllViews()
        val field = EditText(head.context).apply {
            hint = "Search songs"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF888888.toInt())
            textSize = 14f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            // no full screen keyboard in landscape games
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = round(0xFF1C1C1E.toInt(), 20)
            setPadding(dp(16), 0, dp(16), 0)
        }
        head.addView(field, LinearLayout.LayoutParams(0, dp(40), 1f))
        head.addView(chip("×", "Back to queue") { showQueue() }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(8) })

        // the same three dots the Search tab shows
        fun loading() {
            rows.removeAllViews()
            rows.addView(Dots(rows.context), LinearLayout.LayoutParams(dp(32), dp(8)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(28)
            })
        }

        fun note(value: String) {
            rows.removeAllViews()
            rows.addView(text(value, 13f, 0xFF888888.toInt()).apply {
                maxLines = 3
                setPadding(dp(8), dp(12), dp(8), 0)
            })
        }

        val adding = HashSet<String>() // picks still loading, so a second tap doesn't add them again

        fun search(query: String, wait: Long) {
            job?.cancel()
            if (query.isBlank()) {
                rows.removeAllViews()
                return
            }
            loading()
            job = scope.launch {
                delay(wait)
                var error = ""
                val found = try {
                    NewPipeResolver.searchSongs(query)
                } catch (e: CancellationException) {
                    throw e // newer typing replaced this search: not an error
                } catch (e: Exception) {
                    error = "${e.javaClass.simpleName} ${e.message.orEmpty().take(120)}"
                    null
                }
                if (found == null) return@launch note("Could not search: $error")
                if (found.isEmpty()) return@launch note("Nothing found")
                rows.removeAllViews()
                found.take(15).forEach { r ->
                    val names = names(r.title, r.subtitle, Color.WHITE)
                    val dots = Dots(rows.context).apply { visibility = View.GONE }
                    fun add(now: Boolean) {
                        if (!adding.add(r.key)) return
                        val status = names.getChildAt(1) as TextView
                        dots.visibility = View.VISIBLE
                        // not tied to the search job, so typing again does not drop the pick
                        scope.launch {
                            val song = runCatching { NewPipeResolver.resolveAudio(r.key, r.subtitle) }.getOrNull()
                            dots.visibility = View.GONE
                            adding.remove(r.key)
                            if (song == null) {
                                status.text = "Could not load"
                                return@launch
                            }
                            queue(song, now)
                            status.text = if (now) "Playing now" else "Added: plays next"
                        }
                    }
                    val row = row(art(null, r.art), names)
                    row.setOnClickListener { add(true) }
                    row.addView(dots, LinearLayout.LayoutParams(dp(24), dp(6)).apply { marginStart = dp(8) })
                    row.addView(chip("+", "Play next") { add(false) }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(8) })
                    rows.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)))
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
        field.postDelayed({
            field.requestFocus()
            ctx.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
        }, 150)
    }

    /** The app's EqBars: three bars that bounce while the song plays and rest when paused. */
    private class RowBars(context: Context, color: Int, private val playing: Boolean) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

        override fun onDraw(canvas: Canvas) {
            val now = android.os.SystemClock.uptimeMillis()
            val w = width / 5f
            for (i in 0 until 3) {
                val level = if (playing) {
                    val ms = intArrayOf(420, 310, 520)[i]
                    val phase = (now % (ms * 2)) / ms.toFloat()
                    val t = if (phase < 1f) phase else 2f - phase
                    0.2f + 0.8f * t * t * (3 - 2 * t)
                } else {
                    floatArrayOf(0.7f, 1f, 0.5f)[i]
                }
                canvas.drawRoundRect(i * 2 * w, height - height * level, i * 2 * w + w, height.toFloat(), w / 2, w / 2, paint)
            }
            if (playing) postInvalidateOnAnimation()
        }
    }

    /** Three dots that light up one after another, like DotsLoader in the app. */
    private class Dots(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8B7CFF.toInt() }

        override fun onDraw(canvas: Canvas) {
            val phase = (android.os.SystemClock.uptimeMillis() % 900) / 300f
            val r = height / 2f
            for (i in 0 until 3) {
                val gap = kotlin.math.abs(phase - i)
                val lit = (1f - minOf(gap, 3f - gap)).coerceAtLeast(0f)
                paint.alpha = (255 * (0.3f + 0.7f * lit)).toInt()
                canvas.drawCircle(r + i * r * 3f, r, r * (0.75f + 0.25f * lit), paint)
            }
            postInvalidateOnAnimation()
        }
    }

    /** Draws both black shapes and the liquid neck that joins them while they pull apart. */
    private inner class LiquidBox(host: Context, private val frame: Frame) : LinearLayout(host) {
        var progress = 0f
        var target: Pill? = null // set while closing
        private var closed = 0f

        fun morphTo(t: Float) {
            closed = t
            val end = target ?: return
            val fade = (1f - t * 3f).coerceAtLeast(0f)
            val left = width / 2f + end.x - frame.x - end.width / 2f
            for (i in 0 until childCount) {
                // the contents ride along with their card while they fade
                val child = getChildAt(i)
                child.alpha = fade
                child.pivotX = child.width / 2f
                child.pivotY = 0f
                val scale = 1f + (end.width / width.toFloat() - 1f) * t
                child.scaleX = scale
                child.scaleY = scale
                child.translationX = (left + end.width / 2f - width / 2f) * t
                if (i == 0) child.translationY = (end.y - frame.y) * t
                else child.translationY = dp(10) + (end.y - frame.y - child.top - dp(10)) * t
            }
            invalidate()
        }

        private fun drawClosing(canvas: Canvas, end: Pill) {
            val t = closed
            val low = getChildAt(1)
            fun mix(a: Float, b: Float) = a + (b - a) * t
            val left = width / 2f + end.x - frame.x - end.width / 2f
            val top = (end.y - frame.y).toFloat()
            fun card(y1: Float, y2: Float, upper: Float, lower: Float) {
                // the shape draws from its own origin, so the canvas is moved to where it belongs
                val x = mix(0f, left)
                val y = mix(y1, top)
                canvas.save()
                canvas.translate(x, y)
                IslandShape(mix(upper, end.top), mix(lower, end.bottom)).apply {
                    setBounds(0, 0, (mix(width.toFloat(), left + end.width) - x).toInt(), (mix(y2, top + end.height) - y).toInt())
                    draw(canvas)
                }
                canvas.restore()
            }
            // the lower card is inside the upper one by the end; dropping it keeps the pill's flare clean
            val lowTop = low.top + dp(10).toFloat()
            if (t < 0.92f) card(lowTop, lowTop + lowHeight, dp(28).toFloat(), dp(28).toFloat())
            card(0f, getChildAt(0).bottom.toFloat(), if (frame.y > 0) dp(32).toFloat() else 0f, dp(32).toFloat())
        }

        var lowHeight = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        private val path = Path()
        private val rect = RectF()

        init {
            orientation = VERTICAL
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            if (side) {
                paint.alpha = 224
                canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(28).toFloat(), dp(28).toFloat(), paint)
                return
            }
            if (childCount < 2) return
            target?.let { return drawClosing(canvas, it) }
            val top = getChildAt(0)
            val low = getChildAt(1)
            val w = width.toFloat()
            val y1 = top.bottom.toFloat()
            val y2 = low.top + low.translationY
            // the facing corners are square while joined and round off as the drop forms
            // outer radius = inner radius + padding: cover 16 + 16 above, cover 12 + 16 in the queue.
            // The island's own rounding setting only shapes the first frame of the split.
            val k = (progress / 0.5f).coerceAtMost(1f)
            val upper = dp(32).toFloat()
            val lower = dp(28).toFloat()
            fun blend(from: Float, to: Float) = from + (to - from) * k

            fun slab(t: Float, b: Float, upper: Float, lower: Float) {
                path.reset()
                rect.set(0f, t, w, b)
                path.addRoundRect(rect, floatArrayOf(upper, upper, upper, upper, lower, lower, lower, lower), Path.Direction.CW)
                canvas.drawPath(path, paint)
            }
            if (header?.visibility != View.INVISIBLE) slab(0f, y1, blend(frame.topRadius, if (frame.y > 0) upper else 0f), upper * k)
            slab(y2, y2 + lowHeight, lower * k, blend(frame.radius, lower))

            val mid = (y1 + y2) / 2
            val cx = w / 2
            if (progress < 0.6f) {
                val k = progress / 0.6f
                val half = cx * (1f - k * k * (3 - 2 * k)) + dp(6)
                val waist = half * (1f - progress)
                path.reset()
                path.moveTo(cx - half, y1 - 1)
                path.quadTo(cx - waist * 0.4f, mid, cx - half, y2 + 1)
                path.lineTo(cx + half, y2 + 1)
                path.quadTo(cx + waist * 0.4f, mid, cx + half, y1 - 1)
                path.close()
                canvas.drawPath(path, paint)
            } else if (progress < 0.85f) {
                // the neck has snapped: both tips pull back in
                val left = 1f - (progress - 0.6f) / 0.25f
                val tip = (y2 - y1) * 0.6f * left
                val half = dp(22).toFloat()
                for ((edge, dir) in listOf(y1 to 1f, y2 to -1f)) {
                    path.reset()
                    path.moveTo(cx - half, edge - dir)
                    path.quadTo(cx, edge + tip * dir * 2, cx + half, edge - dir)
                    path.close()
                    canvas.drawPath(path, paint)
                }
            }
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                if (searching) showQueue() else dismiss()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                dismiss()
                return true
            }
            return super.onTouchEvent(event)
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
                    .setArtworkUri(if (song.art.isNotEmpty()) Uri.parse(song.art) else null)
                    .setDurationMs(song.durationMs.takeIf { it > 0L })
                    .setExtras(Bundle().apply { putString("vid", song.vid) })
                    .build(),
            )
            .build()
        // already queued: bring that one up instead of adding a copy
        val have = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == item.mediaId }
        if (have != null) {
            val current = player.currentMediaItemIndex
            var spot: Int = have
            if (have != current) {
                spot = if (have < current) current else current + 1
                player.moveMediaItem(have, spot)
            }
            if (now) {
                if (spot != player.currentMediaItemIndex) player.seekTo(spot, 0L)
                player.prepare()
                player.play()
            }
            return
        }
        val at = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
        player.addMediaItem(at, item)
        if (now || player.mediaItemCount == 1) {
            player.seekTo(at, 0L)
            player.prepare()
            player.play()
        }
    }
}
