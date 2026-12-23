package com.akirou.amusic

import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Playlists shared by up to [MAX] accounts (owner included). The invite code is the playlist's random id
 * plus a secret the owner can reset.
 *
 *   shared_playlists/{id}: name, created, owner, members[], tracks[], code, join{by, code}
 */
object SharedPlaylists {
    const val MAX = 4
    private const val PREFIX = "AM-"

    var all by mutableStateOf<List<Playlist>>(emptyList())
        private set
    private var owners = emptyMap<String, String>()
    private var secrets = emptyMap<String, String>()
    private var listener: ListenerRegistration? = null
    private var started = false

    private fun uid() = FirebaseAuth.getInstance().currentUser?.uid
    private fun col() = FirebaseFirestore.getInstance().collection("shared_playlists")

    fun has(id: String) = all.any { it.id == id }
    fun isOwner(id: String) = owners[id] == uid()
    fun code(id: String) = PREFIX + id + "." + secrets[id].orEmpty()
    private fun newSecret() = java.util.UUID.randomUUID().toString().replace("-", "").take(12)

    /** Owner only: the old code stops working, people already in stay. False when it could not be saved. */
    suspend fun resetCode(id: String): Boolean {
        if (!isOwner(id)) return false
        val secret = newSecret()
        val ok = runCatching {
            withTimeoutOrNull(10_000) { col().document(id).update("code", secret).await(); true }
        }.getOrNull() == true
        if (ok) secrets = secrets + (id to secret)
        return ok
    }

    /** Follows the signed-in account, so changes by other members show up live. */
    fun start() {
        if (started) return
        started = true
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            listener?.remove()
            listener = null
            all = emptyList()
            owners = emptyMap()
            secrets = emptyMap()
            val me = auth.currentUser?.uid ?: return@addAuthStateListener
            listener = col().whereArrayContains("members", me).addSnapshotListener { snap, _ ->
                val docs = snap?.documents ?: return@addSnapshotListener
                owners = docs.associate { it.id to it.getString("owner").orEmpty() }
                secrets = docs.associate { it.id to it.getString("code").orEmpty() }
                all = docs.map { d ->
                    val tracks = (d.get("tracks") as? List<*>).orEmpty()
                        .mapNotNull { (it as? Map<*, *>)?.let(LibrarySync::fromMap) }
                    Playlist(d.id, d.getString("name").orEmpty(), d.getLong("created") ?: 0L, tracks)
                }
            }
        }
    }

    /** Moves [p] to the shared collection. False when signed out or the server did not answer. */
    suspend fun create(p: Playlist): Boolean {
        val me = uid() ?: return false
        val secret = newSecret()
        val data = mapOf(
            "code" to secret,
            "name" to p.name,
            "created" to p.created,
            "owner" to me,
            "members" to listOf(me),
            "tracks" to p.tracks.map { LibrarySync.toMap(it) },
        )
        val ok = runCatching { withTimeoutOrNull(10_000) { col().document(p.id).set(data).await(); true } }.getOrNull() == true
        if (ok) {
            secrets = secrets + (p.id to secret)
            owners = owners + (p.id to me)
        }
        return ok
    }

    /** Returns the playlist id, or null when the code is wrong, the playlist is full or there is no network. */
    suspend fun join(code: String): String? {
        val me = uid() ?: return null
        val match = Regex("([0-9a-fA-F-]{36})\\.([0-9a-f]{12})").find(code) ?: return null
        val (id, secret) = match.destructured
        if (has(id)) return id
        val ok = runCatching {
            withTimeoutOrNull(10_000) { col().document(id)
                .update("members", FieldValue.arrayUnion(me), "join", mapOf("by" to me, "code" to secret)).await(); true }
        }.getOrNull() == true
        return if (ok) id else null
    }

    fun rename(id: String, name: String) {
        if (name.isNotBlank()) col().document(id).update("name", name.trim())
    }

    /** Edits the track list inside a transaction, so two members never overwrite each other. */
    fun editTracks(ctx: Context, id: String, change: (List<PluginResult>) -> List<PluginResult>) {
        val ref = col().document(id)
        FirebaseFirestore.getInstance().runTransaction { tx ->
            val now = (tx.get(ref).get("tracks") as? List<*>).orEmpty()
                .mapNotNull { (it as? Map<*, *>)?.let(LibrarySync::fromMap) }
            tx.update(ref, "tracks", change(now).map { LibrarySync.toMap(it) })
            null
        }.addOnFailureListener {
            Toast.makeText(ctx.applicationContext, "Could not update the shared playlist", Toast.LENGTH_SHORT).show()
        }
    }

    /** The owner deletes it for everyone; a member only leaves. */
    fun remove(id: String) {
        val me = uid() ?: return
        if (isOwner(id)) col().document(id).delete()
        else col().document(id).update("members", FieldValue.arrayRemove(me))
    }
}

@Composable
internal fun JoinPlaylistDialog(onDismiss: () -> Unit, onJoined: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun go() {
        if (busy || text.isBlank()) return
        busy = true
        error = ""
        scope.launch {
            val id = SharedPlaylists.join(text)
            busy = false
            if (id != null) onJoined(id)
            else error = "Could not join. Check you're signed in, the code, and that it has fewer than 4 accounts."
        }
    }

    AppDialog(
        title = "Join shared playlist",
        hint = "Paste the code a friend sent you",
        icon = Icons.Rounded.Link,
        onDismiss = onDismiss,
        confirmText = if (busy) "Joining\u2026" else "Join",
        confirmEnabled = !busy && text.isNotBlank(),
        onConfirm = { go() },
    ) {
        AppTextField(
            value = text,
            onChange = { text = it; error = "" },
            placeholder = "AM-\u2026",
            autoFocus = true,
            showPaste = true,
            onDone = { go() },
        )
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
    }
}
