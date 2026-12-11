package com.akirou.amusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Import a public Spotify playlist, album or song by link. Spotify's public embed page lists the songs without a
 * login, so no account or key is needed. Every song is then matched to YouTube Music, because that is what AMusic plays.
 */
internal object SpotifyImport {
    data class SpLink(val type: String, val id: String)
    data class Wanted(val title: String, val artist: String, val durationMs: Long)
    data class Loaded(val name: String, val items: List<Wanted>)

    private const val MAX_SONGS = 100
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private val UriForm = Regex("""spotify:(playlist|album|track):([A-Za-z0-9]{10,})""")
    private val UrlForm = Regex("""open\.spotify\.com/(?:intl-[A-Za-z-]+/)?(playlist|album|track)/([A-Za-z0-9]{10,})""")

    fun parse(input: String): SpLink? {
        val t = input.trim()
        val m = UriForm.find(t) ?: UrlForm.find(t) ?: return null
        return SpLink(m.groupValues[1], m.groupValues[2])
    }

    /** spotify.link / spotify.app.link short share links. */
    fun isShort(input: String): Boolean {
        val t = input.trim()
        return t.contains("spotify.link/") || t.contains("spotify.app.link/")
    }

    /** Follows a short link and returns the address it lands on. */
    suspend fun expand(input: String): String? = withContext(Dispatchers.IO) {
        val url = Regex("""https?://\S+""").find(input)?.value ?: return@withContext null
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA)
            try {
                c.responseCode
                c.url.toString()
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "en")
        try {
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("HTTP $code")
            body
        } finally {
            c.disconnect()
        }
    }

    /** Finds the "entity" object (name + trackList) wherever this version of the page keeps it. */
    private fun findEntity(node: Any?): JSONObject? {
        when (node) {
            is JSONObject -> {
                val e = node.optJSONObject("entity")
                if (e != null && (e.has("trackList") || e.has("name") || e.has("title"))) return e
                val keys = node.keys()
                while (keys.hasNext()) {
                    findEntity(node.opt(keys.next()))?.let { return it }
                }
            }
            is JSONArray -> for (i in 0 until node.length()) findEntity(node.opt(i))?.let { return it }
        }
        return null
    }

    private fun clean(s: String) = s.replace('\u00a0', ' ').trim()

    suspend fun load(link: SpLink): Loaded {
        val html = get("https://open.spotify.com/embed/${link.type}/${link.id}")
        val json = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?: throw IOException("Spotify did not return the song list. Is it private?")
        val entity = findEntity(JSONObject(json)) ?: throw IOException("Could not read that Spotify link")
        val name = clean(entity.optString("name").ifBlank { entity.optString("title") })
        val out = mutableListOf<Wanted>()
        val list = entity.optJSONArray("trackList")
        if (list != null) {
            for (i in 0 until minOf(list.length(), MAX_SONGS)) {
                val o = list.optJSONObject(i) ?: continue
                val title = clean(o.optString("title"))
                if (title.isNotBlank()) out += Wanted(title, clean(o.optString("subtitle")), o.optLong("duration"))
            }
        } else if (name.isNotBlank()) {
            val a = entity.optJSONArray("artists")
            val artist = if (a == null) "" else (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") }.joinToString(", ")
            out += Wanted(name, clean(artist), entity.optLong("duration"))
        }
        return Loaded(name.ifBlank { "Spotify playlist" }, out)
    }

    private suspend fun match(w: Wanted): PluginResult? {
        val hits = runCatching { NewPipeResolver.searchSongs("${w.title} ${w.artist}".trim()) }.getOrDefault(emptyList())
        if (hits.isEmpty()) return null
        if (w.durationMs > 0) {
            val sec = w.durationMs / 1000
            hits.firstOrNull { it.durationSec > 0 && abs(it.durationSec - sec) <= 8 }?.let { return it }
        }
        return hits.first()
    }

    /** Matches every song on YouTube Music, three at a time. Songs that find nothing are skipped. */
    suspend fun resolveAll(items: List<Wanted>, onProgress: (done: Int, total: Int) -> Unit): List<PluginResult> = coroutineScope {
        val gate = Semaphore(3)
        val done = AtomicInteger(0)
        items.map { w ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val r = match(w)
                    onProgress(done.incrementAndGet(), items.size)
                    r
                }
            }
        }.awaitAll().filterNotNull()
    }
}
