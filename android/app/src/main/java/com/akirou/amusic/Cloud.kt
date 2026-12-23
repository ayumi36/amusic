package com.akirou.amusic

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

/**
 * Firestore side of Amusic.
 *
 *   users/{uid}/following/{artistId}   artists this user follows
 *   users/{uid}/events/{autoId}        analytics events (app_open, song_play, artist_open, follow, unfollow, quick_search)
 *
 * Follows also live in SharedPreferences, so they work signed out; events need a signed-in user.
 */
object Cloud {
    private var app: Context? = null

    /** Followed artists keyed by [slug], oldest first. */
    var following by mutableStateOf<Map<String, ArtistInfo>>(emptyMap())
        private set

    private fun uid(): String? = FirebaseAuth.getInstance().currentUser?.uid
    private fun db() = FirebaseFirestore.getInstance()
    private fun prefs() = app?.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        val firstInit = app == null // onCreate runs again on rotation: count one app_open per process start
        app = ctx.applicationContext
        following = runCatching {
            val arr = JSONArray(prefs()?.getString("following", "[]") ?: "[]")
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { ArtistInfo(it.getString("name"), it.optString("image"), it.optLong("subs")) }
                .associateBy { it.id }
        }.getOrDefault(emptyMap())
        if (firstInit) event("app_open")
    }

    /** The phone's data was wiped for another account. */
    fun reset() {
        following = emptyMap()
    }

    private fun saveLocal() {
        val arr = JSONArray()
        following.values.forEach {
            arr.put(JSONObject().put("name", it.name).put("image", it.image).put("subs", it.subs))
        }
        prefs()?.edit()?.putString("following", arr.toString())?.apply()
    }

    fun isFollowing(name: String): Boolean = slug(name) in following

    fun toggleFollow(a: ArtistInfo) {
        val id = a.id
        val was = id in following
        following = if (was) following - id else following + (id to a)
        saveLocal()
        event(if (was) "unfollow" else "follow", mapOf("artist" to a.name))
        val u = uid() ?: return
        runCatching {
            val ref = db().collection("users").document(u).collection("following").document(id)
            if (was) {
                ref.delete()
            } else {
                ref.set(
                    mapOf(
                        "name" to a.name,
                        "image" to a.image,
                        "subs" to a.subs,
                        "ts" to FieldValue.serverTimestamp(),
                    ),
                )
            }
        }
    }

    /** After login / logout: bring the followed artists in sync with Firestore. */
    suspend fun pull() {
        val u = uid() ?: return
        app?.let { AccountData.claim(it) }
        pullTaste(u)
        runCatching {
            val docs = db().collection("users").document(u).collection("following").get().await().documents
            val remote = docs.mapNotNull { d ->
                d.getString("name")?.let { ArtistInfo(it, d.getString("image").orEmpty(), d.getLong("subs") ?: 0L) }
            }
            if (remote.isNotEmpty()) {
                val waiting = app?.let { OnboardingPref.pendingFollows(it) }.orEmpty()
                following = remote.associateBy { it.id } + following.filterKeys { it in waiting }
                saveLocal()
            } else {
                // first sign-in with follows made while signed out: push them up
                following.values.forEach { a ->
                    db().collection("users").document(u).collection("following").document(a.id).set(
                        mapOf("name" to a.name, "image" to a.image, "subs" to a.subs, "ts" to FieldValue.serverTimestamp()),
                    )
                }
            }
        }
    }

    // ---- taste profile: the artists you play, kept on the phone and in users/{uid}.taste (no counts of subscribers)

    private fun tasteMap(): JSONObject =
        runCatching { JSONObject(prefs()?.getString("taste", "{}") ?: "{}") }.getOrDefault(JSONObject())

    /** Names of the artists you play the most, most played first. */
    fun tasteTop(n: Int): List<String> {
        val o = tasteMap()
        return o.keys().asSequence()
            .mapNotNull { o.optJSONObject(it) }
            .sortedByDescending { it.optInt("c") }
            .mapNotNull { it.optString("n").takeIf { name -> name.isNotBlank() } }
            .take(n)
            .toList()
    }

    /** One more play for this artist: always saved on the phone, also in users/{uid} when signed in. */
    fun noteArtist(raw: String) {
        val name = tasteName(raw)
        if (name.isEmpty()) return
        val o = tasteMap()
        // "50centVEVO" and "50 Cent" are one artist: reuse the entry that is already there
        val id = o.keys().asSequence().firstOrNull { tasteKey(o.optJSONObject(it)?.optString("n").orEmpty()) == tasteKey(name) }
            ?: slug(name)
        val e = o.optJSONObject(id) ?: JSONObject().put("n", name).put("c", 0)
        e.put("c", e.optInt("c") + 1).put("t", System.currentTimeMillis())
        o.put(id, e)
        prefs()?.edit()?.putString("taste", o.toString())?.apply()
        val u = uid() ?: return
        runCatching {
            db().collection("users").document(u).set(
                mapOf(
                    "taste" to mapOf(
                        id to mapOf(
                            "name" to e.optString("n"),
                            "plays" to FieldValue.increment(1L),
                            "ts" to FieldValue.serverTimestamp(),
                        ),
                    ),
                ),
                SetOptions.merge(),
            )
        }
    }

    /** After login: bring the taste profile from users/{uid} onto this phone (the higher count wins). */
    private suspend fun pullTaste(u: String) {
        runCatching {
            val snap = db().collection("users").document(u).get().await()
            app?.let { OnboardingPref.syncStyle(it, u, (snap.get("genres") as? List<*>)?.filterIsInstance<String>().orEmpty()) }
            @Suppress("UNCHECKED_CAST")
            val remote = snap.get("taste") as? Map<String, Map<String, Any?>> ?: return
            val o = tasteMap()
            remote.forEach { (id, v) ->
                val name = v["name"] as? String ?: return@forEach
                val plays = (v["plays"] as? Number)?.toInt() ?: 0
                val e = o.optJSONObject(id) ?: JSONObject().put("n", name).put("c", 0)
                if (plays > e.optInt("c")) e.put("c", plays)
                val ts = (v["ts"] as? com.google.firebase.Timestamp)?.toDate()?.time ?: 0L
                if (ts > e.optLong("t")) e.put("t", ts)
                o.put(id, e)
            }
            val tidy = tidyTaste(o)
            prefs()?.edit()?.putString("taste", tidy.toString())?.apply()
            // replaces the whole map, so duplicates and dropped artists leave the account too
            val up = tidy.keys().asSequence().associateWith { id ->
                val e = tidy.getJSONObject(id)
                mapOf(
                    "name" to e.optString("n"),
                    "plays" to e.optInt("c"),
                    "ts" to com.google.firebase.Timestamp(java.util.Date(e.optLong("t"))),
                )
            }
            db().collection("users").document(u).update("taste", up)
        }
    }

    private fun tasteName(s: String) =
        s.trim().replace(Regex("(\\s*-\\s*topic|\\s*vevo|\\s+official)$", RegexOption.IGNORE_CASE), "").trim()

    private fun tasteKey(s: String) = tasteName(s).lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")

    /** Merges duplicate artists, then keeps the 80 most played plus the 20 latest of the rest. */
    private fun tidyTaste(o: JSONObject): JSONObject {
        val merged = o.keys().asSequence().mapNotNull { o.optJSONObject(it) }
            .filter { tasteKey(it.optString("n")).isNotEmpty() }
            .groupBy { tasteKey(it.optString("n")) }
            .values.map { same ->
                // the spelling with spaces is the real name
                val name = same.map { tasteName(it.optString("n")) }.maxBy { n -> n.count { it == ' ' } }
                JSONObject().put("n", name).put("c", same.sumOf { it.optInt("c") }).put("t", same.maxOf { it.optLong("t") })
            }
        val top = merged.sortedByDescending { it.optInt("c") }
        val keep = top.take(80) + top.drop(80).sortedByDescending { it.optLong("t") }.take(20)
        val out = JSONObject()
        keep.forEach { out.put(slug(it.optString("n")), it) }
        return out
    }

    /** One analytics event under users/{uid}/events. No-op when signed out. */
    fun event(type: String, props: Map<String, Any?> = emptyMap()) {
        val u = uid() ?: return
        runCatching {
            val m = hashMapOf<String, Any?>(
                "type" to type,
                "ts" to FieldValue.serverTimestamp(),
                "sdk" to Build.VERSION.SDK_INT,
                "model" to Build.MODEL,
            )
            props.forEach { (k, v) -> if (v != null) m[k] = v }
            db().collection("users").document(u).collection("events").add(m)
        }
    }

    /** A track started playing (device or online): analytics event + taste. */
    fun logPlay(s: Song) {
        val online = s.uri.scheme?.startsWith("http") == true
        val artist = cleanArtist(s.artist)
        if (artist.isNotBlank() && artist != "Unknown artist") noteArtist(artist)
        event(
            "song_play",
            mapOf(
                "title" to s.title,
                "artist" to artist,
                "album" to s.album,
                "source" to if (online) "online" else "device",
                "videoId" to s.vid.ifEmpty { null },
                "durationMs" to s.durationMs,
            ),
        )
    }
}
