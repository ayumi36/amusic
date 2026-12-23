package com.akirou.amusic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Cover art + lyrics pipeline.
 *  - Small spots (rows, cards, mini player) ask for a small size, the player asks for the full size.
 *  - Every size is cached in memory and on disk, so a cover is only downloaded once.
 *  - Device songs without embedded art are matched online once; the match is remembered.
 */
object Covers {
    private val mem = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceAtMost(48L * 1024 * 1024).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val netGate = Semaphore(4)
    private val searchGate = Semaphore(2)
    private val artUrls = ConcurrentHashMap<Long, String>()
    private val writes = AtomicInteger()

    /** Size buckets: list rows 160, cards 384, player 1024 (full). */
    private fun bucket(px: Int) = when {
        px <= 160 -> 160
        px <= 256 -> 256
        px <= 384 -> 384
        px <= 512 -> 512
        else -> 1024
    }

    fun cached(song: Song, px: Int): Bitmap? = mem.get("${song.id}:${bucket(px)}")

    suspend fun load(ctx: Context, song: Song, px: Int): Bitmap? {
        val b = bucket(px)
        val key = "${song.id}:$b"
        mem.get(key)?.let { return it }
        // a bigger copy of the same cover is already in memory (e.g. from the full player): reuse it
        for (bigger in intArrayOf(256, 384, 512, 1024)) {
            if (bigger > b) mem.get("${song.id}:$bigger")?.let { return it }
        }
        val bmp = when {
            song.art.isNotEmpty() -> fromUrl(ctx, song.art, b) ?: if (b < 1024) fromUrl(ctx, song.art, 1024) else null
            song.id >= 0 -> local(ctx, song, b) ?: artUrlFor(ctx, song)?.let { fromUrl(ctx, it, b) }
            else -> null
        }
        if (bmp != null) mem.put(key, bmp)
        return bmp
    }

    private suspend fun local(ctx: Context, song: Song, b: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { ctx.contentResolver.loadThumbnail(song.uri, Size(b, b), null) }.getOrNull()
    }

    // ---------------------------------------------------------------- online match for device songs

    fun cleanQuery(song: Song): String {
        val title = song.title.replace('_', ' ').replace(Regex("\\s*[\\(\\[].*?[\\)\\]]"), "").trim()
        val artist = song.artist.removeSuffix(" - Topic").replace('_', ' ')
        val a = if (artist == "Unknown artist") "" else artist
        return "$title $a".trim()
    }

    private suspend fun artUrlFor(ctx: Context, song: Song): String? {
        artUrls[song.id]?.let { return it.ifEmpty { null } }
        val prefs = ctx.getSharedPreferences("amusic_covers", Context.MODE_PRIVATE)
        val saved = prefs.getString("u${song.id}", null)
        val weekMs = 7L * 86_400_000L
        if (saved != null && (saved.isNotEmpty() || System.currentTimeMillis() - prefs.getLong("t${song.id}", 0L) < weekMs)) {
            artUrls[song.id] = saved
            return saved.ifEmpty { null }
        }
        val q = cleanQuery(song)
        if (q.isBlank()) return null
        val res = searchGate.withPermit {
            runCatching { NewPipeResolver.searchSongs(q).firstOrNull { it.art.isNotEmpty() }?.art.orEmpty() }
        }
        // A network error is not remembered, only a real "no match" is.
        val url = res.getOrNull() ?: return null
        prefs.edit().putString("u${song.id}", url).putLong("t${song.id}", System.currentTimeMillis()).apply()
        artUrls[song.id] = url
        return url.ifEmpty { null }
    }

    // ---------------------------------------------------------------- download + disk cache

    private fun dir(ctx: Context) = File(ctx.cacheDir, "covers2").apply { mkdirs() } // "covers" may hold half images

    private fun name(s: String) =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private val googleSize = Regex("=(w\\d+-h\\d+|s\\d+)[^=/?]*$")

    /** YouTube Music / Google image URLs can be resized by editing the suffix, so small spots download small files. */
    private fun sizedUrl(url: String, b: Int): String =
        if ((url.contains("googleusercontent.com") || url.contains("ggpht.com")) && googleSize.containsMatchIn(url)) {
            url.replace(googleSize, "=w$b-h$b-l90-rj")
        } else url

    suspend fun fromUrl(ctx: Context, url: String, px: Int): Bitmap? {
        val b = bucket(px)
        val sized = sizedUrl(url, b)
        val f = File(dir(ctx), name(sized))
        return withContext(Dispatchers.IO) {
            if (f.length() > 0) {
                f.setLastModified(System.currentTimeMillis())
            } else {
                val ok = netGate.withPermit { runCatching { download(sized, f) }.isSuccess }
                if (!ok) {
                    f.delete()
                    return@withContext null
                }
                if (writes.incrementAndGet() % 25 == 0) trim(dir(ctx))
            }
            decode(f, b)
        }
    }

    private fun download(url: String, out: File) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "AMusic/0.2")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            // a private temp file per download: two spots asking for the same cover used to write into
            // one shared file, and the half-written picture got shown and cached
            val tmp = File.createTempFile("art", ".tmp", out.parentFile)
            try {
                val expected = c.contentLength
                c.inputStream.use { input -> tmp.outputStream().use { o -> input.copyTo(o) } }
                if (expected > 0 && tmp.length() < expected) throw IOException("cut off")
                if (!tmp.renameTo(out)) throw IOException("rename failed")
            } finally {
                tmp.delete()
            }
        } finally {
            c.disconnect()
        }
    }

    /** Decodes at the smallest sample size that is still at least [b] px, so small spots stay small in memory. */
    private fun decode(f: File, b: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0) {
            f.delete()
            return null
        }
        val side = minOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (side / (sample * 2) >= b) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = if (b <= 256) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(f.path, opts)
    }

    @Synchronized
    private fun trim(d: File) {
        // Snapshot time and size first: other coroutines touch these files while we sort,
        // and a sort key that changes mid-sort makes TimSort throw.
        val files = d.listFiles()
            ?.map { Triple(it, it.lastModified(), it.length()) }
            ?.sortedBy { it.second }
            ?: return
        var total = files.sumOf { it.third }
        if (total <= 120L * 1024 * 1024) return
        for ((f, _, size) in files) {
            if (total <= 90L * 1024 * 1024) break
            if (f.delete()) total -= size
        }
    }

    // ---------------------------------------------------------------- lyrics (online, cached on disk)

    fun lyrics(ctx: Context, song: Song): String {
        val f = File(File(ctx.cacheDir, "lyrics").apply { mkdirs() }, "${song.id}.txt")
        if (f.exists()) return f.readText()
        return runCatching {
            val url = URL("https://lrclib.net/api/search?q=" + Uri.encode(cleanQuery(song)))
            val list = JSONArray(url.openStream().bufferedReader().use { it.readText() })
            val hit = (0 until list.length()).map { list.getJSONObject(it) }
                .firstOrNull { !it.isNull("plainLyrics") }?.getString("plainLyrics")
            if (hit != null) {
                f.writeText(hit)
                hit
            } else "No lyrics found"
        }.getOrElse { "Could not load lyrics" }
    }
}
