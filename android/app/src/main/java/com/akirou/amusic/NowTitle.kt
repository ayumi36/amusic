package com.akirou.amusic

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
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

/** A song title. While it is the one playing, square bars as tall as the letters sit on its baseline. */
@Composable
internal fun NowTitle(
    title: String,
    modifier: Modifier = Modifier,
    vid: String = "",
    artist: String = "",
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
    bars: Boolean = true,
    active: Boolean = NowPlayingState.matches(vid, title, artist),
    accent: Boolean = false,
) {
    val fontSize = if (style.fontSize.isSpecified) style.fontSize else 14.sp
    val side = with(LocalDensity.current) { (fontSize * 0.75f).toDp() }
    Row(modifier) {
        if (bars && active) {
            EqBars(NowPlayingState.playing, Modifier.alignBy { it.measuredHeight }.padding(end = 6.dp), side = side)
        }
        Text(
            title,
            modifier = Modifier.alignByBaseline(),
            style = style,
            color = if (accent && active) Accent else color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
