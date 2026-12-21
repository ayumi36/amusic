package com.akirou.amusic

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The song in the player, readable from any list or card without passing the ViewModel around. */
object NowPlayingState {
    var song by mutableStateOf<Song?>(null)
    var playing by mutableStateOf(false)

    /** Online songs match by video id; anything else by title and artist. [artist] may be a longer subtitle. */
    fun matches(vid: String, title: String, artist: String): Boolean {
        val s = song ?: return false
        if (vid.isNotEmpty() && s.vid.isNotEmpty()) return vid == s.vid
        val name = cleanArtist(s.artist)
        return title.equals(s.title, ignoreCase = true) && (name.isEmpty() || artist.contains(name, ignoreCase = true))
    }
}

/** A song title: accent colour with the bouncing bars while it is the one playing. */
@Composable
internal fun NowTitle(
    title: String,
    modifier: Modifier = Modifier,
    vid: String = "",
    artist: String = "",
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
) {
    val active = NowPlayingState.matches(vid, title, artist)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (active) EqBars(NowPlayingState.playing, Modifier.padding(end = 6.dp))
        Text(
            title,
            style = style,
            color = if (active) Accent else color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
