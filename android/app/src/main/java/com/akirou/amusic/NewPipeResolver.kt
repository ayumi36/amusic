package com.akirou.amusic

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Native NewPipeExtractor adapter for AMusic.
 *
 * Network requests run on Dispatchers.IO. NewPipeExtractor performs catalogue and stream
 * resolution; Media3 remains responsible for playback and the app's media session.
 */
internal object NewPipeResolver {
    @Volatile
    private var initialized = false

    private val initLock = Any()

    private fun initialize() {
        if (initialized) return
        synchronized(initLock) {
            if (!initialized) {
                NewPipe.init(AmusicNewPipeDownloader)
                initialized = true
            }
        }
    }

    suspend fun searchSongs(query: String): List<PluginResult> = withContext(Dispatchers.IO) {
        val term = query.trim()
        if (term.isEmpty()) return@withContext emptyList()

        initialize()
        val extractor = ServiceList.YouTube.getSearchExtractor(
            term,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
            "",
        )
        extractor.fetchPage()

        extractor.initialPage.items.mapNotNull { item ->
            val stream = item as? StreamInfoItem ?: return@mapNotNull null
            val itemUri = Uri.parse(stream.url)
            val videoId = (
                itemUri.getQueryParameter("v")
                    ?: itemUri.lastPathSegment
                )?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
                ?: return@mapNotNull null

            PluginResult(
                title = stream.name,
                subtitle = stream.uploaderName.orEmpty(),
                key = videoId,
                art = stream.thumbnails.lastOrNull()?.url.orEmpty(),
                durationSec = stream.duration,
            )
        }.distinctBy { it.key }.take(30)
    }

    suspend fun related(videoId: String): List<PluginResult> = withContext(Dispatchers.IO) {
        initialize()
        val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
        extractor.fetchPage()
        extractor.relatedItems?.items.orEmpty().mapNotNull { item ->
            val s = item as? StreamInfoItem ?: return@mapNotNull null
            val id = Uri.parse(s.url).getQueryParameter("v") ?: return@mapNotNull null
            // Song-length videos only.
            if (s.duration !in 60L..600L) return@mapNotNull null
            PluginResult(
                title = s.name,
                subtitle = s.uploaderName.orEmpty(),
                key = id,
                art = s.thumbnails.lastOrNull()?.url.orEmpty(),
                durationSec = s.duration,
            )
        }
    }

    /** When a video went up (epoch ms), or null when YouTube does not say. Used to keep "New Releases" really new. */
    suspend fun publishedAt(videoId: String): Long? = withContext(Dispatchers.IO) {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return@withContext null
        initialize()
        runCatching {
            val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
            extractor.fetchPage()
            extractor.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli()
        }.getOrNull()
    }

    /** YouTube Music artist search: name, picture and subscriber count (used for artist photos, trending, follow). */
    suspend fun searchArtists(query: String): List<ArtistHit> = withContext(Dispatchers.IO) {
        val term = query.trim()
        if (term.isEmpty()) return@withContext emptyList()

        initialize()
        val extractor = ServiceList.YouTube.getSearchExtractor(
            term,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS),
            "",
        )
        extractor.fetchPage()

        extractor.initialPage.items.mapNotNull { item ->
            val ch = item as? ChannelInfoItem ?: return@mapNotNull null
            ArtistHit(
                name = ch.name.orEmpty(),
                url = ch.url.orEmpty(),
                image = ch.thumbnails.lastOrNull()?.url.orEmpty(),
                subs = ch.subscriberCount,
            )
        }
    }

    private fun normName(s: String): String =
        s.lowercase().removeSuffix(" - topic").replace(Regex("[^\\p{L}\\p{N}]+"), "")

    /**
     * Every song we can find online for an artist (first three result pages of the song search),
     * keeping only the ones uploaded by that artist. Stream urls are resolved later, when a song is played.
     */
    suspend fun artistSongs(name: String): List<PluginResult> = withContext(Dispatchers.IO) {
        val term = name.trim()
        if (term.isEmpty()) return@withContext emptyList()

        initialize()
        val extractor = ServiceList.YouTube.getSearchExtractor(
            term,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
            "",
        )
        extractor.fetchPage()

        val items = ArrayList<InfoItem>(extractor.initialPage.items)
        var next = extractor.initialPage.nextPage
        var pages = 0
        while (next != null && pages < 2) {
            val page = extractor.getPage(next)
            items.addAll(page.items)
            next = page.nextPage
            pages++
        }

        val want = normName(term)
        items.mapNotNull { item ->
            val stream = item as? StreamInfoItem ?: return@mapNotNull null
            val uploader = stream.uploaderName.orEmpty()
            val u = normName(uploader)
            if (want.isEmpty() || u.isEmpty() || !(u.contains(want) || want.contains(u))) return@mapNotNull null
            val itemUri = Uri.parse(stream.url)
            val videoId = (
                itemUri.getQueryParameter("v")
                    ?: itemUri.lastPathSegment
                )?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
                ?: return@mapNotNull null
            PluginResult(
                title = stream.name,
                subtitle = uploader,
                key = videoId,
                art = stream.thumbnails.lastOrNull()?.url.orEmpty(),
                durationSec = stream.duration,
            )
        }.distinctBy { it.key }
    }

    suspend fun resolveAudio(videoId: String, fallbackArtist: String = ""): Song? =
        withContext(Dispatchers.IO) {
            if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return@withContext null

            initialize()
            val extractor = ServiceList.YouTube.getStreamExtractor(
                "https://www.youtube.com/watch?v=$videoId",
            )
            extractor.fetchPage()

            // Only hand Media3 direct audio URLs, never DASH manifest text or video-only streams.
            val audio = extractor.audioStreams
                .asSequence()
                .filter { stream ->
                    stream.isUrl &&
                        (stream.content.startsWith("https://") || stream.content.startsWith("http://"))
                }
                .maxByOrNull { stream -> maxOf(stream.averageBitrate, stream.bitrate) }
                ?: return@withContext null

            val streamUrl = audio.content
            val title = extractor.name
            val artist = extractor.uploaderName.orEmpty().ifBlank { fallbackArtist }
            val durationMs = extractor.length.coerceAtLeast(0L) * 1000L

            onlineSong(
                url = streamUrl,
                title = title,
                artist = artist,
                album = "YouTube Music",
                durationMs = durationMs,
                art = extractor.thumbnails.lastOrNull()?.url.orEmpty(),
                vid = videoId,
            )
        }
}

/** HttpURLConnection-backed Downloader required by NewPipeExtractor. */
private object AmusicNewPipeDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val connection = (URL(request.url()).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            useCaches = false
            requestMethod = request.httpMethod()
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36",
            )
        }

        try {
            request.headers().forEach { (name, values) ->
                values.forEachIndexed { index, value ->
                    if (index == 0) connection.setRequestProperty(name, value)
                    else connection.addRequestProperty(name, value)
                }
            }

            request.dataToSend()?.let { body ->
                connection.doOutput = true
                connection.outputStream.use { output -> output.write(body) }
            }

            val status = connection.responseCode
            val responseStream = if (status in 200..399) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val responseBody = responseStream
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            val responseHeaders = mutableMapOf<String, List<String>>()
            connection.headerFields.forEach { (name, values) ->
                if (name != null && values != null) responseHeaders[name] = values
            }

            return Response(
                status,
                connection.responseMessage.orEmpty(),
                responseHeaders,
                responseBody,
                connection.url.toString(),
            )
        } catch (error: IOException) {
            throw error
        } finally {
            connection.disconnect()
        }
    }
}
