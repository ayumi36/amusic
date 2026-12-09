package com.akirou.amusic

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Recently Played: the last songs started, device files and online (YouTube Music) songs alike.
 * Online songs are stored by video id, because their stream urls expire, and re-resolved when tapped.
 */
object Recent {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    private fun keyOf(s: Song) = if (s.vid.isNotEmpty()) "v:${s.vid}" else "d:${s.id}"

    fun list(ctx: Context): List<Song> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("recent", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                Song(
                    id = o.getLong("id"),
                    title = o.getString("title"),
                    artist = o.optString("artist"),
                    album = o.optString("album"),
                    albumId = o.optLong("albumId"),
                    durationMs = o.optLong("dur"),
                    uri = o.optString("uri").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) } ?: Uri.EMPTY,
                    dateAdded = 0L,
                    art = o.optString("art"),
                    vid = o.optString("vid"),
                )
            }.getOrNull()
        }
    }

    fun record(ctx: Context, s: Song) {
        val online = s.uri.scheme?.startsWith("http") == true
        if (online && s.vid.isEmpty()) return // cannot be replayed later
        val old = list(ctx)
        if (old.firstOrNull()?.let { keyOf(it) } == keyOf(s)) return
        val next = (listOf(s) + old.filterNot { keyOf(it) == keyOf(s) }).take(30)
        val arr = JSONArray()
        next.forEach {
            val isOnline = it.vid.isNotEmpty()
            arr.put(
                JSONObject()
                    .put("id", it.id).put("title", it.title).put("artist", it.artist).put("album", it.album)
                    .put("albumId", it.albumId).put("dur", it.durationMs).put("art", it.art).put("vid", it.vid)
                    .put("uri", if (isOnline) "" else it.uri.toString()),
            )
        }
        prefs(ctx).edit().putString("recent", arr.toString()).apply()
    }
}
