package com.akirou.amusic

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/**
 * Where the last song stopped. Home shows "Continue Listening" from this, only while the user left a song unfinished.
 * Online songs are stored by video id (their stream urls expire) and resolved again when resumed.
 */
object Resume {
    data class Info(val song: Song, val posMs: Long, val durMs: Long) {
        val fraction: Float get() = if (durMs > 0L) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
    }

    private const val KEY = "resume"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun sameSong(a: Song, b: Song): Boolean =
        if (a.vid.isNotEmpty() || b.vid.isNotEmpty()) a.vid == b.vid else a.id == b.id

    fun save(ctx: Context, s: Song, posMs: Long, durMs: Long) {
        val online = s.vid.isNotEmpty()
        if (s.uri.scheme?.startsWith("http") == true && !online) return // cannot be replayed later
        val o = JSONObject()
            .put("id", s.id).put("title", s.title).put("artist", s.artist).put("album", s.album)
            .put("albumId", s.albumId).put("dur", durMs).put("art", s.art).put("vid", s.vid)
            .put("uri", if (online) "" else s.uri.toString())
            .put("pos", posMs)
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    /** The unfinished song, or null when there is nothing worth resuming. */
    fun load(ctx: Context): Info? {
        val text = prefs(ctx).getString(KEY, null) ?: return null
        return runCatching {
            val o = JSONObject(text)
            val pos = o.optLong("pos")
            val dur = o.optLong("dur")
            if (pos < 3000L || (dur > 0L && pos >= dur - 5000L)) return@runCatching null
            val song = Song(
                id = o.getLong("id"),
                title = o.getString("title"),
                artist = o.optString("artist"),
                album = o.optString("album"),
                albumId = o.optLong("albumId"),
                durationMs = dur,
                uri = o.optString("uri").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) } ?: Uri.EMPTY,
                dateAdded = 0L,
                art = o.optString("art"),
                vid = o.optString("vid"),
            )
            Info(song, pos, dur)
        }.getOrNull()
    }
}
