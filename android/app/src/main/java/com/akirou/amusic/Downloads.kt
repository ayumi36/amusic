package com.akirou.amusic

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Audio in the Download folder, newest first. Music/Amusic is where older downloads went. */
@Suppress("DEPRECATION")
private suspend fun scanDownloads(ctx: Context): List<Song> = withContext(Dispatchers.IO) {
    val out = ArrayList<Song>()
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATE_ADDED,
    )
    runCatching {
        ctx.contentResolver.query(
            collection,
            projection,
            MediaStore.Audio.Media.DATA + " LIKE ? OR " + MediaStore.Audio.Media.DATA + " LIKE ?",
            arrayOf("%/Download/%", "%/Music/Amusic/%"),
            MediaStore.Audio.Media.DATE_ADDED + " DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val artist = c.getString(2)
                out.add(
                    Song(
                        id = id,
                        title = c.getString(1) ?: "Unknown",
                        artist = if (artist.isNullOrBlank() || artist == "<unknown>") "Unknown artist" else artist,
                        album = c.getString(3) ?: "",
                        albumId = c.getLong(4),
                        durationMs = c.getLong(5),
                        uri = ContentUris.withAppendedId(collection, id),
                        dateAdded = c.getLong(6),
                    ),
                )
            }
        }
    }
    out
}

@Composable
fun DownloadsScreen(vm: AppVm, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val items by produceState<List<Song>?>(null, vm.songs) { value = scanDownloads(ctx) }
    var query by remember { mutableStateOf("") }
    val all = items
    val shown = all.orEmpty().filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    Column(Modifier.fillMaxSize()) {
        PageHeader("Downloads", onBack, query, { query = it })
        when {
            all == null -> TrackRowsSkeleton()
            all.isEmpty() -> EmptyState(
                EmptyArt.Download,
                "No downloads yet",
                "Songs you download are saved in Download/Amusic and show up here.",
            )
            shown.isEmpty() -> EmptyState(EmptyArt.Search, "No matches", "Nothing here matches \"$query\".")
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp + LocalNavInset.current)) {
                itemsIndexed(shown, key = { _, s -> s.id }) { i, s ->
                    SongRow(s, active = vm.current?.id == s.id, vm = vm) { vm.play(shown, i) }
                }
            }
        }
    }
}

@Composable
fun NotificationsScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PageHeader("Notifications", onBack)
        EmptyState(EmptyArt.Bell, "No notifications", "You're all caught up.")
    }
}
