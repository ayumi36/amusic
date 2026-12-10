package com.akirou.amusic

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private val lrcStamp = Regex("\\[(\\d{1,3}):(\\d{1,2}(?:[.:]\\d{1,3})?)]")

/** Parses LRC text ("[01:23.45] line") into timed lines, sorted by time. Lines may carry several stamps. */
fun parseLrc(text: String): List<LyricLine> {
    val out = ArrayList<LyricLine>()
    for (raw in text.lines()) {
        val stamps = lrcStamp.findAll(raw).toList()
        if (stamps.isEmpty()) continue
        val line = raw.substring(stamps.last().range.last + 1).trim()
        for (m in stamps) {
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].replace(':', '.').toDouble()
            out += LyricLine(min * 60_000L + (sec * 1000.0).toLong(), line)
        }
    }
    return out.sortedBy { it.timeMs }
}

private fun plainLines(text: String): List<LyricLine> =
    text.lines().map { LyricLine(0L, it.trim()) }
        .dropWhile { it.text.isEmpty() }
        .dropLastWhile { it.text.isEmpty() }

private fun fetchSearch(q: String): JSONArray {
    val c = URL("https://lrclib.net/api/search?q=" + Uri.encode(q)).openConnection() as HttpURLConnection
    c.connectTimeout = 8000
    c.readTimeout = 10000
    c.setRequestProperty("User-Agent", "AMusic/0.2")
    try {
        if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
        return JSONArray(c.inputStream.bufferedReader().use { it.readText() })
    } finally {
        c.disconnect()
    }
}

/** Lyrics already loaded in this session (so the lyrics card opens with no wait). */
private val lyricsMem = java.util.concurrent.ConcurrentHashMap<Long, Lyrics>()

/** The lyrics of [song] if they were already loaded, otherwise null. Instant, safe on the main thread. */
fun Covers.cachedLyrics(song: Song): Lyrics? = lyricsMem[song.id]

/**
 * Lyrics for [song] from LRCLIB, cached in memory and on disk. Prefers time-synced (LRC) lyrics, falls back to plain text.
 * Returns null when nothing was found (or the network failed, in which case nothing is cached).
 * Call from a background thread.
 */
fun Covers.lyricsFull(ctx: Context, song: Song): Lyrics? {
    lyricsMem[song.id]?.let { return it }
    val found = lyricsFullFromDisk(ctx, song)
    if (found != null) lyricsMem[song.id] = found
    return found
}

private fun Covers.lyricsFullFromDisk(ctx: Context, song: Song): Lyrics? {
    val dir = File(ctx.cacheDir, "lyrics2").apply { mkdirs() }
    val synced = File(dir, "${song.id}.lrc")
    val plain = File(dir, "${song.id}.txt")
    val none = File(dir, "${song.id}.none")
    if (synced.exists()) return parseLrc(synced.readText()).takeIf { it.isNotEmpty() }?.let { Lyrics(it, true) }
    if (plain.exists()) return plainLines(plain.readText()).takeIf { it.isNotEmpty() }?.let { Lyrics(it, false) }
    if (none.exists()) return null

    val q = cleanQuery(song)
    if (q.isBlank()) return null
    val list = runCatching { fetchSearch(q) }.getOrNull() ?: return null
    val hits: List<JSONObject> = (0 until list.length()).map { list.getJSONObject(it) }
    fun closeness(o: JSONObject): Double =
        if (song.durationMs > 0L && !o.isNull("duration")) Math.abs(o.getDouble("duration") * 1000.0 - song.durationMs) else 0.0

    val bestSynced = hits
        .filter { !it.isNull("syncedLyrics") && it.getString("syncedLyrics").isNotBlank() }
        .minByOrNull { closeness(it) }
    if (bestSynced != null) {
        val text = bestSynced.getString("syncedLyrics")
        val lines = parseLrc(text)
        if (lines.isNotEmpty()) {
            synced.writeText(text)
            return Lyrics(lines, true)
        }
    }
    val bestPlain = hits
        .filter { !it.isNull("plainLyrics") && it.getString("plainLyrics").isNotBlank() }
        .minByOrNull { closeness(it) }
    if (bestPlain != null) {
        val text = bestPlain.getString("plainLyrics")
        plain.writeText(text)
        return Lyrics(plainLines(text), false)
    }
    none.writeText("")
    return null
}
