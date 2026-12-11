package com.akirou.amusic

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlin.random.Random

/** A search result the user hearted. Stored as the stable search result, not a stream URL (those expire). */
data class FavOnline(val pluginId: String, val result: PluginResult)

class AppVm(private val app: Application) : AndroidViewModel(app) {
    var songs by mutableStateOf<List<Song>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    var current by mutableStateOf<Song?>(null)
        private set
    var queue by mutableStateOf<List<Song>>(emptyList())
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeat by mutableStateOf(Player.REPEAT_MODE_OFF)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var favs by mutableStateOf<Set<Long>>(emptySet())
        private set
    var showPlayer by mutableStateOf(false)

    /** Video id of the online song that is being looked up right now (before it can start). */
    var resolvingKey by mutableStateOf<String?>(null)
        private set

    /** The player is waiting for data (a song was just started or the stream is slow). */
    var buffering by mutableStateOf(false)
        private set
    val isLoading: Boolean get() = resolvingKey != null || buffering

    fun startResolving(key: String) { resolvingKey = key }
    fun finishResolving(key: String) { if (resolvingKey == key) resolvingKey = null }

    /** True while the online song with this video id is loading (being looked up, or buffering as the current song). */
    fun isLoadingKey(key: String): Boolean =
        key.isNotEmpty() && (resolvingKey == key || (buffering && current?.vid == key))

    fun isLoadingSong(s: Song): Boolean =
        isLoadingKey(s.vid) || (buffering && current?.id == s.id)
    var favOnline by mutableStateOf<List<FavOnline>>(emptyList())
        private set

