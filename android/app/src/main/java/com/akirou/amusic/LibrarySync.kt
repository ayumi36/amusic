package com.akirou.amusic

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * The account's library in Firestore. Everything also stays on the phone, so it works signed out.
 *
 *   users/{uid}/playlists/{playlistId}
 *   users/{uid}/favourites/{pluginId_key}   online songs only (phone files exist on one device)
 */
object LibrarySync {
    private fun user() = FirebaseAuth.getInstance().currentUser?.uid?.let {
        FirebaseFirestore.getInstance().collection("users").document(it)
    }

    private fun favId(pluginId: String, key: String) = "${pluginId}_$key".replace("/", "_")

    internal fun toMap(r: PluginResult) = mapOf(
        "title" to r.title,
        "subtitle" to r.subtitle,
        "key" to r.key,
        "album" to r.album,
        "art" to r.art,
        "dur" to r.durationSec,
    )

    internal fun fromMap(m: Map<*, *>): PluginResult? {
        val key = m["key"] as? String ?: return null
        return PluginResult(
            title = m["title"] as? String ?: "",
            subtitle = m["subtitle"] as? String ?: "",
            key = key,
            album = m["album"] as? String ?: "",
            art = m["art"] as? String ?: "",
            durationSec = (m["dur"] as? Number)?.toLong() ?: 0L,
        )
    }

    fun putFav(pluginId: String, r: PluginResult) {
        val u = user() ?: return
        runCatching {
            u.collection("favourites").document(favId(pluginId, r.key))
                .set(toMap(r) + mapOf("plugin" to pluginId, "added" to System.currentTimeMillis()))
        }
    }

    fun removeFav(pluginId: String, key: String) {
        val u = user() ?: return
        runCatching { u.collection("favourites").document(favId(pluginId, key)).delete() }
    }

    /** Null when signed out or the read failed, so the caller leaves the phone's list alone. */
    suspend fun favs(): List<FavOnline>? {
        val u = user() ?: return null
        return runCatching {
            u.collection("favourites").get().await().documents
                .sortedBy { it.getLong("added") ?: 0L }
                .mapNotNull { d ->
                    val plugin = d.getString("plugin") ?: return@mapNotNull null
                    val r = fromMap(d.data.orEmpty()) ?: return@mapNotNull null
                    FavOnline(plugin, r)
                }
        }.getOrNull()
    }

    fun putPlaylist(p: Playlist) {
        val u = user() ?: return
        runCatching {
            u.collection("playlists").document(p.id)
                .set(mapOf("name" to p.name, "created" to p.created, "tracks" to p.tracks.map { toMap(it) }))
        }
    }

    fun removePlaylist(id: String) {
        val u = user() ?: return
        runCatching { u.collection("playlists").document(id).delete() }
    }

    /** Null when signed out or the read failed. */
    suspend fun playlists(): List<Playlist>? {
        val u = user() ?: return null
        return runCatching {
            u.collection("playlists").get().await().documents.mapNotNull { d ->
                val name = d.getString("name") ?: return@mapNotNull null
                val tracks = (d.get("tracks") as? List<*>).orEmpty()
                    .mapNotNull { (it as? Map<*, *>)?.let(::fromMap) }
                Playlist(d.id, name, d.getLong("created") ?: 0L, tracks)
            }
        }.getOrNull()
    }
}
