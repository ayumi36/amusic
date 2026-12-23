package com.akirou.amusic

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Loudness of the playing song in four bands (bass to treble), read from our own player,
 * so it needs no microphone permission. Audio is processed a little before it is heard,
 * so each reading is kept with the time it should show.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object AudioLevels : TeeAudioProcessor.AudioBufferSink {
    private class Frame(val at: Long, val bands: FloatArray)

    private val frames = ArrayDeque<Frame>()
    private var rate = 44100
    private var channels = 2
    private var pcm16 = true
    private var next = 0L
    private val low = FloatArray(3) // running low-pass filters
    private val peak = FloatArray(4) { 0.05f }

    /** The bands to draw now, 0..1, or null when there is nothing to read. */
    @Synchronized
    fun now(): FloatArray? {
        val time = SystemClock.uptimeMillis()
        while (frames.size > 1 && frames[1].at <= time) frames.removeFirst()
        val frame = frames.firstOrNull() ?: return null
        return if (time - frame.at > 500) null else frame.bands
    }

    @Synchronized
    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        rate = sampleRateHz
        channels = channelCount.coerceAtLeast(1)
        pcm16 = encoding == C.ENCODING_PCM_16BIT
        next = 0L
        frames.clear()
    }

    @Synchronized
    override fun handleBuffer(buffer: ByteBuffer) {
        if (!pcm16 || rate <= 0) return
        val data = buffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val total = data.remaining() / channels
        val chunk = rate / 40 // 25 ms, quick enough to catch a drum hit
        val k = floatArrayOf(200f, 800f, 3000f).map { (6.28f * it / rate).coerceAtMost(1f) }
        var start = 0
        while (start < total) {
            val count = minOf(chunk, total - start)
            val sum = FloatArray(4)
            for (i in start until start + count) {
                val x = data.get(data.position() + i * channels) / 32768f
                for (j in 0..2) low[j] += k[j] * (x - low[j])
                val parts = floatArrayOf(low[0], low[1] - low[0], low[2] - low[1], x - low[2])
                for (j in 0..3) sum[j] += parts[j] * parts[j]
            }
            val bands = FloatArray(4) { j ->
                val level = sqrt(sum[j] / count)
                // the loudest recent moment of each band is full height, so quiet songs move too
                peak[j] = maxOf(level, peak[j] * 0.995f, 0.01f)
                // measured in decibels over a 24 dB window: beats stand out instead of every bar staying tall
                val db = 20f * log10(maxOf(level, 0.00001f) / peak[j])
                val v = (1f + db / 24f).coerceIn(0f, 1f)
                v * sqrt(v)
            }
            val time = SystemClock.uptimeMillis()
            if (next < time) next = time
            frames.addLast(Frame(next, bands))
            next += count * 1000L / rate
            if (frames.size > 200) frames.removeFirst()
            start += count
        }
    }

    /** The usual renderers, with a listener on the audio passing through. */
    fun renderers(context: Context): DefaultRenderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(AudioLevels)))
                .build()
    }
}
