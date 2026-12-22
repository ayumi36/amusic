package com.akirou.amusic

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

    // Cold start for "Trending Artists" until real plays/follows in Firestore take over.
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
    private const val TRENDING_KEY = "__trending"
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

    /** Most-played / most-followed artists from our own Firestore, topped up with popular artists to 10 cards. */
    private suspend fun loadTrending(ctx: Context): List<ArtistInfo> = coroutineScope {
        val remote = Cloud.topArtists(10).map { a ->
            async {
                if (a.image.isBlank()) {
                    val f = find(ctx, a.name)
                    if (f != null) a.copy(image = f.image, subs = f.subs) else a
                } else {
                    a
                }
            }
        }.awaitAll()
        val have = remote.map { it.id }.toSet()
        val seeds = Seeds.filter { slug(it) !in have }
            .take((10 - remote.size).coerceAtLeast(0))
            .map { async { find(ctx, it) } }
            .awaitAll()
            .filterNotNull()
        (remote + seeds).distinctBy { it.id }
    }
}
