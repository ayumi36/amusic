package com.akirou.amusic

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** An artist as shown on Home and on the artist page. [subs] = YouTube subscribers, [followers] = Amusic followers. */
data class ArtistInfo(
    val name: String,
    val image: String = "",
    val subs: Long = 0L,
    val followers: Long = 0L,
) {
    val id: String get() = slug(name)
}

/** One artist found by the YouTube Music artist search. */
data class ArtistHit(val name: String, val url: String, val image: String, val subs: Long)

/** Stable Firestore document id for an artist name. */
fun slug(name: String): String {
    val s = name.trim().lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(60)
    return s.ifEmpty { "x" + name.hashCode() }
}

/** "27400000" -> "27M", "1500" -> "1.5K". */
fun fmtCount(n: Long): String {
    fun s(v: Double, unit: String): String {
        val t = if (v >= 10) v.toLong().toString() else String.format(Locale.US, "%.1f", v).removeSuffix(".0")
        return t + unit
    }
    return when {
        n >= 1_000_000_000L -> s(n / 1e9, "B")
        n >= 1_000_000L -> s(n / 1e6, "M")
        n >= 1_000L -> s(n / 1e3, "K")
        else -> n.toString()
    }
}

/** YouTube Music uploads are often credited to "Artist - Topic". */
fun cleanArtist(name: String): String = name.removeSuffix(" - Topic").trim()

/** Row model for an online search result (the stream url is only resolved when it is played). */
fun PluginResult.toDisplaySong(artist: String = subtitle): Song =
    Song(
        id = -(key.hashCode().toLong() and 0xffffffffL) - 1,
        title = title,
        artist = artist,
        album = album,
        albumId = 0L,
        durationMs = durationSec.coerceAtLeast(0L) * 1000L,
        uri = Uri.EMPTY,
        dateAdded = 0L,
        art = art,
        vid = key,
    )

/** Artist photos / follower counts from YouTube Music, with an in-memory + on-disk cache. */
object ArtistRepo {
    private val mem = ConcurrentHashMap<String, ArtistInfo>()
    private val missing = ConcurrentHashMap.newKeySet<String>()
    private val songCache = ConcurrentHashMap<String, List<PluginResult>>()
    private val gate = Semaphore(3) // do not hammer the extractor with 10 searches at once
    private const val WEEK = 7L * 24 * 60 * 60 * 1000

    // Used when the YouTube Music charts can't be read.
    private val Seeds = listOf(
        "Taylor Swift", "The Weeknd", "Bad Bunny", "Billie Eilish", "Karan Aujla",
        "Arijit Singh", "Dua Lipa", "YOASOBI", "Ado", "Olivia Rodrigo",
    )

    private fun key(name: String) = name.trim().lowercase()
    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic_artists", Context.MODE_PRIVATE)

    fun cached(name: String): ArtistInfo? = mem[key(name)]

