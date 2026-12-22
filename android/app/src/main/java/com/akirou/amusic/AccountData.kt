package com.akirou.amusic

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.auth.FirebaseAuth

/** Keeps what is saved on the phone tied to one account, so one account never sees (or uploads) another's taste. */
object AccountData {
    private const val OWNER = "data_uid"

    /** Changes whenever the phone's data is wiped, so Home rebuilds its rows. */
    var epoch by mutableStateOf(0)
        private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)
    private fun uid() = FirebaseAuth.getInstance().currentUser?.uid

    /** Call before pulling from the cloud. Wipes the previous account's data; the cloud pull refills it. */
    fun claim(ctx: Context) {
        val uid = uid() ?: return
        val owner = prefs(ctx).getString(OWNER, null)
        if (owner == uid) return
        val edit = prefs(ctx).edit()
        listOf(
            "history", "recent", "play_counts", "taste", "following", "fav_online", "playlists",
            "feed_cache", "discover_cache", "discover_seen", "foryou_new3", "foryou_taste",
        ).forEach { edit.remove(it) }
        // owner == null is the first run of this version: same person, so keep their genre picks
        if (owner != null) edit.remove("genres").remove("onboarded")
        edit.putString(OWNER, uid).apply()
        Cloud.reset()
        Playlists.reset()
        Feed.reset()
        ForYou.reset()
        Discover.reset()
        epoch++
    }

    /** Everything the Home rows are built from, apart from plays: when it changes they are rebuilt. */
    fun signature(ctx: Context): String =
        "$epoch|${uid()}|${Cloud.following.keys.sorted()}|${OnboardingPref.genres(ctx).sorted()}"
}