    private var controller: MediaController? = null
    private var byId: Map<Long, Song> = emptyMap()
    private var online: Map<Long, Song> = emptyMap()
    private var lastLoggedId: Long? = null
    private var lastLyricsId: Long? = null
    private var playGen = 0
    private val prefs = app.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    init {
        favs = prefs.getStringSet("fav", emptySet())
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet()

        viewModelScope.launch {
            runCatching {
                val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
                val c = MediaController.Builder(app, token).buildAsync().await()
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        sync()
                    }

                    // last song of the queue started, or the queue just ended: line up related songs
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        queueRelated()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) queueRelated()
                    }
                })
                controller = c
                sync()
            }
        }

        viewModelScope.launch {
            var tick = 0
            while (true) {
                delay(400)
                val c = controller
                if (c != null && c.isPlaying) {
                    positionMs = c.currentPosition
                    // every ~4 seconds remember where the song is, for "Continue Listening" on Home
                    if (++tick % 10 == 0) persistResume(c)
                }
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            val list = MusicRepo.scan(app)
            songs = list
            byId = list.associateBy { it.id } + online
            loaded = true
            sync()
        }
    }

    private fun sync() {
        val c = controller ?: return
        isPlaying = c.isPlaying
        buffering = c.playbackState == Player.STATE_BUFFERING && c.playWhenReady
        shuffle = c.shuffleModeEnabled
        repeat = c.repeatMode
        positionMs = c.currentPosition
        current = c.currentMediaItem?.toSong()
        current?.let { s ->
            if (s.id != lastLyricsId) {
                // a new song started: load its lyrics now (saved on the phone), so they are ready when the card shows
                lastLyricsId = s.id
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { Covers.lyricsFull(app, s) } }
            }
        }
        if (c.isPlaying) current?.let { s ->
            if (s.id != lastLoggedId) {
                // a new track started: keep it in Recently Played (online too) and log the analytics event
                lastLoggedId = s.id
                Feed.record(app, s)
                Recent.record(app, s)
                PlayCounts.record(app, s)
                Cloud.logPlay(s)
            }
        }
        if (!c.isPlaying) persistResume(c) // paused or stopped: keep the spot
        queue = (0 until c.mediaItemCount).mapNotNull { i -> c.getMediaItemAt(i).toSong() }
    }

    /** Saves where the current song stopped (or forgets it when the song finished). */
    private fun persistResume(c: MediaController) {
        val s = current ?: return
        val dur = c.duration.takeIf { it > 0L } ?: s.durationMs
        val pos = c.currentPosition
        if (c.playbackState == Player.STATE_ENDED || (dur > 0L && pos >= dur - 4000L)) {
            Resume.clear(app)
        } else if (pos >= 3000L) {
            Resume.save(app, s, pos, dur)
        }
    }

    private fun Song.toItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(if (art.isNotEmpty()) android.net.Uri.parse(art) else MusicRepo.albumArtUri(albumId))
                    .setDurationMs(durationMs.takeIf { it > 0L })
                    .setExtras(Bundle().apply { putString("vid", vid) })
                    .build()
            )
            .build()

    /**
     * The Song behind a queue item. Online songs this ViewModel never saw (the player kept playing while the app was
     * closed) are rebuilt from the item's metadata, so the mini player and the queue do not go blank.
     */
    private fun MediaItem.toSong(): Song? {
        val id = mediaId.toLongOrNull() ?: return null
        byId[id]?.let { return it }
        if (id >= 0) return null // device songs are back with the next scan
        val md = mediaMetadata
        val s = Song(
            id = id,
            title = md.title?.toString().orEmpty().ifEmpty { "Unknown" },
            artist = md.artist?.toString().orEmpty(),
            album = md.albumTitle?.toString().orEmpty(),
            albumId = 0L,
            durationMs = md.durationMs ?: 0L,
            uri = localConfiguration?.uri ?: Uri.EMPTY,
            dateAdded = 0L,
            art = md.artworkUri?.toString().orEmpty(),
            vid = md.extras?.getString("vid").orEmpty(),
        )
        online = online + (id to s)
        byId = byId + (id to s)
        return s
    }

    fun play(list: List<Song>, index: Int, startMs: Long = 0L) {
        val c = controller ?: return
        if (list.isEmpty()) return
        playGen++
        c.setMediaItems(list.map { it.toItem() }, index.coerceIn(0, list.size - 1), startMs)
        c.prepare()
        c.play()
    }

    fun playOnline(list: List<Song>, startMs: Long = 0L) {
        online = online + list.associateBy { it.id }
        byId = byId + online
        play(list, 0, startMs)
    }

    /** Plays one online result now, then resolves the next ones in the background and queues them behind it. */
    fun playOnlineQueue(items: List<PluginResult>, start: Int, onError: (String) -> Unit = {}) {
        if (items.isEmpty()) return
        val i = start.coerceIn(0, items.size - 1)
        viewModelScope.launch {
            val key = items[i].key
            startResolving(key)
            val first = runCatching { NewPipeResolver.resolveAudio(key, items[i].subtitle) }.getOrNull()
            if (first == null) {
                finishResolving(key)
                onError("Could not play ${items[i].title}")
                return@launch
            }
            playOnline(listOf(first))
            finishResolving(key)
            val gen = playGen
            fillingGen = gen
            try {
                for (r in items.drop(i + 1).take(25)) {
                    if (gen != playGen) return@launch // the user started something else meanwhile
                    val s = runCatching { NewPipeResolver.resolveAudio(r.key, r.subtitle) }.getOrNull() ?: continue
                    if (gen != playGen) return@launch
                    appendOnline(s)
                }
            } finally {
                if (fillingGen == gen) fillingGen = -1
            }
            queueRelated() // the chosen list is queued: if it is also the end of the queue, add related songs
        }
    }

    /** Play generation whose list is still being resolved in the background (-1 = none). */
    private var fillingGen = -1
    private var relatedBusy = false

    /**
     * When nothing is queued after the song that is playing, add songs related to it, so the music
     * never stops at the end of the list. If the song already ended before they were ready, continue with the first one.
     * Not used while repeat is on.
     */
    private fun queueRelated() {
        val c = controller ?: return
        if (relatedBusy || c.mediaItemCount == 0 || c.hasNextMediaItem()) return
        if (c.repeatMode != Player.REPEAT_MODE_OFF) return
        if (fillingGen == playGen) return // the chosen list is still being added
        val seedSong = c.currentMediaItem?.toSong() ?: return
        val gen = playGen
        relatedBusy = true
        viewModelScope.launch {
            try {
                val seed = seedSong.vid.ifEmpty {
                    NewPipeResolver.searchSongs(Covers.cleanQuery(seedSong)).firstOrNull()?.key.orEmpty()
                }
                if (seed.isEmpty()) return@launch
                val already = byId.values.map { it.vid }.filter { it.isNotEmpty() }.toSet()
                val items = NewPipeResolver.related(seed).filter { it.key != seed && it.key !in already }.take(12)
                var first = true
                for (r in items) {
                    if (gen != playGen) return@launch
                    val s = runCatching { NewPipeResolver.resolveAudio(r.key, r.subtitle) }.getOrNull() ?: continue
                    if (gen != playGen) return@launch
                    appendOnline(s)
                    if (first) {
                        first = false
                        val cc = controller
                        if (cc != null && cc.playbackState == Player.STATE_ENDED && cc.hasNextMediaItem()) {
                            cc.seekToNextMediaItem()
                            cc.play()
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // offline or YouTube said no: just stay quiet, the queue simply ends
            } finally {
                relatedBusy = false
            }
        }
    }

    private fun appendOnline(song: Song) {
        val c = controller ?: return
        online = online + (song.id to song)
        byId = byId + (song.id to song)
        c.addMediaItem(song.toItem())
    }

    /** Puts [song] right after the one that is playing ([next]) or at the end of the queue. Starts it when nothing plays. */
    fun enqueueSong(song: Song, next: Boolean) {
        val c = controller ?: return
        if (song.id < 0) {
            online = online + (song.id to song)
            byId = byId + (song.id to song)
        }
        if (c.mediaItemCount == 0) {
            play(listOf(song), 0)
            return
        }
        val at = if (next) c.currentMediaItemIndex + 1 else c.mediaItemCount
        c.addMediaItem(at.coerceIn(0, c.mediaItemCount), song.toItem())
    }

    /** Looks an online result up, then queues it ([next] = play next, otherwise at the end). */
    fun enqueueOnline(r: PluginResult, next: Boolean, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            val s = runCatching { NewPipeResolver.resolveAudio(r.key, r.subtitle) }.getOrNull()
            if (s == null) {
                onDone("Could not load ${r.title}")
                return@launch
            }
            enqueueSong(s, next)
            onDone(if (next) "Playing next" else "Added to queue")
        }
    }

    fun shuffleAll() {
        val c = controller ?: return
        if (songs.isEmpty()) return
        c.shuffleModeEnabled = true
        play(songs, Random.nextInt(songs.size))
    }

    fun playFavourites() {
        val list = songs.filter { it.id in favs }
        if (list.isNotEmpty()) play(list, 0)
    }

    fun playQueueIndex(i: Int) {
        val c = controller ?: return
        if (i !in 0 until c.mediaItemCount) return
        c.seekTo(i, 0L)
        c.play()
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        controller?.seekToNext()
    }

    fun prev() {
        controller?.seekToPrevious()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        positionMs = ms
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleFav(id: Long) {
        val n = if (id in favs) favs - id else favs + id
        favs = n
        prefs.edit().putStringSet("fav", n.map { it.toString() }.toSet()).apply()
    }

    init {
        favOnline = runCatching {
            val arr = org.json.JSONArray(prefs.getString("fav_online", "[]"))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                FavOnline(
                    o.getString("plugin"),
                    PluginResult(o.getString("title"), o.optString("subtitle"), o.getString("key"), o.optString("album"), o.optString("art"), o.optLong("dur")),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun isFavOnline(pluginId: String, key: String): Boolean =
        favOnline.any { it.pluginId == pluginId && it.result.key == key }

    fun toggleFavOnline(pluginId: String, r: PluginResult) {
        val next = if (isFavOnline(pluginId, r.key)) {
            favOnline.filterNot { it.pluginId == pluginId && it.result.key == r.key }
        } else {
            favOnline + FavOnline(pluginId, r)
        }
        favOnline = next
        val arr = org.json.JSONArray()
        next.forEach { f ->
            arr.put(
                org.json.JSONObject()
                    .put("plugin", f.pluginId).put("title", f.result.title).put("subtitle", f.result.subtitle)
                    .put("key", f.result.key).put("album", f.result.album).put("art", f.result.art)
                    .put("dur", f.result.durationSec)
            )
        }
        prefs.edit().putString("fav_online", arr.toString()).apply()
    }

    override fun onCleared() {
        controller?.release()
        controller = null
        super.onCleared()
    }
}