    /** The biggest version of a Google-hosted thumbnail. */
    private fun bigger(url: String): String =
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            url.replace(Regex("=(s|w)\\d+.*$"), "=s512-c")
        } else {
            url
        }

    /** Looks an artist up on YouTube Music. Returns null when there is no confident match (or no network). */
    suspend fun find(ctx: Context, name: String): ArtistInfo? {
        val k = key(name)
        if (k.isEmpty()) return null
        mem[k]?.let { return it }

        var stale: ArtistInfo? = null
        prefs(ctx).getString(k, null)?.let { raw ->
            runCatching {
                val o = JSONObject(raw)
                val info = ArtistInfo(name.trim(), o.optString("i"), o.optLong("s"))
                if (System.currentTimeMillis() - o.optLong("t") < WEEK) {
                    mem[k] = info
                    return info
                }
                stale = info
            }
        }
        if (k in missing) return stale

        val hits = runCatching { gate.withPermit { NewPipeResolver.searchArtists(name) } }.getOrNull()
            ?: return stale // network error: do not remember it as "missing"
        val want = norm(name)
        val hit = hits.firstOrNull { norm(it.name) == want }
            ?: hits.firstOrNull()?.takeIf { want.length >= 4 && norm(it.name).contains(want) }
        if (hit == null) {
            missing.add(k)
            return stale
        }
        val info = ArtistInfo(name.trim(), bigger(hit.image), hit.subs.coerceAtLeast(0L))
        mem[k] = info
        prefs(ctx).edit().putString(
            k,
            JSONObject().put("i", info.image).put("s", info.subs).put("t", System.currentTimeMillis()).toString(),
        ).apply()
        return info
    }

    /** All songs we can find online for this artist. */
    suspend fun songs(name: String): List<PluginResult> {
        val k = key(name)
        songCache[k]?.let { return it }
        val list = runCatching { gate.withPermit { NewPipeResolver.artistSongs(name) } }.getOrNull() ?: return emptyList()
        songCache[k] = list
        return list
    }

    // ---- trending cache: in memory + on the device, so Home/Search do not refetch every time ----
    private const val TRENDING_KEY = "__charts"
    private const val TRENDING_TTL = 6L * 60 * 60 * 1000
    private var trendingMem: List<ArtistInfo>? = null
    private var trendingAt = 0L

    private fun readTrending(ctx: Context): Pair<List<ArtistInfo>, Long>? = runCatching {
        val o = JSONObject(prefs(ctx).getString(TRENDING_KEY, null) ?: return null)
        val a = o.getJSONArray("l")
        val list = (0 until a.length()).map {
            val x = a.getJSONObject(it)
            ArtistInfo(x.getString("n"), x.optString("i"), x.optLong("s"), x.optLong("f"))
        }
        list to o.optLong("t")
    }.getOrNull()

    /** The last trending list we saved (any age), or empty. Instant, no network. */
    fun cachedTrending(ctx: Context): List<ArtistInfo> {
        trendingMem?.let { return it }
        val saved = readTrending(ctx) ?: return emptyList()
        trendingMem = saved.first
        trendingAt = saved.second
        return saved.first
    }

    /** Trending artists; refetched only when the saved list is older than 6 hours (or [force]). */
    suspend fun trending(ctx: Context, force: Boolean = false): List<ArtistInfo> {
        val have = cachedTrending(ctx)
        if (!force && have.isNotEmpty() && System.currentTimeMillis() - trendingAt < TRENDING_TTL) return have
        val fresh = loadTrending(ctx)
        if (fresh.isEmpty()) return have // offline: keep showing the old list
        trendingMem = fresh
        trendingAt = System.currentTimeMillis()
        val arr = JSONArray()
        fresh.forEach { arr.put(JSONObject().put("n", it.name).put("i", it.image).put("s", it.subs).put("f", it.followers)) }
        prefs(ctx).edit().putString(TRENDING_KEY, JSONObject().put("l", arr).put("t", trendingAt).toString()).apply()
        return fresh
    }

    /** The top artists from the YouTube Music charts; our fixed list when those can't be read. */
    private suspend fun loadTrending(ctx: Context): List<ArtistInfo> = coroutineScope {
        val charts = chartArtists().take(10)
        charts.ifEmpty { Seeds.map { async { find(ctx, it) } }.awaitAll().filterNotNull() }
    }

    /** Unofficial web endpoint behind music.youtube.com/charts; empty on any error. */
    private suspend fun chartArtists(): List<ArtistInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val country = Locale.getDefault().country.ifBlank { "ZZ" }
            val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20241211.01.00")
                .put("hl", "en").put("gl", country)
            val body = JSONObject()
                .put("context", JSONObject().put("client", client))
                .put("browseId", "FEmusic_charts")
                .put("formData", JSONObject().put("selectedValues", JSONArray().put(country)))
            val c = URL("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 8000
                c.readTimeout = 10000
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Origin", "https://music.youtube.com")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                val out = mutableListOf<ArtistInfo>()
                collectArtists(JSONObject(c.inputStream.bufferedReader().use { it.readText() }), out)
                out.distinctBy { it.id }
            } finally {
                c.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    private fun collectArtists(node: Any?, out: MutableList<ArtistInfo>) {
        if (node is JSONArray) {
            for (i in 0 until node.length()) collectArtists(node.opt(i), out)
        } else if (node is JSONObject) {
            val row = node.optJSONObject("musicResponsiveListItemRenderer")
            if (row != null && row.optJSONObject("navigationEndpoint").toString().contains("MUSIC_PAGE_TYPE_ARTIST")) {
                fun column(i: Int) = row.optJSONArray("flexColumns")?.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
                    ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
                val thumbs = row.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val image = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
                val name = column(0)
                if (name.isNotBlank()) out.add(ArtistInfo(name, bigger(image), parseCount(column(1))))
            } else {
                node.keys().forEach { collectArtists(node.opt(it), out) }
            }
        }
    }

    /** "27.4M subscribers" -> 27400000. */
    private fun parseCount(s: String): Long {
        val m = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([KMB])?").find(s) ?: return 0L
        val unit = when (m.groupValues[2]) { "K" -> 1e3; "M" -> 1e6; "B" -> 1e9; else -> 1.0 }
        return (m.groupValues[1].toDouble() * unit).toLong()
    }
}
