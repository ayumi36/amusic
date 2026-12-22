package com.akirou.amusic

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL

/** Short artist description (first sentences of the Wikipedia summary), cached on the device. */
object ArtistBio {
    private val music = Regex(
        "\\b(band|singer|rapper|musician|duo|trio|producer|dj|composer|songwriter|vocalist|rock|pop|hip hop|electronic|recording artist|music group)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val mem = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic_bio", Context.MODE_PRIVATE)

    fun cached(name: String): String? = mem[name.trim().lowercase()]

    /** Returns "" when nothing was found. Call from a background thread. */
    fun get(ctx: Context, name: String): String {
        val k = name.trim().lowercase()
        if (k.isEmpty()) return ""
        mem[k]?.let { return it }
        prefs(ctx).getString(k, null)?.let { mem[k] = it; return it }

        var failed = false
        var found = ""
        for (title in listOf(name, "$name (band)", "$name (musician)", "$name (singer)", "$name (rapper)", "$name (duo)")) {
            val r = runCatching { summary(title) }
            if (r.isFailure) {
                if (r.exceptionOrNull() !is FileNotFoundException) failed = true
                continue
            }
            val text = r.getOrNull() ?: continue
            if (music.containsMatchIn(text)) {
                found = shorten(text)
                break
            }
        }
        if (!failed) {
            mem[k] = found
            prefs(ctx).edit().putString(k, found).apply()
        }
        return found
    }

    /** The summary text of a page, or null for a disambiguation page. */
    private fun summary(title: String): String? {
        val url = "https://en.wikipedia.org/api/rest_v1/page/summary/" + Uri.encode(title.replace(' ', '_'))
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "AMusic/0.2 (android music player)")
        try {
            if (c.responseCode == 404) throw FileNotFoundException(title)
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            if (o.optString("type") == "disambiguation") return null
            return o.optString("extract").ifBlank { null }
        } finally {
            c.disconnect()
        }
    }

    private fun shorten(text: String): String {
        val sentences = text.split(Regex("(?<=[.!?])\\s+"))
        val two = sentences.take(2).joinToString(" ")
        return if (two.length > 240) two.take(237).trimEnd() + "..." else two
    }
}
